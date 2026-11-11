package com.careerguidance.backend.account;

/**
 * A code that does not prove its address (Decision 134; FR-12 rule 5): wrong, expired, already used, cancelled by a newer code or by
 * too many wrong tries, or never sent. One exception and one sentence for all of them, so the answer never says which, nor whether the
 * address has an account.
 */
public class InvalidCodeException extends RuntimeException {

    public static final String MESSAGE = "That code is not right, or it has expired. Check it, or ask for a new one.";

    public InvalidCodeException() {
        super(MESSAGE);
    }
}
