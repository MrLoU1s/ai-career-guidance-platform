package com.careerguidance.backend.conversation;

/**
 * "Show me a stronger version" was asked in a conversation whose latest message is not the guidance on an answer of 20 words or more:
 * it is not a practice interview, the answer already has its stronger version (or was skipped, or was too short), or the session has
 * nothing to rewrite (Decision 83(e)). The button is shown only where this cannot happen; this is the server not trusting the screen.
 * Nothing is generated and nothing is stored.
 */
public class RewriteNotAvailableException extends RuntimeException {

    public static final String MESSAGE = "There is no answer here to write a stronger version of.";

    public RewriteNotAvailableException() {
        super(MESSAGE);
    }
}
