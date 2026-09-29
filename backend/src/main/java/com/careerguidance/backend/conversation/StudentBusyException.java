package com.careerguidance.backend.conversation;

/** The student already has a question being answered (NFR-11). */
public class StudentBusyException extends RuntimeException {

    public StudentBusyException() {
        super("a question from this student is already in progress");
    }
}
