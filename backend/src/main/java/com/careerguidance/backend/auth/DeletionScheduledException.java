package com.careerguidance.backend.auth;

import java.time.Instant;

/**
 * FR-14 rule 3: the right password for an account whose own deletion is waiting. No token is issued; the student is told the date and
 * offered to restore it (409). Raised only after the password matched, so it reveals nothing to someone without it.
 */
public class DeletionScheduledException extends RuntimeException {

    public static final String MESSAGE = "This account is due to be deleted. Restore it to sign in.";

    /** FR-14 rule 4: the date has passed, and the account is no longer restored. */
    public static final String TOO_LATE = "This account can no longer be restored.";

    private final Instant due;
    private final boolean tooLate;

    public DeletionScheduledException(Instant due, boolean tooLate) {
        super(tooLate ? TOO_LATE : MESSAGE);
        this.due = due;
        this.tooLate = tooLate;
    }

    public Instant due() {
        return due;
    }

    public boolean tooLate() {
        return tooLate;
    }
}
