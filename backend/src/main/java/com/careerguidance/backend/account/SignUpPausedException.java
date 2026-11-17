package com.careerguidance.backend.account;

/**
 * Creating accounts is switched off ({@code SIGNUP_OPEN=false}; Decision 153). One answer for everyone, which says nothing about any address
 * or account; signing in and every existing account go on as before.
 */
public class SignUpPausedException extends RuntimeException {

    public static final String MESSAGE = "Creating new accounts is paused for a short while. Please try again later.";

    public SignUpPausedException() {
        super(MESSAGE);
    }
}
