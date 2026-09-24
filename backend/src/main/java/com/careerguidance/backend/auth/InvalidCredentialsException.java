package com.careerguidance.backend.auth;

/**
 * The one sign-in failure (FR-01 exceptions). It carries no detail about which check failed.
 */
public class InvalidCredentialsException extends RuntimeException {

    public static final String MESSAGE = "Email or password is incorrect.";

    public InvalidCredentialsException() {
        super(MESSAGE);
    }
}
