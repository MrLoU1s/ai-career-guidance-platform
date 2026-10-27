package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.MessageView;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.knowledge.RetrievalRules;

/**
 * Exploration for a student who does not know where to start (item G2; Decision 83(f)), led by the model since Decision 95(f) (v2 plan
 * 6.10, M-26). It opens with a <em>triage</em>: one fixed question whose four buttons say what kind of stuck the student is, because
 * an interest test answers only one of them.
 *
 * <ul>
 * <li><b>"I'm not sure how this platform works"</b> sends a fixed question to the grounded chat, and the flow is left.</li>
 * <li><b>"I'd like ideas about careers that could suit me"</b> opens the interest check on its own screen, whose say-back is where the
 *     student keeps facets. Finishing it, or pressing Not now there, returns here ({@link #afterCheck}) with one fixed question; from
 *     the student's answer the model leads, as a guidance turn with the instructions below: a few questions about what they enjoy,
 *     what they feel confident doing and what limits their choices, then a say-back in its own words and the cards the flow ends in
 *     (facets, skills and interests to keep), after which the conversation leaves the flow.</li>
 * <li><b>"I know roughly what I want, but not the next step"</b> is given back to the assistant, which calls next_steps.</li>
 * <li><b>"I feel stuck or unsure of myself"</b> gets kind fixed wording, four ways on and a pointer to the university's counselling
 *     service.</li>
 * </ul>
 * Anything else the student types at the triage ("Or tell me in your own words") is given back: the flow is left and the message is
 * routed as any other. Decision 72's say-back composed by rule, Decision 83(g)(7)'s follow-ups chosen by rule and Decision 70's rules
 * for reading interests and skills out of an answer are gone (plan M-26, M-27). Since Decision 95(e) the model may read the interest
 * result, so nothing of this flow is withheld from a later prompt. What limits the student is theirs to weigh: the instructions tell
 * the model never to rule a career in or out for it (Decision 46).
 */
@Component
public class ExplorationFlow implements Flow {

    static final String NAME = "exploration";

    static final String STOP = "Stop exploring";
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop exploring");

    // ---- the triage: Decision 83(g)(1), word for word -------------------------------------------------------------------------
    static final String TRIAGE = "Let's find a good place to start. Which of these is closest to where you are?";
    static final String TRIAGE_PLATFORM = "I'm not sure how this platform works";
    static final String TRIAGE_CAREERS = "I'd like ideas about careers that could suit me";
    static final String TRIAGE_NEXT_STEP = "I know roughly what I want, but not the next step";
    static final String TRIAGE_STUCK = "I feel stuck or unsure of myself";
    static final String TRIAGE_OWN_WORDS = "Or tell me in your own words.";

    // ---- the stuck path: Decision 83(g)(4), word for word ---------------------------------------------------------------------
    static final String STUCK = "Thank you for telling me. Being unsure is part of deciding, and it is not a sign that something is "
            + "wrong with you. We can start wherever you like:";
    static final String STUCK_INTERESTS = "Find out what kinds of work interest me";
    static final String STUCK_CONFIDENCE = "Ask how to feel more confident about my choices";
    static final String STUCK_PRESSURE = "Talk about pressure from family or others";
    static final String STUCK_PLATFORM = "Show me how this platform works";
    static final String STUCK_COUNSELLING = "If this is weighing on you beyond careers, and you're feeling low or overwhelmed, please talk "
            + "to your university's counselling service.";

    /** The fixed questions the buttons above send to the grounded chat (Decision 83(g)(4)), checked against the knowledge base then. */
    static final String PLATFORM_QUESTION = "How does this platform work?";
    static final String CONFIDENCE_QUESTION = "How do I build confidence about choosing a career?";
    static final String PRESSURE_QUESTION = "How can I cope with family pressure over my career choice?";

    // ---- the one fixed question after the check, the earlier decisions' words ---------------------------------------------------
    static final String INTERESTS_Q = "What kinds of activities do you enjoy, in class or outside it? Think of anything that makes "
            + "the time pass quickly.";
    static final String CONFIDENCE_Q = "Which subjects or tasks do you feel confident you can do well?";
    static final String AFTER_CHECK = "Thank you. Anything you kept from the interest check is on your profile now. To build on it: ";

    static final String STOPPED = "No problem, we can stop here. Ask me whenever you want to look at careers again.";

    /** After this many messages the model led, it is told to say back what it learned and offer the cards. */
    static final int WRAP_UP_AFTER = 5;

    /** The instructions for a message the model leads (Decision 95(f), drafted by Opus 5.5 under Decision 90(m)). */
    static final String LEAD = """
            This conversation
            This is a guided exploration for a student who is not sure which careers could suit them. Lead it: ask one short \
            question at a time, building on their last answer, about what they enjoy doing in class or outside it, what they \
            feel confident doing, and what limits their choices (place, money, time, what their family hopes for). Their \
            interest check, if they took it, and anything they kept from it are in the student block: build on them, and do not \
            ask again what they already say. Do not list or rank careers yet. After four or five questions, or sooner if the \
            student wants to finish, say back in a few sentences what you have learned, in their own words where you can, with \
            no score, fit label or verdict. Then call propose_facets with up to four short statements about the work they would \
            enjoy or would rather avoid, call propose_profile_change for skills and interests they named, and call open with \
            RECOMMENDATIONS. What limits their choices is theirs to weigh: never rule a career in or out for it, and never put \
            it in a statement about the work they enjoy.""";

