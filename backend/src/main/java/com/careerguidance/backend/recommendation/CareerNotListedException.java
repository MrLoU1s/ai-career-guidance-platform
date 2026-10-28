package com.careerguidance.backend.recommendation;

/** The career asked about is not an active career, so there is nothing to explain (Decision 94 option 6). */
public class CareerNotListedException extends RuntimeException {

    public static final String MESSAGE = "That career is not in the platform's list.";

    public CareerNotListedException() {
        super(MESSAGE);
    }
}
