package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.ProfileLimits;

/**
 * Exploration for a student who does not know what they want (item G2). It follows Social Cognitive Career Theory, the lens
 * Chapter 2 uses: what the student enjoys (interests), what they feel able to do (self-efficacy), what they hope a career
 * will give them (outcome expectations), and what limits their choices (constraints). The four questions are fixed and make no
 * model call. After the fourth, the answers are put to the guidance flow as one question, so the one grounded call reflects them
 * back from the career-planning material, with its citations and its refusal to guess like any other answer; then the interests
 * named are offered as a profile change (a card, saved only on the student's press) and the recommendations are one button away.
 * It reuses FR-02 and FR-04 and adds no ranking of its own.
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

    public ExplorationFlow(GuidanceFlow guidance, EmbeddingClient embeddings, RetrievalRules rules) {
        this.guidance = guidance;
        this.embeddings = embeddings;
        this.rules = rules;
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

    private Reply next(TurnContext turn, String text, Step step) {
        return fixed(text, List.of(), choices(SKIP, STOP), turn.state().inFlow(NAME, step.name(), null));
    }

    /**
     * The fourth answer is in: the four are put to the guidance flow as one question, and its grounded answer is the
     * reflection. A card offers the interests named, and the recommendations are one button away.
     */
    private Reply reflect(TurnContext turn, String lastAnswer, boolean lastSkipped) {
        List<String> answers = answers(turn.history(), Step.LIMITS.ordinal());
        answers.add(lastSkipped ? "" : lastAnswer);
        String question = reflection(answers);
        ConversationState after = turn.state().leaveFlow();
        if (question == null) {
            return fixed(NOTHING_TO_REFLECT, List.of(), choices(RECOMMEND), after);
        }
        TurnContext composed = new TurnContext(turn.userId(), turn.conversationId(), question, turn.history(), after,
                embeddings.embed(List.of(question)), Detection.rule(Intent.ASK), Entities.NONE, turn.studentBlock(),
                turn.careerTitles(), turn.listener());
        turn.listener().status(TurnListener.Step.SEARCHING);
        Reply answer = guidance.answer(composed);

        Map<String, Object> more = new LinkedHashMap<>();
        more.put("flow", NAME);
        List<String> interests = SkillSuggestions.interestPhrases(answers.get(0), ProfileLimits.MAX_INTEREST_LENGTH);
        if (!interests.isEmpty()) {
            more.put("cards", List.of(Proposals.interests(interests).toMap()));
        }
        List<Map<String, Object>> buttons = new ArrayList<>(choices(RECOMMEND));
        buttons.add(NextStep.open(NextStep.PROFILE, "Open my profile", null).toMap());
        more.put("actions", buttons);
        return answer.withMeta(more).withState(after);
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

    /** The one question the four answers make, or null when none was given. Draft wording, to be settled by Opus (Part 16). */
    static String reflection(List<String> answers) {
        String[] labels = {"What I enjoy: ", "What I feel confident doing: ", "What I want a career to give me: ",
                "What limits my choices: "};
        StringBuilder question = new StringBuilder("I am not sure which career to choose. Using the career-planning material, "
                + "help me think about it.");
        boolean any = false;
        for (int i = 0; i < Math.min(labels.length, answers.size()); i++) {
            String answer = answers.get(i);
            if (!answer.isBlank()) {
                question.append(' ').append(labels[i]).append(answer.replaceAll("\\s+", " ")).append(answer.endsWith(".") ? "" : ".");
                any = true;
            }
        }
        return any ? question.toString() : null;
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
