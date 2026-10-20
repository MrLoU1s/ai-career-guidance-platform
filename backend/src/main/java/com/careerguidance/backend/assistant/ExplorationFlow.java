package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.PassageNumbers;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.conversation.PromptBuilder.Prompt;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.profile.ProfileLimits;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/**
 * Exploration for a student who does not know what they want (item G2). It follows Social Cognitive Career Theory, the lens
 * Chapter 2 uses: what the student enjoys (interests), what they feel able to do (self-efficacy), what they hope a career
 * will give them (outcome expectations), and what limits their choices (constraints). The four questions are fixed and make no
 * model call.
 *
 * <p>After the fourth answer one grounded call reflects the answers back, as Decision 69(b) redesigned it. Each answered question
 * gets one passage of the career-planning documents, chosen by rule from the sections named for its step
 * ({@code app.assistant.exploration.sections}), not by the guidance flow's retrieval, which found the generic passages: where a
 * step names several sections, the passage nearest to the step's question and the student's answer is taken, and a passage is not
 * taken twice. The model is then sent a fixed request that sets each answer beside the number of its passage and asks for a
 * reflection that names no career. The careers come from FR-04 itself, not from the model: after the reflection the flow adds,
 * with no model call, the interests card, a skills card read from the confidence answer, the buttons, and one fixed sentence that
 * says how to see careers ranked from the profile. Nothing is saved except on the student's press of a card.
 *
 * <p>The flow's state holds the step only. The answers stay in the messages, where the reflection reads them.
 */
@Component
public class ExplorationFlow implements Flow {

    static final String NAME = "exploration";

    static final String SKIP = "Skip this question";
    static final String STOP = "Stop exploring";
    static final String RECOMMEND = "Show me my career recommendations";
    private static final Set<String> SKIP_WORDS = Set.of("skip", "pass", "skip this question", "next");
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop exploring");

    static final String INTERESTS_Q = "What kinds of activities do you enjoy, in class or outside it? Think of anything that makes "
            + "the time pass quickly.";
    static final String CONFIDENCE_Q = "Which subjects or tasks do you feel confident you can do well?";
    static final String EXPECTATIONS_Q = "What would you want a career to give you? For example a way to help people, a steady "
            + "income, creativity, a challenge, or time for other things.";
    static final String LIMITS_Q = "Is anything limiting your choices, such as where you can work, cost, time, or what your family "
            + "hopes for? Say \"nothing\" if not.";

    static final String OPENING = "Not sure what you want to do? That is very common, and this is for it. I will ask four short "
            + "questions, then use the career-planning material to reflect what you said back to you, and you can look at careers "
            + "from there. You can skip a question or stop whenever you like. " + INTERESTS_Q;
    static final String STOPPED = "No problem, we can stop here. Ask me whenever you want to look at careers again.";
    static final String NOTHING_TO_REFLECT = "I have nothing to work from, since every question was skipped. Tell me a little about "
            + "what you enjoy and I will start again, or ask me for your career recommendations.";

    /** Decision 69(b): the sentence that follows the reflection as its own paragraph, with no marker, before the cards. */
    static final String TO_SEE_CAREERS = "To see careers ranked from your profile, add what you want to keep below, then press Show me "
            + "my career recommendations.";

    /** The limits answers that mean there is none ("nothing", "nothings really", "none", "not really", "no limits"). */
    private static final Pattern NOTHING = Pattern.compile("(?:nothings?|none|no|nope|nah|n/a|not\\s+really|no\\s+(?:limits?|constraints?)"
            + "|nothing\\s+limits\\s+(?:me|my\\s+choices))(?:\\s+(?:really|much|at\\s+all|for\\s+now))?", Pattern.CASE_INSENSITIVE);
    /**
     * What the third question itself gives as examples ("a way to help people, a steady income, creativity, a challenge"): an answer
     * that echoes one is what the student wants from a career, not an interest, so it is not offered as one.
     */
    private static final Pattern EXAMPLES_OF_THE_QUESTION = Pattern.compile("\\b(?:income|salary|money|pay|creativity|challenge)\\b"
            + "|\\bhelp(?:ing)?\\s+(?:other\\s+)?people\\b|\\btime\\s+for\\b", Pattern.CASE_INSENSITIVE);

