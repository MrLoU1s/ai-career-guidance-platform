package com.careerguidance.backend.assistant;

/**
 * A conversation was told how the interest check ended, but it is not waiting for one: it is not in an exploration, or the exploration is
 * past its triage (the student typed something else, or went on). Nothing is stored. The screen goes back to the conversation as it is
 * (Decision 83(d)).
 */
public class InterestCheckNotWaitingException extends RuntimeException {

    public static final String MESSAGE = "Nothing is waiting for the interest check in that conversation.";

    public InterestCheckNotWaitingException() {
        super(MESSAGE);
    }
}
