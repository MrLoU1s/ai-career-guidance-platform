package com.careerguidance.backend.llm;

/** The student has not yet agreed to the current consent statement, so nothing of theirs may be sent to the hosted model. */
public class ConsentRequiredException extends RuntimeException {

    public static final String MESSAGE =
            "The consent statement has changed. Please read and agree to it before using the assistant.";

    public ConsentRequiredException() {
        super(MESSAGE);
    }
}