    private static final String[] LABELS ={"What I enjoy: ", "What I feel confident doing: ", "What I want a career to give me: ",
            "What limits my choices: "};
    private static final String[] QUESTIONS = {INTERESTS_Q, CONFIDENCE_Q, EXPECTATIONS_Q, LIMITS_Q};

    enum Step {
        INTERESTS, CONFIDENCE, EXPECTATIONS, LIMITS;

        static Step of(String name) {
            try {
                return name == null ? INTERESTS : valueOf(name);
            } catch (IllegalArgumentException e) {
                return INTERESTS;
            }
        }
    }

    private final GuidanceFlow guidance;
    private final EmbeddingClient embeddings;
    private final RetrievalRules rules;
    private final RetrievalService retrieval;
    private final PromptBuilder prompts;
    private final SkillSuggestions skills;
    private final ProfileService profiles;
    private final AssistantProperties settings;

    public ExplorationFlow(GuidanceFlow guidance, EmbeddingClient embeddings, RetrievalRules rules, RetrievalService retrieval,
            PromptBuilder prompts, SkillSuggestions skills, ProfileService profiles, AssistantProperties settings) {
        this.guidance = guidance;
        this.embeddings = embeddings;
        this.rules = rules;
        this.retrieval = retrieval;
        this.prompts = prompts;
        this.skills = skills;
        this.profiles = profiles;
        this.settings = settings;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public boolean ownsPayWords() {
        return true;
    }

    /** The first question, and the state that makes the next message its answer. */
    public Reply begin(ConversationState state) {
        return fixed(OPENING, List.of(), choices(SKIP, STOP), state.inFlow(NAME, Step.INTERESTS.name(), null));
    }

    @Override
    public Reply handle(TurnContext turn) {
        String said = turn.question().strip();
        String key = said.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
        if (STOP_WORDS.contains(key)) {
            return fixed(STOPPED, List.of(), List.of(), turn.state().leaveFlow());
        }
        Step step = Step.of(turn.state().step());
        String lead = SKIP_WORDS.contains(key) ? "No problem. " : "Thank you. ";
        return switch (step) {
            case INTERESTS -> next(turn, lead + CONFIDENCE_Q, Step.CONFIDENCE);
            case CONFIDENCE -> next(turn, lead + EXPECTATIONS_Q, Step.EXPECTATIONS);
            case EXPECTATIONS -> next(turn, lead + LIMITS_Q, Step.LIMITS);
            case LIMITS -> reflect(turn, said, SKIP_WORDS.contains(key));
        };
    }

    /**
     * Whether an answer to the limits question says there is nothing limiting the student ("nothing", "nothings really."). Such an
     * answer is no answer to reflect on: W3 (2026-10-20) showed a "nothing" given a passage and a reflection about household
     * responsibilities. A blank answer is not "nothing" here; it is a skip.
     */
    static boolean isNothing(String answer) {
        return NOTHING.matcher(answer.strip().replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "")).matches();
    }

    /**
     * The sentence that says how many suggestions the profile had no room for, so the student is not left to wonder why a card
     * is shorter than what they said (W3). The caps are the profile's own ({@link ProfileLimits}).
     */
    static String leftOut(int count) {
        return "I left out " + count + (count == 1 ? " suggestion that did" : " suggestions that did") + " not fit on your profile, "
                + "which holds at most " + ProfileLimits.MAX_INTERESTS + " interests and " + ProfileLimits.MAX_SKILLS + " skills.";
    }

    private static <T> List<T> first(List<T> list, int room) {
        return list.subList(0, Math.min(list.size(), Math.max(room, 0)));
    }

