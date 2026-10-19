package com.careerguidance.backend.assistant;

import org.springframework.http.HttpStatus;

/**
 * A practice-interview request the platform refuses (item G3; FR-06's exceptions), before anything is generated and with nothing
 * stored. Each says why in words the student reads as sent: the career cannot be chosen (no career, a retired one, one that does
 * not exist), the answer is longer than the maximum, or the session has finished.
 */
public class InterviewRefusedException extends RuntimeException {

    public static final String NOT_SELECTABLE = "That career can't be chosen for a practice interview. Choose one from the list.";
    public static final String FINISHED = "This practice session has finished. Start a new one from Interview practice.";

    private final HttpStatus status;

    public InterviewRefusedException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** FR-06: an answer above the maximum length is rejected before any generation. */
    public static InterviewRefusedException tooLong(int length, int max) {
        return new InterviewRefusedException(HttpStatus.UNPROCESSABLE_CONTENT, "Please keep your answer to " + max
                + " characters or fewer. Yours has " + length + ".");
    }

    public static InterviewRefusedException notSelectable() {
        return new InterviewRefusedException(HttpStatus.UNPROCESSABLE_CONTENT, NOT_SELECTABLE);
    }

    public static InterviewRefusedException finished() {
        return new InterviewRefusedException(HttpStatus.CONFLICT, FINISHED);
    }
}
