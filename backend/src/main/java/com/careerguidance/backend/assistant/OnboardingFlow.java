package com.careerguidance.backend.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;

/**
 * Conversational onboarding (item G1), led by the model since Decision 95(f) (v2 plan 6.10, M-27): the profile built by talking
 * instead of filling in the form. The first message is fixed, so the conversation opens at once; from the student's first answer
 * the model leads, as a guidance turn with the instructions below, asking one question at a time for the programme, skills,
 * interests and route preferences, and taking what one answer gives without asking for it again. It ends by offering the changes as
 * cards through {@code propose_profile_change}; the conversation then leaves the flow.
 *
 * <p>Nothing is saved by the flow or the model. Each card offers the change and the student presses Add, and the screen saves it
 * through the Profile endpoint, so FR-02's caps and messages apply. The student can stop at any time ("Stop setting up my profile"),
 * which needs no model, and the Profile form stays as the alternative. Decision 70's rules for reading skills and interests out of
 * an answer are gone: the model reads them, the card shows them, and the student decides.
 */
@Component
public class OnboardingFlow implements Flow {

    static final String NAME = "onboarding";

    static final String STOP = "Stop setting up my profile";
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop setting up my profile");

    static final String PROGRAMME_Q = "Which degree programme are you studying?";

    static final String OPENING = "Let's set up your profile, one question at a time. Nothing is saved until you press Add on a "
            + "card, and you can stop whenever you like. " + PROGRAMME_Q;
    static final String STOPPED = "No problem, we can stop here. You can finish your profile on the Profile screen, or ask me to set "
            + "it up again whenever you like.";

    /** After this many messages the model led, it is told to offer the cards with what it has. */
    static final int WRAP_UP_AFTER = 6;

    /** The instructions for a message the model leads (Decision 95(f), drafted by Opus 5.5 under Decision 90(m)). */
    static final String LEAD = """
            This conversation
            The student asked to set up their profile in conversation, and the platform's first message asked for their degree \
            programme. Lead it: ask one short question at a time, building on what they said, to learn their programme, a few \
            things they are good at (skills or subjects), a few interests, and whether they would rather avoid a compulsory \
            internship or pupillage, or extra professional exams. One answer may give more than one of these: do not ask for \
            what they have already told you. Do not search or list careers while setting up. When you have the programme and \
            at least one skill, or the student wants to finish, call propose_profile_change once with everything they told you, \
            in their own words, a few words for each skill and interest; then say that each card is added only when they press \
            Add, and that they can then ask for their career recommendations. If they ask something else, answer it as usual \
            and then return to the next question.""";

    static final String WRAP_UP = "\nYou have asked enough questions: offer the cards now with what the student has told you.";

    /** The cards that end the flow: the profile changes it offers. */
    static final Set<String> ENDING_CARDS = Set.of(Proposals.ADD_SKILLS, Proposals.ADD_INTERESTS, Proposals.SET_PROGRAMME,
            Proposals.SET_ROUTES);

    private final RetrievalRules rules;

    public OnboardingFlow(RetrievalRules rules) {
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** The first question, and the state that makes the next message the model's to lead. */
    public Reply begin(ConversationState state) {
        return reply(OPENING, List.of(NextStep.say(STOP).toMap()), state.inFlow(NAME, "1", null));
    }

    @Override
    public String lead(ConversationState state, String question) {
        if (isStop(question)) {
            return null;
        }
        return led(state) >= WRAP_UP_AFTER ? LEAD + WRAP_UP : LEAD;
    }

    @Override
    public Reply afterLed(Reply reply) {
        return after(reply, NAME, STOP, ENDING_CARDS);
    }

    /** Only a way out reaches here: every other message is the model's to lead. */
    @Override
    public Reply handle(TurnContext turn) {
        return reply(STOPPED, List.of(), turn.state().leaveFlow());
    }

    static boolean isStop(String question) {
        return STOP_WORDS.contains(question.strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", ""));
    }

    /** How many messages the model has led in this flow, from the state's step. */
    static int led(ConversationState state) {
        try {
            return state.step() == null ? 1 : Integer.parseInt(state.step());
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /**
     * A led reply as a flow stores it: once it offers one of the cards the flow ends in, the conversation leaves the flow (remembered
     * as finished, for "what now?"); before that the flow goes on, its count raised, with a button to stop.
     */
    static Reply after(Reply reply, String flow, String stop, Set<String> endingCards) {
        ConversationState state = reply.state();
        if (offers(reply, endingCards)) {
            return reply.withState(state.inFlow(flow, null, null).leaveFlow());
        }
        if (!flow.equals(state.flow())) {
            return reply;
        }
        List<Map<String, Object>> actions = new ArrayList<>();
        if (reply.meta().get("actions") instanceof List<?> list) {
            for (Object action : list) {
                if (action instanceof Map<?, ?> map) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    map.forEach((key, value) -> copy.put(String.valueOf(key), value));
                    actions.add(copy);
                }
            }
        }
        actions.add(NextStep.say(stop).toMap());
        return reply.withMeta(Map.of("actions", actions, "flow", flow))
                .withState(state.inFlow(flow, String.valueOf(led(state) + 1), state.goal()));
    }

    private static boolean offers(Reply reply, Set<String> endingCards) {
        if (!(reply.meta().get("cards") instanceof List<?> cards)) {
            return false;
        }
        for (Object card : cards) {
            if (card instanceof Map<?, ?> map && endingCards.contains(String.valueOf(map.get("action")))) {
                return true;
            }
        }
        return false;
    }

    private Reply reply(String text, List<Map<String, Object>> actions, ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        meta.put("actions", actions);
        return new Reply(text, new Grounding(rules.kbVersion(), List.of()), meta, state);
    }
}