    private Reply next(TurnContext turn, String text, Step step) {
        return fixed(text, List.of(), choices(SKIP, STOP), turn.state().inFlow(NAME, step.name(), null));
    }

    /**
     * The fourth answer is in. One passage is chosen for each answer by rule, the fixed request goes to the model after them, and
     * its grounded reflection is followed by the sentence, the cards and the buttons the platform adds.
     */
    private Reply reflect(TurnContext turn, String lastAnswer, boolean lastSkipped) {
        List<String> answers = answers(turn.history(), Step.LIMITS.ordinal());
        answers.add(lastSkipped || isNothing(lastAnswer) ? "" : lastAnswer);
        ConversationState after = turn.state().leaveFlow();
        if (answers.stream().allMatch(String::isBlank)) {
            return fixed(NOTHING_TO_REFLECT, List.of(), choices(RECOMMEND), after);
        }
        turn.listener().status(TurnListener.Step.SEARCHING);
        List<RetrievedPassage> chosen = new ArrayList<>();
        int[] passageOf = choosePassages(answers, chosen);
        if (chosen.isEmpty()) {
            // The sections are named by a setting; none being in the index means the knowledge base is not what the setting expects.
            throw new KnowledgeBaseUnavailableException("none of the exploration's sections is in the index");
        }
        int first = PassageNumbers.next(turn.history());
        Prompt prompt = prompts.composeFixedRequest(request(answers, passageOf, first), chosen, first, turn.studentBlock());
        Reply reflection = guidance.answerTo(turn, prompt, Grounding.of(new Retrieval(chosen, rules.kbVersion())), null);

        // The cards read the first and third answers (interests) and the second (skills), never the fourth: what limits the
        // student, and anything they say they do not want, is no input to a card or to the ranking (Decision 46).
        List<Card> cards = new ArrayList<>();
        ProfileView profile = profiles.view(turn.userId());
        List<String> haveInterests = profile.interests().stream().map(i -> i.toLowerCase(Locale.ROOT)).toList();
        List<String> interests = new ArrayList<>();
        List<String> said = new ArrayList<>(SkillSuggestions.interestPhrases(answers.get(0), ProfileLimits.MAX_INTEREST_LENGTH));
        said.addAll(SkillSuggestions.interestPhrases(answers.get(2), ProfileLimits.MAX_INTEREST_LENGTH, EXAMPLES_OF_THE_QUESTION));
        for (String phrase : said) {
            if (!haveInterests.contains(phrase.toLowerCase(Locale.ROOT)) && interests.stream().noneMatch(phrase::equalsIgnoreCase)) {
                interests.add(phrase);
            }
        }
        List<String> offeredInterests = first(interests, ProfileLimits.MAX_INTERESTS - profile.interests().size());
        if (!offeredInterests.isEmpty()) {
            cards.add(Proposals.interests(offeredInterests));
        }
        List<String> named = answers.get(1).isBlank() ? List.of() : skills.candidates(answers.get(1), profile.declaredSkills(), true);
        List<String> offered = first(named, ProfileLimits.MAX_SKILLS - profile.declaredSkills().size());
        if (!offered.isEmpty()) {
            cards.add(Proposals.skills(offered));
        }
        int notOffered = interests.size() - offeredInterests.size() + named.size() - offered.size();
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("flow", NAME);
        if (!cards.isEmpty()) {
            more.put("cards", cards.stream().map(Card::toMap).toList());
        }
        List<Map<String, Object>> buttons = new ArrayList<>(choices(RECOMMEND));
        buttons.add(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap());
        more.put("actions", buttons);
        String notice = notOffered > 0 ? "\n\n" + leftOut(notOffered) : "";
        return reflection.withText(reflection.text() + notice + "\n\n" + TO_SEE_CAREERS).withMeta(more).withState(after);
    }

