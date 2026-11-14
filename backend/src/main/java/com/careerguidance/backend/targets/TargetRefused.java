package com.careerguidance.backend.targets;

import org.springframework.http.HttpStatus;

/**
 * A direction profile that could not be given, with its status and the sentence the screen shows (Decision 149): a title that is
 * not a career, one already in the catalogue, one with a figure or an address in it, a profile not found, or a profile the model
 * could not write within the rules after one retry. Mapped in {@code ApiExceptionHandler}.
 */
public class TargetRefused extends RuntimeException {

    private final HttpStatus status;

    public TargetRefused(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    static TargetRefused unprocessable(String message) {
        return new TargetRefused(HttpStatus.UNPROCESSABLE_CONTENT, message);
    }

    /** A profile that does not exist; the same words whatever the reason. */
    static TargetRefused notFound() {
        return new TargetRefused(HttpStatus.NOT_FOUND, "That direction's profile was not found.");
    }
}
