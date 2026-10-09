package com.careerguidance.backend.recommendation;

/**
 * The profile lacks what a ranking needs: a programme and at least one declared skill (G-f point 3; UC-04's
 * alternate flow). The student is directed to the profile; nothing is sent to the recommender and nothing is stored.
 */
public class ProfileInsufficientException extends RuntimeException {

    public static final String MESSAGE =
            "Recommendations need your programme and at least one skill. Add them to your profile, then come back.";

    public ProfileInsufficientException() {
        super(MESSAGE);
    }
}
