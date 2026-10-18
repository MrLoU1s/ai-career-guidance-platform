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

    /** The model's and retrieval's unavailability exceptions pass through untouched; nothing is stored on a failure. */
    Reply handle(TurnContext turn);
}