    static final String WRAP_UP = "\nYou have asked enough questions: say back what you learned and offer the cards now.";

    /** The cards that end the flow. */
    static final Set<String> ENDING_CARDS = Set.of(Proposals.KEEP_FACET, Proposals.ADD_SKILLS, Proposals.ADD_INTERESTS);

    /** The step of the triage; any other step is a count of the messages the model has led. */
    static final String AT_TRIAGE = "TRIAGE";

    private final RetrievalRules rules;
    private final InterestResults results;

    public ExplorationFlow(RetrievalRules rules, InterestResults results) {
        this.rules = rules;
        this.results = results;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** A student exploring may name what they want from a career ("a steady income"), which is not a question about pay. */
    @Override
    public boolean ownsPayWords() {
        return true;
    }

    /** The triage, and the state that makes the next message a choice from it or a way out of it. */
    public Reply begin(ConversationState state) {
        List<Map<String, Object>> buttons = List.of(
                NextStep.question(TRIAGE_PLATFORM, PLATFORM_QUESTION).toMap(),
                NextStep.open(NextStep.INTERESTS, TRIAGE_CAREERS, null).toMap(),
                NextStep.say(TRIAGE_NEXT_STEP).toMap(),
                NextStep.say(TRIAGE_STUCK).toMap());
        return fixed(TRIAGE, buttons, state.inFlow(NAME, AT_TRIAGE, null), TRIAGE_OWN_WORDS);
    }

    /**
     * The student came back from the interest check, finished or declined (Decision 83(d)): one fixed question, after which the model
     * leads. No message of the student's comes with this, so the reply is the conversation's next message by itself.
     *
     * @param done the check ended with a saved result; if the result is gone by now it counts as declined
     * @throws InterestCheckNotWaitingException when the conversation is not at the triage of an exploration
     */
    public Reply afterCheck(ConversationState state, long userId, boolean done) {
        if (!NAME.equals(state.flow()) || !atTriage(state)) {
            throw new InterestCheckNotWaitingException();
        }
        boolean checked = done && results.find(userId).isPresent();
        String text = checked ? AFTER_CHECK + CONFIDENCE_Q : "No problem. " + INTERESTS_Q;
        return fixed(text, List.of(NextStep.say(STOP).toMap()), state.inFlow(NAME, "1", null), null);
    }

    /** At the triage, anything that is not one of its own choices or a way to stop is given back to be routed as any other message. */
    @Override
    public boolean declines(TurnContext turn) {
        if (!atTriage(turn.state())) {
            return false;
        }
        String key = keyOf(turn.question());
        return !STOP_WORDS.contains(key) && !key.equals(keyOf(TRIAGE_STUCK));
    }

    @Override
    public String lead(ConversationState state, String question) {
        if (atTriage(state) || STOP_WORDS.contains(keyOf(question))) {
            return null;
        }
        return OnboardingFlow.led(state) >= WRAP_UP_AFTER ? LEAD + WRAP_UP : LEAD;
    }

    @Override
    public Reply afterLed(Reply reply) {
        return OnboardingFlow.after(reply, NAME, STOP, ENDING_CARDS);
    }

    /** A way out, or the triage's own choice ("I feel stuck"); every other message was given back or is the model's to lead. */
    @Override
    public Reply handle(TurnContext turn) {
        if (STOP_WORDS.contains(keyOf(turn.question()))) {
            return fixed(STOPPED, List.of(), turn.state().leaveFlow(), null);
        }
        List<Map<String, Object>> buttons = List.of(
                NextStep.open(NextStep.INTERESTS, STUCK_INTERESTS, null).toMap(),
                NextStep.question(STUCK_CONFIDENCE, CONFIDENCE_QUESTION).toMap(),
                NextStep.question(STUCK_PRESSURE, PRESSURE_QUESTION).toMap(),
                NextStep.question(STUCK_PLATFORM, PLATFORM_QUESTION).toMap());
        // still at the triage: the first button opens the check, which returns here, and the others leave through the grounded chat
        return fixed(STUCK, buttons, turn.state().inFlow(NAME, AT_TRIAGE, null), STUCK_COUNSELLING);
    }

    /** A conversation begun before Decision 95 may hold one of the old steps: it reads as the triage, which gives any message back. */
    static boolean atTriage(ConversationState state) {
        String step = state.step();
        return step == null || !step.matches("\\d+");
    }

    private static String keyOf(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", "");
    }

    /** @param afterActions a line that goes below the buttons, or null */
    private Reply fixed(String text, List<Map<String, Object>> actions, ConversationState state, String afterActions) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        meta.put("actions", actions);
        if (afterActions != null) {
            meta.put(MessageView.AFTER_ACTIONS, afterActions);
        }
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
