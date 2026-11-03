package com.careerguidance.backend.recommendation;

/**
 * The profile lacks what a ranking needs: a programme and at least one declared skill (G-f point 3; UC-04's
 * alternate flow). The student is directed to the profile; nothing is sent to the recommender and nothing is stored.
 */
public class ProfileInsufficientException extends RuntimeException {

    public static final String MESSAGE =
            "Recommendations need your programme and at least one skill. Add them to your profile, then come back.";

    /**
     * Decision 102(d), N-1: under the picture method a list is made from whatever is known, so it is refused only when nothing is: no
     * kind of work the student wants, and no programme, course, skill or fact they bring.
     */
    public static final String NOTHING_KNOWN = "Recommendations need something about you first. Take the interest check, or add your "
            + "programme and skills to your profile, then come back.";

    public ProfileInsufficientException() {
        super(MESSAGE);
    }

    public ProfileInsufficientException(String message) {
        super(message);
    }
}