    /**
     * One passage for each answered question, by rule (Decision 69(b)): of the sections named for the step, the passage nearest to
     * the step's question and the student's answer, none taken twice; a skipped question gets none. The passages go into
     * {@code chosen} in the order of the questions, ranked from 1, and the result holds, for each answer, the rank of its passage
     * or 0.
     */
    private int[] choosePassages(List<String> answers, List<RetrievedPassage> chosen) {
        List<Integer> answered = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < answers.size(); i++) {
            if (!answers.get(i).isBlank()) {
                answered.add(i);
                texts.add(QUESTIONS[i] + " " + answers.get(i));
            }
        }
        List<float[]> vectors = embeddings.embed(texts);
        int[] rankOf = new int[answers.size()];
        for (int n = 0; n < answered.size(); n++) {
            int i = answered.get(n);
            List<String> sections = settings.exploration().sections().get(AssistantProperties.Exploration.STEPS.get(i));
            RetrievedPassage best = null;
            for (RetrievedPassage candidate : retrieval.passagesOfSections(sections, vectors.get(n))) {
                boolean taken = chosen.stream().anyMatch(p -> p.passageKey().equals(candidate.passageKey()));
                if (!taken && (best == null || candidate.similarity() > best.similarity())) {
                    best = candidate;
                }
            }
            if (best != null) {
                int rank = chosen.size() + 1;
                chosen.add(new RetrievedPassage(best.passageKey(), best.documentId(), best.documentTitle(), best.text(), rank,
                        best.similarity()));
                rankOf[i] = rank;
            }
        }
        return rankOf;
    }

    /**
     * The model's request, Decision 69(b) word for word. A line is written only for a question that was answered; the answer is
     * cleaned as a review is ({@link CvCoachingFlow#scrub}: no brackets, one line, cut to a length), so it cannot pass as a marker
     * or close a block; and the number is the one its passage is shown under.
     *
     * @param passageOf for each answer, the rank of its passage, or 0 for none
     * @param first the number the first passage is shown under
     */
    static String request(List<String> answers, int[] passageOf, int first) {
        StringBuilder request = new StringBuilder("Student's answers to four questions about what they want from a career:\n");
        for (int i = 0; i < Math.min(LABELS.length, answers.size()); i++) {
            if (answers.get(i).isBlank()) {
                continue;
            }
            request.append(LABELS[i]).append(CvCoachingFlow.scrub(answers.get(i)));
            if (passageOf[i] > 0) {
                request.append(" (passage [").append(first + passageOf[i] - 1).append("])");
            }
            request.append('\n');
        }
        request.append("(Reflect these answers back to the student, in about 120 words. Take the answers one at a time, in the order "
                + "given, and for each write one or two sentences: say in a few words what the student told you, then link it to an "
                + "idea from the passage named beside that answer. End with one small step they could take next to explore, if the "
                + "passages suggest one. Saying back what the student told you needs no number. Do not name or suggest any career, do "
                + "not say which careers would suit them, and do not judge their answers. Every rule above still applies.)");
        return request.toString();
    }

    /**
     * The student's answers to the earlier steps, oldest first: the last {@code count} messages of theirs before this one. A
     * skipped question is an empty answer.
     */
    static List<String> answers(List<Message> history, int count) {
        List<String> found = new ArrayList<>();
        for (int i = history.size() - 1; i >= 0 && found.size() < count; i--) {
            if (history.get(i).getSender() == Message.Sender.STUDENT) {
                String text = history.get(i).getContent().strip();
                String key = text.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
                found.add(0, SKIP_WORDS.contains(key) ? "" : text);
            }
        }
        return found;
    }

    private static List<Map<String, Object>> choices(String... words) {
        List<Map<String, Object>> buttons = new ArrayList<>();
        for (String word : words) {
            buttons.add(NextStep.say(word).toMap());
        }
        return buttons;
    }

    private Reply fixed(String text, List<Card> cards, List<Map<String, Object>> actions, ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        if (!cards.isEmpty()) {
            meta.put("cards", cards.stream().map(Card::toMap).toList());
        }
        meta.put("actions", actions);
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
