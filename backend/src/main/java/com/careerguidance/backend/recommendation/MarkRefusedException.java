package com.careerguidance.backend.recommendation;

/**
 * A career could not be marked "Interested" or "Not for me" (Decision 94 option 5): the student's memory is off, the career is not
 * active, or the mark is not one of the two. Nothing was stored; the message says which, in plain words.
 */
public class MarkRefusedException extends RuntimeException {

    public MarkRefusedException(String message) {
        super(message);
    }
}
