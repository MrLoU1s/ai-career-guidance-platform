package com.careerguidance.backend.account;

/**
 * Every set-password link failure. One message covers expired, used, superseded and tampered links,
 * so the response says nothing about which (FR-11 not-output).
 */
public class InvalidLinkException extends RuntimeException {

    public static final String MESSAGE = "This link is invalid or has expired. Request a new one.";

    public InvalidLinkException() {
        super(MESSAGE);
    }
}
