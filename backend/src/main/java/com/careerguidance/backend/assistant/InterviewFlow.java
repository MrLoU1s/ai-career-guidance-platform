package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.AnswerCheck;
import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.InterviewMethods;
import com.careerguidance.backend.conversation.InterviewPrompt;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.conversation.PromptBuilder.Prompt;
import com.careerguidance.backend.conversation.RewriteNotAvailableException;
import com.careerguidance.backend.cvreview.CvReviewChecks;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.llm.LlmUse;

/**
 * Interview practice (item G3; FR-06; Decision 69(c)): a conversation of kind {@code INTERVIEW} for one chosen active career. The
 * assistant is the interviewer and a coach. The opening and the first question are fixed text built from the career's record, so
 * the session starts at once with no model call. Each answer then gets one model call that gives STAR guidance on it and asks the
 * next question; the passages (the career's own profile, the STAR method, two groups of common questions) are read with the first
 * answer and carried with the conversation after it, so every later turn reads only its new answer (Decision 65).
 *
 * <p>The reply is split by the platform, not trusted to the screen: the guidance is the text before the last line that begins
 * "Next question:" and the question is the text after it, with two fallbacks. The guidance is then checked: words in quotation marks
 * that the student's answer does not contain are an answer written for them, and a score, a rating or a readiness claim is not
 * allowed; a guidance that fails is replaced by a fixed sentence and the question is kept. FR-06's non-outputs are therefore kept
 * by the prompt and by these checks: no score, grade, readiness value or model-written ideal answer, and nothing employer-specific
 * (the passages that name an employer are left out).
 *
 * <p>The student can skip a question, or end the session at any time; every completed turn is kept. An answer above the stated
 * length is refused before anything is generated; a model failure stores nothing, so the completed turns are untouched. The
 * session's progress is in the messages (the question each reply asked is stored with it); the conversation's state holds only
 * the flow and whether it has finished.
 */
@Component
public class InterviewFlow implements Flow {

    static final String NAME = InterviewPrompt.FLOW;
    static final String ASKING = "ASKING";
    static final String DONE = "DONE";

