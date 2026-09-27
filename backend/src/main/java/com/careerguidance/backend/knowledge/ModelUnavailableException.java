package com.careerguidance.backend.knowledge;

/** The model server could not be reached, timed out, or answered with something unusable (FR-03 exceptions). */
public class ModelUnavailableException extends RuntimeException {

    public ModelUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public ModelUnavailableException(String message) {
        super(message);
    }
}
