package com.careerguidance.backend.recommendation;

/**
 * The student has saved no note about what they enjoy (Decision 73), so there is nothing to rank for the list "Careers close to what
 * you said you enjoy". Nothing is sent to the recommender and nothing is stored. The screen treats it as "no such list", not a fault.
 */
public class AspirationMissingException extends RuntimeException {

    public static final String MESSAGE = "You have not saved a note about what you enjoy. Add one on your profile to see careers close to it.";

    public AspirationMissingException() {
        super(MESSAGE);
    }
}
