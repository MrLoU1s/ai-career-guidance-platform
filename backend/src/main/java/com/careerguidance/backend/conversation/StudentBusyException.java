package com.careerguidance.backend.conversation;

/**
 * The student already has a request being answered: a chat question or a CV review (NFR-11; Decision 58, R2(d)).
 */
public class StudentBusyException extends RuntimeException {

    /** One message for both screens, since either can be refused because of the other. */
    public static final String MESSAGE =
            "You already have a question or a CV review in progress. Wait for it to finish, then try again.";

    public StudentBusyException() {
        super("a request from this student is already in progress");
    }
}
