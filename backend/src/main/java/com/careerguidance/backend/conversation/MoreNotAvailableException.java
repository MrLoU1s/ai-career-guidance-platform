package com.careerguidance.backend.conversation;

/**
 * "Tell me more" was asked when the conversation's latest message is not an answer built from passages, or is itself a "Tell
 * me more" answer (item X2; Decision 66(g)). The button is shown only where this cannot happen; this is the server not
 * trusting the screen. Nothing is generated and nothing is stored.
 */
public class MoreNotAvailableException extends RuntimeException {

    public static final String MESSAGE = "There is nothing more to add to the latest answer.";

    public MoreNotAvailableException() {
        super(MESSAGE);
    }
}