    static final String SKIP = "Skip this question";
    static final String END = "End the practice";
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "end", "end the practice",
            "stop the practice");

    /**
     * Decision 69(c) as changed by Decision 74; {@code %s} the career's title, then the number of questions. The methods are named
     * with where they come from, as the STAR method always was: they are university careers-service guidance from other countries.
     */
    static final String OPENING = "Let's practise an interview for the career of %s. I will ask %d questions, one at a time. After each "
            + "answer I will give you guidance using a method for that kind of question: STAR, which comes from UK careers guidance, "
            + "and CAR, Present Past Future and strength, evidence, value, which come from university careers services in the United "
            + "States; practice in Kenya may differ. There are no scores or marks. You can stop at any time, and every answer you "
            + "have finished is kept.";
    /** Added to the opening when the student said where their examples would come from. */
    static final String KIND_NOTE = " I will ask for examples %s.";
    static final String FIRST_QUESTION = "Tell me about a time you used %s, one of the skills this career draws on. What was the "
            + "situation, what did you do, and how did it turn out?";
    static final String NO_SKILL_QUESTION = "Tell me about a time you used one of the skills this career draws on. What was the "
            + "situation, what did you do, and how did it turn out?";
    static final String FALLBACK_QUESTION = "Tell me about another time you used one of the skills this career draws on. What was the "
            + "situation, what did you do, and how did it turn out?";
    static final String INTRODUCTION_QUESTION = "Tell me about yourself and why the career of %s interests you.";
    static final String INTRODUCTION_FALLBACK = "Tell me a little about yourself and what draws you to this career.";
    static final String STRENGTHS_QUESTION = "What strengths would you bring to the career of %s, and how have you shown them?";
    static final String STRENGTHS_FALLBACK = "Which strengths would you bring to this career, and how have you shown them?";

    /** How many of the career's skills the example questions go through before they go round again. */
    private static final int MOST_SKILLS_KEPT = 5;

    /** The button that puts the same example question again, judged by the other method (STAR or CAR). */
    static final String TRY_OTHER = "Try a different approach";
    static final String SWITCHED = "Let's look at the same question another way, with the %s method (%s). Answer it again with that in mind.";
    static final String NO_OTHER = "There is only one method for this kind of question, so there is nothing to switch to. Here is the "
            + "question again.";
    static final String CLOSING = "That was the last question. Your answers and the guidance are kept in this session, and you can read "
            + "them again from Interview practice.";
    static final String STOPPED = "We can stop here. Your answers and the guidance so far are kept in this session.";
    static final String WRITES_ANSWER = "I can't write an answer for you, but I can tell you what to add: cover each part of the "
            + "method for this kind of question, using your own real experience.";
    static final String LOOK_AT = "Look at whether your answer covered each part of the method for this kind of question, and add any "
            + "part that is missing.";

    /** Readiness is a value FR-06 forbids, as a mark is: the review's banned wording and these. */
    private static final Pattern READINESS = Pattern.compile("\\b(ready|readiness)\\b|pass the interview", Pattern.CASE_INSENSITIVE);
    /** A line that begins "Next question:", whatever the case and with bold marks around the label or the colon. */
    private static final Pattern NEXT_QUESTION = Pattern.compile("^[\\s*_#>\\-]*next\\s+question[\\s*_]*:[\\s*_]*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LABEL_AT_START = Pattern.compile("^[\\s*_#>\\-]*next\\s+question[\\s*_]*:[\\s*_]*",
            Pattern.CASE_INSENSITIVE);

    private final GuidanceFlow guidance;
    private final PromptBuilder prompts;
    private final RetrievalService retrieval;
    private final CareerFacts careers;
    private final JdbcTemplate jdbc;
    private final AssistantProperties settings;
    private final RetrievalRules rules;

    public InterviewFlow(GuidanceFlow guidance, PromptBuilder prompts, RetrievalService retrieval, CareerFacts careers,
            JdbcTemplate jdbc, AssistantProperties settings, RetrievalRules rules) {
        this.guidance = guidance;
        this.prompts = prompts;
        this.retrieval = retrieval;
        this.careers = careers;
        this.jdbc = jdbc;
        this.settings = settings;
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** An interview's messages are answers, so "a steady salary" in one is not a question about pay (rule 3 still binds the model). */
    @Override
    public boolean ownsPayWords() {
        return true;
    }

    /**
     * The fixed opening and first question of a session for an active career, with the state it starts in. No model call.
     *
     * @throws InterviewRefusedException when there is no career, or it is unknown or retired (FR-06: no career, no session)
     */
    public Reply begin(String careerId) {
        return begin(careerId, null);
    }

    /**
     * As {@link #begin(String)}, for a student who said where their examples would come from (Decision 74): study or projects,
     * volunteering, or paid work. The choice is kept on the opening message, and the questions that ask for an example use it.
     *
     * @param exampleKind {@code study}, {@code volunteering} or {@code work}; anything else, or null, means no preference
     */
    public Reply begin(String careerId, String exampleKind) {
        if (careerId == null || careerId.isBlank()) {
            throw InterviewRefusedException.notSelectable();
        }
        Map<String, Object> facts = careers.of(careerId).orElseThrow(InterviewRefusedException::notSelectable);
        String title = (String) facts.get("title");
        @SuppressWarnings("unchecked")
        List<String> skills = (List<String>) facts.get("requiredSkills");
        InterviewMethods.Type type = InterviewMethods.typeAt(settings.interview().planTypes(), 1);
        String question = switch (type) {
            case INTRODUCTION -> INTRODUCTION_QUESTION.formatted(title);
            case STRENGTHS -> STRENGTHS_QUESTION.formatted(title);
            case EXAMPLE -> skills == null || skills.isEmpty() ? NO_SKILL_QUESTION : FIRST_QUESTION.formatted(skills.get(0));
        };
        InterviewMethods.ExampleKind kind = InterviewMethods.ExampleKind.of(exampleKind);
        String text = OPENING.formatted(title, settings.interview().questions())
                + (kind == null ? "" : KIND_NOTE.formatted(kind.fromPhrase().strip())) + "\n\nFirst question: " + question;
        ConversationState state = new ConversationState(careerId, List.of(), null, NAME, ASKING, null);
        Reply reply = fixed(text, question, type, choicesFor(type), state);
        Map<String, Object> meta = new LinkedHashMap<>(reply.meta());
        if (kind != null) {
            meta.put(InterviewPrompt.EXAMPLE_KIND, kind.name());
        }
        if (skills != null && !skills.isEmpty()) {
            // the example questions ask about these in turn, so that no two ask for the same thing
            meta.put(InterviewPrompt.SKILLS, skills.stream().limit(MOST_SKILLS_KEPT).toList());
        }
        return reply.withMeta(meta);
    }

    /** The buttons under a question: skip, end, and for an example question the other approach. */
    private static List<Map<String, Object>> choicesFor(InterviewMethods.Type type) {
        return type == InterviewMethods.Type.EXAMPLE ? choices(SKIP, END, TRY_OTHER) : choices(SKIP, END);
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip();
        if (DONE.equals(turn.state().step())) {
            throw InterviewRefusedException.finished();
        }
        if (STOP_WORDS.contains(said.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", ""))) {
            return fixed(STOPPED, null, null, null, List.of(), turn.state().inFlow(NAME, DONE, null))
                    .withMeta(Map.of(InterviewPrompt.STOPPED, true));
        }
        if (TRY_OTHER.equalsIgnoreCase(said.replaceAll("[\\p{Punct}\\s]+$", ""))) {
            return reframe(turn);
        }
        int max = settings.interview().maxAnswerChars();
        if (said.length() > max) {
            throw InterviewRefusedException.tooLong(said.length(), max);
        }
        String careerId = careerOf(turn);
        String title = titleOf(careerId);
        int planned = settings.interview().questions();
        List<InterviewMethods.Type> plan = settings.interview().planTypes();
        int ordinal = InterviewPrompt.ordinal(turn.history(), turn.history().size() - 1) + 1;
        boolean last = ordinal >= planned;
        // the kind of question being answered and the method it is judged by were stored with it (Decision 74)
        Message asked = InterviewPrompt.askedBefore(turn.history(), turn.history().size());
        InterviewMethods.Method method = InterviewPrompt.methodOf(asked, InterviewPrompt.typeOf(asked));
        boolean first = turn.history().stream().noneMatch(m -> m.getGrounding() != null && !m.getGrounding().retrieved().isEmpty());

        List<RetrievedPassage> passages = passagesToRead(turn, careerId, method, first);
        Prompt prompt = prompts.composeInterview(new PromptBuilder.Interview(title, planned, plan), passages, said, turn.history(),
                turn.studentBlock(), retrieval.passagesByKey(prompts.carriedPassageKeys(turn.history())));
        AnswerCheck.Checked checked = guidance.write(turn, prompt, settings.interview().maxTokens(), LlmUse.INTERVIEW);

        InterviewMethods.Type nextType = last ? null : InterviewMethods.typeAt(plan, ordinal + 1);
        Parts parts = split(checked.text(), last, nextType == null ? FALLBACK_QUESTION : fallbackFor(nextType));
        Map<String, Object> notes = new LinkedHashMap<>();
        String advice = parts.guidance();
        if (CvReviewChecks.putsNewWordsInQuotes(advice, said)) {
            advice = WRITES_ANSWER;
            notes.put("answer_written_dropped", true);
        } else if (CvReviewChecks.usesBannedWording(advice) || READINESS.matcher(advice).find()) {
            advice = LOOK_AT;
            notes.put("wording_dropped", true);
        }
        StringBuilder text = new StringBuilder(advice.strip());
        if (last) {
            text.append(text.isEmpty() ? "" : "\n\n").append(CLOSING);
        } else {
            text.append(text.isEmpty() ? "" : "\n\n").append("Next question: ").append(parts.question());
            notes.put("question_by", parts.by());
        }
        // the markers of the text finally stored; those the first check took out (a number not shown) are still counted
        AnswerCheck.Checked reread = AnswerCheck.markers(text.toString(), guidance.numbersShownIn(prompt));
        AnswerCheck.Checked finalText = new AnswerCheck.Checked(reread.text(), reread.cited(), checked.removed() + reread.removed());
        Grounding base = passages != null ? Grounding.of(new Retrieval(passages, rules.kbVersion()))
                : new Grounding(rules.kbVersion(), List.of());

        notes.put("flow", NAME);
        // under the guidance: "Show me a stronger version" for an answer of 20 words or more (Decision 83(e)), then the usual choices
        List<Map<String, Object>> actions = new ArrayList<>();
        if (StrongerVersion.eligible(said)) {
            actions.add(NextStep.rewrite(StrongerVersion.BUTTON).toMap());
        }
        if (!last) {
            actions.addAll(choicesFor(nextType));
        }
        notes.put("actions", actions);
        if (!last) {
            notes.put(InterviewPrompt.QUESTION, parts.question());
            notes.put(InterviewPrompt.TYPE, nextType.name());
            notes.put(InterviewPrompt.METHOD, InterviewMethods.defaultMethod(nextType).name());
        }
        ConversationState after = turn.state().inFlow(NAME, last ? DONE : ASKING, null);
        return guidance.replyOf(prompt, finalText, base).withMeta(notes).withState(after);
    }

    // ---- "Show me a stronger version": Decision 83(e), (g)(8) ---------------------------------------------------------------

    /** What a stronger version is made of: the student's latest answer, the question it answered and the method it was judged by. */
    private record RewriteTarget(String answer, String question, int k, InterviewMethods.Method method) {
    }

    /**
     * The answer a stronger version would rewrite, or null when there is none to offer one for: the latest message must be the guidance
     * on a real answer of 20 words or more (so a stronger version is pressable once per answer, since its own reply is not that), not
     * a skipped question, the opening, the end of the session or the same question put again.
     */
    private static RewriteTarget rewriteTarget(List<Message> history) {
        int size = history.size();
        if (size < 2 || !InterviewPrompt.answeredByInterview(history.get(size - 1))) {
            return null;
        }
        Message answer = history.get(size - 2);
        if (answer.getSender() != Message.Sender.STUDENT || !StrongerVersion.eligible(answer.getContent())) {
            return null;
        }
        Message asked = InterviewPrompt.askedBefore(history, size - 2);
        InterviewMethods.Method method = InterviewPrompt.methodOf(asked, InterviewPrompt.typeOf(asked));
        String question = asked == null ? "" : (String) asked.getMeta().get(InterviewPrompt.QUESTION);
        return new RewriteTarget(answer.getContent().strip(), question, InterviewPrompt.ordinal(history, size - 2), method);
    }

    /** Whether the student may be given a stronger version now: the conversation's latest message is guidance on an eligible answer. */
    public boolean canRewrite(List<Message> history) {
        return rewriteTarget(history) != null;
    }

    /**
     * A stronger version of the student's latest answer (Decision 83(e)): one model call, no new retrieval and no question used up. The
     * passages the session already showed are carried, so the prompt extends the last one. The rewrite is shown only if it passes the
     * check of {@link StrongerVersion#problem}; otherwise the student is told it could not be written, and the guidance above stands.
     * Either way the reply is stored under the heading or the sentence the decision words, marked {@code rewrite}, and the conversation's
     * state is as it was.
     *
     * @param history the whole conversation, whose latest message is the guidance the stronger version follows
     * @throws RewriteNotAvailableException when there is nothing to rewrite
     */
    Reply stronger(long userId, long conversationId, List<Message> history, String studentBlock, TurnListener listener) {
        RewriteTarget target = rewriteTarget(history);
        if (target == null) {
            throw new RewriteNotAvailableException();
        }
        String careerId = careerOfConversation(conversationId, userId);
        String title = titleOf(careerId);
        int words = StrongerVersion.wordsAsked(target.answer());
        String request = StrongerVersion.request(target.k(), target.method(), words);
        Prompt prompt = prompts.composeRewrite(new PromptBuilder.Interview(title, settings.interview().questions(),
                settings.interview().planTypes()), history, studentBlock, retrieval.passagesByKey(prompts.carriedPassageKeys(history)),
                request);
        // Decision 87(c): the check runs on the finished text, so the screen is told the steps but never a piece of the draft, which the
        // check may then withdraw; the stored message, sent once at the end, is all the student sees of the outcome
        TurnListener stepsOnly = new TurnListener() {
            @Override
            public void status(Step step) {
                listener.status(step);
            }
        };
        // no passage numbers are asked for, so none is kept: a marker in the rewrite would point at nothing
        String written = guidance.writeFor(userId, stepsOnly, prompt, StrongerVersion.MAX_TOKENS, Set.of(), LlmUse.INTERVIEW).text().strip();
        Optional<String> problem = StrongerVersion.problem(written, target.answer(), target.question(), title, words);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        meta.put(InterviewPrompt.REWRITE, true);
        meta.put(InterviewPrompt.REWRITE_REQUEST, request);
        problem.ifPresent(reason -> meta.put("rewrite_refused", reason));
        // the choices under the guidance stay where the student can use them: the rewrite has its own reply, now the latest message
        List<Map<String, Object>> actions = new ArrayList<>();
        if (history.getLast().getMeta() != null && history.getLast().getMeta().get("actions") instanceof List<?> earlier) {
            for (Object action : earlier) {
                if (action instanceof Map<?, ?> map && !NextStep.REWRITE.equals(map.get("kind"))) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> kept = (Map<String, Object>) map;
                    actions.add(kept);
                }
            }
        }
        meta.put("actions", actions);
        String content = problem.isEmpty() ? StrongerVersion.HEADING + "\n\n" + written : StrongerVersion.FAILED;
        return new Reply(content, new Grounding(rules.kbVersion(), List.of()), meta, null);
    }

    /**
     * The passages to show with this answer: with the first answer, the career's own and the common questions; and, whichever
     * answer it is, the passages of the method the answered question is judged by if no earlier answer showed them. Passages shown
     * once are carried with the conversation (Decision 65), so a method's passages are read the first time it is used and never
     * again. Null when there is nothing new to show.
     */
    private List<RetrievedPassage> passagesToRead(TurnContext turn, String careerId, InterviewMethods.Method method, boolean first) {
        List<String> keys = new ArrayList<>(first ? sectionKeys(careerId) : List.of());
        for (String section : settings.interview().methodSections(method)) {
            if (!shownBefore(turn.history(), section)) {
                keys.add(section);
            }
        }
        if (keys.isEmpty()) {
            return null;
        }
        turn.listener().status(TurnListener.Step.SEARCHING);
        List<RetrievedPassage> found = retrieval.passagesOfSections(keys, turn.searchVectors().get(0));
        if (found.isEmpty()) {
            throw new KnowledgeBaseUnavailableException("none of the interview's passages is in the index");
        }
        return found;
    }

    /** Whether an earlier answer of the conversation already showed a passage of this section. */
    private static boolean shownBefore(List<Message> history, String section) {
        String prefix = section + "#";
        return history.stream().filter(m -> m.getGrounding() != null).flatMap(m -> m.getGrounding().retrieved().stream())
                .anyMatch(p -> p.passageId().startsWith(prefix));
    }

    /**
     * The student asked for a different approach (Decision 74): the same example question is put again, to be judged by the other
     * method (STAR or CAR). No model is called and no question is used up: the reply is marked so that the interview does not count
     * it as an answered turn. For a kind of question with one method it says so and puts the question again.
     */
    private Reply reframe(TurnContext turn) {
        Message asked = InterviewPrompt.askedBefore(turn.history(), turn.history().size());
        String question = asked == null ? FALLBACK_QUESTION : (String) asked.getMeta().get(InterviewPrompt.QUESTION);
        InterviewMethods.Type type = InterviewPrompt.typeOf(asked);
        InterviewMethods.Method method = InterviewPrompt.methodOf(asked, type);
        InterviewMethods.Method other = type == InterviewMethods.Type.EXAMPLE ? method.alternative() : null;
        String text = (other == null ? NO_OTHER : SWITCHED.formatted(other.label(), other.parts())) + "\n\nQuestion: " + question;
        Reply reply = fixed(text, question, type, other == null ? method : other, choicesFor(type), turn.state());
        Map<String, Object> meta = new LinkedHashMap<>(reply.meta());
        meta.put(InterviewPrompt.REFRAMED, true);
        return reply.withMeta(meta);
    }

    private static String fallbackFor(InterviewMethods.Type type) {
        return switch (type) {
            case INTRODUCTION -> INTRODUCTION_FALLBACK;
            case STRENGTHS -> STRENGTHS_FALLBACK;
            case EXAMPLE -> FALLBACK_QUESTION;
        };
    }

    // ---- the reply, split ------------------------------------------------------------------------------------------------

    /**
     * The reply as the platform reads it. {@code by} says how the question was found, for the audit: {@code label} (a line that
     * begins "Next question:"), {@code sentence} (the last sentence that ends in a question mark) or {@code fallback} (the fixed
     * question). On the last turn there is no question.
     */
    record Parts(String guidance, String question, String by) {
    }

    /**
     * Splits the model's reply (Decision 69(c)). The guidance is the text before the last line that begins "Next question:"
     * (case and bold marks ignored) and the question is the text after it. With no such line on a turn that needs a question, the
     * question is the last sentence ending in "?"; with none, it is the fixed {@link #FALLBACK_QUESTION}. On the last turn anything
     * after a "Next question:" line is dropped.
     */
    static Parts split(String model, boolean last) {
        return split(model, last, FALLBACK_QUESTION);
    }

    /** As {@link #split(String, boolean)}, with the fixed question to use (the one for the kind of question that comes next). */
    static Parts split(String model, boolean last, String fallback) {
        String reply = model.replace("\r", "");
        String[] lines = reply.split("\n", -1);
        int found = -1;
        String rest = "";
        for (int i = lines.length - 1; i >= 0; i--) {
            Matcher match = NEXT_QUESTION.matcher(lines[i]);
            if (match.matches()) {
                found = i;
                rest = match.group(1);
                break;
            }
        }
        if (found >= 0) {
            String before = String.join("\n", List.of(lines).subList(0, found)).strip();
            if (last) {
                return new Parts(before, null, "none");
            }
            StringBuilder question = new StringBuilder(rest);
            for (int i = found + 1; i < lines.length; i++) {
                question.append(' ').append(lines[i]);
            }
            String asked = tidyQuestion(question.toString());
            if (!asked.isEmpty()) {
                return new Parts(before, asked, "label");
            }
            return fromSentence(before, fallback);
        }
        return last ? new Parts(reply.strip(), null, "none") : fromSentence(reply.strip(), fallback);
    }

    /** The last sentence of {@code text} that ends in "?" becomes the question; the text before it is the guidance. */
    private static Parts fromSentence(String text, String fallback) {
        int mark = text.lastIndexOf('?');
        if (mark < 0) {
            return new Parts(text, fallback, "fallback");
        }
        int start = 0;
        for (int i = mark - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == '\n') {
                start = i + 1;
                break;
            }
        }
        String question = tidyQuestion(LABEL_AT_START.matcher(text.substring(start, mark + 1).strip()).replaceFirst(""));
        if (question.isEmpty()) {
            return new Parts(text, fallback, "fallback");
        }
        return new Parts(text.substring(0, start).strip(), question, "sentence");
    }

    private static String tidyQuestion(String text) {
        return text.replaceAll("\\s+", " ").replaceAll("^[\\s*_]+|[\\s*_]+$", "");
    }

    // ---- the session -----------------------------------------------------------------------------------------------------

    /** The passages of a session, in order: the keys of the setting, with the career's own profile document in {@code {profile}}. */
    List<String> sectionKeys(String careerId) {
        String profile = "profile-" + careerId.toLowerCase(Locale.ROOT);
        List<String> keys = new ArrayList<>();
        for (String section : settings.interview().sections()) {
            keys.add(section.replace(AssistantProperties.Interview.PROFILE, profile));
        }
        return keys;
    }

    /** The career the session is for, from the conversation's own row: an answer that names another career changes nothing. */
    private String careerOf(TurnContext turn) {
        return careerOfConversation(turn.conversationId(), turn.userId());
    }

    private String careerOfConversation(long conversationId, long userId) {
        List<String> found = jdbc.queryForList("SELECT career_id FROM conversations WHERE conversation_id = ? AND user_id = ? "
                + "AND kind = 'INTERVIEW'", String.class, conversationId, userId);
        if (found.isEmpty() || found.get(0) == null) {
            throw new ConversationNotFoundException();
        }
        return found.get(0);
    }

    /** The title, whether or not the career has been retired since: a session continues (FR-06's exception). */
    private String titleOf(String careerId) {
        List<String> found = jdbc.queryForList("SELECT title FROM career_records WHERE career_id = ?", String.class, careerId);
        return found.isEmpty() ? careerId : found.get(0);
    }

    // ---- replies ---------------------------------------------------------------------------------------------------------

    private static List<Map<String, Object>> choices(String... words) {
        List<Map<String, Object>> buttons = new ArrayList<>();
        for (String word : words) {
            buttons.add(NextStep.say(word).toMap());
        }
        return buttons;
    }

    /** The opening's first question, with its kind and that kind's default method. */
    private Reply fixed(String text, String question, InterviewMethods.Type type, List<Map<String, Object>> actions,
            ConversationState state) {
        return fixed(text, question, type, InterviewMethods.defaultMethod(type), actions, state);
    }

    /** A reply the platform wrote: no model, an empty grounding record, the question it asks (if any) stored with it. */
    private Reply fixed(String text, String question, InterviewMethods.Type type, InterviewMethods.Method method,
            List<Map<String, Object>> actions, ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        if (question != null) {
            meta.put(InterviewPrompt.QUESTION, question);
            meta.put(InterviewPrompt.TYPE, type.name());
            meta.put(InterviewPrompt.METHOD, method.name());
        }
        meta.put("actions", actions);
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
