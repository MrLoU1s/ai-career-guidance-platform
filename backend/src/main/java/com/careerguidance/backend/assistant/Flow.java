package com.careerguidance.backend.assistant;

/**
 * One conversational flow of the assistant (design record 3.3): guidance, and later onboarding, exploration,
 * interview practice and CV coaching. A flow is a small state machine with its own steps, prompt and allowed tools;
 * all of them share the retrieval core, the generation guard and the model client. The engine holds the guard around
 * a turn, so a flow only decides what the turn says.
 */
public interface Flow {

    /** A short stable name, recorded with the turn once messages carry their flow. */
    String name();

    /**
     * Whether a message in this flow may use the words that otherwise get the fixed reply about pay and demand. A flow that asks
     * what the student wants from a career (item G2) invites "a steady income", which is not a question about pay.
     */
    default boolean ownsPayWords() {
        return false;
    }

    /**
     * Whether this flow gives a message back instead of handling it: the conversation then leaves the flow and the message is routed
     * as any other (a distress rule, a tool, the grounded chat). The exploration's first step does so for anything that is not one of
     * its own choices, since the triage ends with "Or tell me in your own words" (Decision 83(g)(1)).
     */
    default boolean declines(TurnContext turn) {
        return false;
    }

    /** The model's and retrieval's unavailability exceptions pass through untouched; nothing is stored on a failure. */
    Reply handle(TurnContext turn);
}
