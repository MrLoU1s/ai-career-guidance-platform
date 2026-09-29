package com.careerguidance.backend.conversation;

/** No answer could be produced now: the sanity check failed (FR-03 exceptions). Nothing is stored, nothing retried. */
public class AnswerUnavailableException extends RuntimeException {

    public AnswerUnavailableException(String message) {
        super(message);
    }
}
