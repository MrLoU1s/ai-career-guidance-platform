package com.careerguidance.backend.conversation;

/**
 * "Helpful / not helpful" was sent for a message that is not an answer the platform built from its sources: the student's own
 * message, a fixed reply, or a message of another conversation (item X3). The buttons are shown only where this cannot happen;
 * this is the server not trusting the screen. Nothing is stored.
 */
public class FeedbackNotAvailableException extends RuntimeException {

    public static final String MESSAGE = "You can only rate an answer.";

    public FeedbackNotAvailableException() {
        super(MESSAGE);
    }
}
