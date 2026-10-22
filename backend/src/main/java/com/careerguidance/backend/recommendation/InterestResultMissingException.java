package com.careerguidance.backend.recommendation;

/**
 * The student has not taken the interest check (or deleted its result), so there is nothing to rank for the list "Careers linked to
 * your interests" (Decision 83(b)). Nothing is read from the datasets and nothing is stored. The screen treats it as "no such
 * list yet" and offers the check, not as a fault.
 */
public class InterestResultMissingException extends RuntimeException {

    public static final String MESSAGE = "You have not taken the interest check yet. Take it to see careers linked to your interests.";

    public InterestResultMissingException() {
        super(MESSAGE);
    }
}
