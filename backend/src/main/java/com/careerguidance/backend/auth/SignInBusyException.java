package com.careerguidance.backend.auth;

/**
 * Every place for a password check was taken for the whole wait (Decision 153). It says nothing about the address or the
 * password, and it is not a failed sign-in: the limit on failures does not count it.
 */
public class SignInBusyException extends RuntimeException {

    public static final String MESSAGE = "Sign-in is busy right now. Wait a few seconds and try again.";

    private final long retryAfterSeconds;

    public SignInBusyException(long retryAfterSeconds) {
        super(MESSAGE);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
