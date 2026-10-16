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

    /** The model's and retrieval's unavailability exceptions pass through untouched; nothing is stored on a failure. */
    Reply handle(TurnContext turn);
}
