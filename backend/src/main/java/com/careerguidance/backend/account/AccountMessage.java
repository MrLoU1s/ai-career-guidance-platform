package com.careerguidance.backend.account;

/**
 * One message to send once the transaction that issued its code has committed (Decision 134: a six-digit code, never a link). It
 * carries a working code and an address, so {@link #toString()} is redacted: nothing that logs an event can leak either.
 *
 * @param code the code to type back, or null for a message that carries none (an administrator-created account)
 */
record AccountMessage(Kind kind, String to, String code) {

    enum Kind {
        /** FR-12 rule 2: a new address. */
        FINISH_REGISTRATION,
        /** FR-12 rule 3: someone registered an address that already has an account. */
        ALREADY_REGISTERED,
        /** FR-11: a reset request. */
        RESET,
        /** FR-09 (Decision 55): an administrator created the account; the student chooses the password. */
        ADMIN_CREATED
    }

    @Override
    public String toString() {
        return "AccountMessage[kind=" + kind + ", to=<redacted>, code=<redacted>]";
    }
}
