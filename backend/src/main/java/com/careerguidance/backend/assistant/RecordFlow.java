package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;

/**
 * A guided conversation that adds one entry to the student's record (FR-13 rule 4; v2 plan 6.18), begun from "Tell the assistant about
 * it" on the record screen and led by the model as onboarding is (Decision 95(f)): one question at a time for what it was, why they
 * did it, the tools or methods, their own part, the result and a link, then the entry offered as a card through
 * {@code propose_record_entry}. Nothing is saved by the flow or the model: the student presses "Add to my record" on the card and the
 * screen saves it through the record's own endpoint, with its limits. The student can stop at any time, which needs no model.
 */
@Component
public class RecordFlow implements Flow {

    static final String NAME = "record";

    static final String STOP = "Stop adding to my record";
    private static final Set<String> STOP_WORDS = Set.of("stop", "cancel", "exit", "quit", "stop adding to my record");

    static final String OPENING = "Let's add something to your record, one question at a time. It could be a project, a job or "
            + "attachment, a club or volunteering, a course or a certificate. Nothing is saved until you press Add on the card at the "
            + "end, and you can stop whenever you like. What would you like to add?";
    static final String STOPPED = "No problem, we can stop here. You can add entries with the form on the CV coaching screen, or ask "
            + "me again whenever you like.";

    /** After this many messages the model led, it is told to offer the card with what it has. */
    static final int WRAP_UP_AFTER = 6;

    /** The instructions for a message the model leads (FR-13 rule 4; drafted by Opus 5.5 under Decision 90(m)). */
    static final String LEAD = """
            This conversation
            The student asked to add one thing to their record (for a CV), and the platform's first message asked what. Lead it: \
            ask one short question at a time, building on what they said, to learn what it was, why they did it, the tools or \
            methods they used, their own part in it, what came of it (a result, a number only if they give one), and a link if \
            there is one; for a project, whether it is built, started, or only an idea. One answer may give more than one of \
            these: do not ask again for what they have told you. Use only what they say; never add a fact, a figure or a result. \
            When you have what it was and their part, or the student wants to finish, call propose_record_entry once, with the \
            title and lines in their own words, short and plain; then say that it is added only when they press Add, and that \
            they can then use it in a CV. If they ask something else, answer it as usual and then return to the next question.""";

    static final String WRAP_UP = "\nYou have asked enough questions: offer the card now with what the student has told you.";

    /** The card that ends the flow. */
    static final Set<String> ENDING_CARDS = Set.of(Proposals.ADD_RECORD_ENTRY);

    private final RetrievalRules rules;

    public RecordFlow(RetrievalRules rules) {
        this.rules = rules;
    }

    @Override
    public String name() {
        return NAME;
    }

    public Reply begin(ConversationState state) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        meta.put("actions", List.of(NextStep.say(STOP).toMap()));
        return new Reply(OPENING, new Grounding(rules.kbVersion(), List.of()), meta, state.inFlow(NAME, "1", null));
    }

    @Override
    public String lead(ConversationState state, String question) {
        if (isStop(question)) {
            return null;
        }
        return OnboardingFlow.led(state) >= WRAP_UP_AFTER ? LEAD + WRAP_UP : LEAD;
    }

    @Override
    public Reply afterLed(Reply reply) {
        return OnboardingFlow.after(reply, NAME, STOP, ENDING_CARDS);
    }

    /** Only a way out reaches here: every other message is the model's to lead. */
    @Override
    public Reply handle(TurnContext turn) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("covered", true);
        meta.put("flow", NAME);
        meta.put("actions", List.of());
        return new Reply(STOPPED, new Grounding(rules.kbVersion(), List.of()), meta, turn.state().leaveFlow());
    }

    static boolean isStop(String question) {
        return STOP_WORDS.contains(question.strip().toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\s]+$", ""));
    }
}
