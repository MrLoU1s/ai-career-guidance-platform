package com.careerguidance.backend.account;

/**
 * Every set-password link failure. One message covers expired, used, superseded and tampered links,
 * so the response says nothing about which (FR-11 not-output).
 */
public class InvalidLinkException extends RuntimeException {

    public static final String MESSAGE = "This step has expired. Ask for a new code and choose your password again.";

    public InvalidLinkException() {
        super(MESSAGE);
    }
}
