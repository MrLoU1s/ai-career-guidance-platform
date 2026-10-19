package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.AnswerCheck;
import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.InterviewPrompt;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.conversation.PromptBuilder.Prompt;
import com.careerguidance.backend.cvreview.CvReviewChecks;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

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

    /** Decision 69(c), word for word; {@code %s} the career's title, then the number of questions. */
    static final String OPENING = "Let's practise an interview for the career of %s. I will ask %d questions, one at a time. After each "
            + "answer I will give you guidance using the STAR method (situation, task, action, result), which comes from UK careers "
            + "guidance; practice in Kenya may differ. There are no scores or marks. You can stop at any time, and every answer you "
            + "have finished is kept.";
    static final String FIRST_QUESTION = "Tell me about a time you used %s, one of the skills this career draws on. What was the "
            + "situation, what did you do, and how did it turn out?";
    static final String NO_SKILL_QUESTION = "Tell me about a time you used one of the skills this career draws on. What was the "
            + "situation, what did you do, and how did it turn out?";
    static final String FALLBACK_QUESTION = "Tell me about another time you used one of the skills this career draws on. What was the "
            + "situation, what did you do, and how did it turn out?";
    static final String CLOSING = "That was the last question. Your answers and the guidance are kept in this session, and you can read "
            + "them again from Interview practice.";
    static final String STOPPED = "We can stop here. Your answers and the guidance so far are kept in this session.";
    static final String WRITES_ANSWER = "I can't write an answer for you, but I can tell you what to add: say the situation, the "
            + "task, what you did and the result, using your own example.";
    static final String LOOK_AT = "Look at whether your answer gave the situation, the task, what you did and the result, and add any "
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
        if (careerId == null || careerId.isBlank()) {
            throw InterviewRefusedException.notSelectable();
        }
        Map<String, Object> facts = careers.of(careerId).orElseThrow(InterviewRefusedException::notSelectable);
        String title = (String) facts.get("title");
        @SuppressWarnings("unchecked")
        List<String> skills = (List<String>) facts.get("requiredSkills");
        String question = skills == null || skills.isEmpty() ? NO_SKILL_QUESTION : FIRST_QUESTION.formatted(skills.get(0));
        String text = OPENING.formatted(title, settings.interview().questions()) + "\n\nFirst question: " + question;
        ConversationState state = new ConversationState(careerId, List.of(), null, NAME, ASKING, null);
        return fixed(text, question, choices(SKIP, END), state);
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip();
        if (DONE.equals(turn.state().step())) {
            throw InterviewRefusedException.finished();
        }
        if (STOP_WORDS.contains(said.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", ""))) {
            return fixed(STOPPED, null, List.of(), turn.state().inFlow(NAME, DONE, null)).withMeta(Map.of(InterviewPrompt.STOPPED, true));
        }
        int max = settings.interview().maxAnswerChars();
        if (said.length() > max) {
            throw InterviewRefusedException.tooLong(said.length(), max);
        }
        String careerId = careerOf(turn);
        String title = titleOf(careerId);
        int planned = settings.interview().questions();
        int ordinal = InterviewPrompt.ordinal(turn.history(), turn.history().size() - 1) + 1;
        boolean last = ordinal >= planned;
        boolean first = turn.history().stream().noneMatch(m -> m.getGrounding() != null && !m.getGrounding().retrieved().isEmpty());

        List<RetrievedPassage> passages = null;
        if (first) {
            turn.listener().status(TurnListener.Step.SEARCHING);
            passages = retrieval.passagesOfSections(sectionKeys(careerId), turn.searchVectors().get(0));
            if (passages.isEmpty()) {
                throw new KnowledgeBaseUnavailableException("none of the interview's passages is in the index");
            }
        }
        Prompt prompt = prompts.composeInterview(new PromptBuilder.Interview(title, planned), passages, said, turn.history(),
                turn.studentBlock(), retrieval.passagesByKey(prompts.carriedPassageKeys(turn.history())));
        AnswerCheck.Checked checked = guidance.write(turn, prompt, settings.interview().maxTokens());

        Parts parts = split(checked.text(), last);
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
        Grounding base = first ? Grounding.of(new Retrieval(passages, rules.kbVersion())) : new Grounding(rules.kbVersion(), List.of());

        notes.put("flow", NAME);
        notes.put("actions", last ? List.of() : choices(SKIP, END));
        if (!last) {
            notes.put(InterviewPrompt.QUESTION, parts.question());
        }
        ConversationState after = turn.state().inFlow(NAME, last ? DONE : ASKING, null);
        return guidance.replyOf(prompt, finalText, base).withMeta(notes).withState(after);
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
            return fromSentence(before);
        }
        return last ? new Parts(reply.strip(), null, "none") : fromSentence(reply.strip());
    }

    /** The last sentence of {@code text} that ends in "?" becomes the question; the text before it is the guidance. */
    private static Parts fromSentence(String text) {
        int mark = text.lastIndexOf('?');
        if (mark < 0) {
            return new Parts(text, FALLBACK_QUESTION, "fallback");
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
            return new Parts(text, FALLBACK_QUESTION, "fallback");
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
        List<String> found = jdbc.queryForList("SELECT career_id FROM conversations WHERE conversation_id = ? AND user_id = ? "
                + "AND kind = 'INTERVIEW'", String.class, turn.conversationId(), turn.userId());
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

    /** A reply the platform wrote: no model, an empty grounding record, the question it asks (if any) stored with it. */
    private Reply fixed(String text, String question, List<Map<String, Object>> actions, ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        if (question != null) {
            meta.put(InterviewPrompt.QUESTION, question);
        }
        meta.put("actions", actions);
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
