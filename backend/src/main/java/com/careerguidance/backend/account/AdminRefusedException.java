package com.careerguidance.backend.account;

import org.springframework.http.HttpStatus;

/**
 * An administrator's request that the platform refuses for a reason the administrator is told (FR-09 exceptions).
 * The public account endpoints never say why they refused, because that would reveal whether an address has an
 * account; the administrator is authenticated, so these do. The optional field is reported in the same
 * field-level shape as Bean Validation.
 */
public class AdminRefusedException extends RuntimeException {

    private final HttpStatus status;
    private final String field;

    private AdminRefusedException(HttpStatus status, String field, String message) {
        super(message);
        this.status = status;
        this.field = field;
    }

    /** An unknown account id. */
    public static AdminRefusedException accountNotFound() {
        return new AdminRefusedException(HttpStatus.NOT_FOUND, null, "Account not found.");
    }

    /** FR-09 rule 5: the actions apply to student accounts only. */
    public static AdminRefusedException notAStudent() {
        return new AdminRefusedException(HttpStatus.CONFLICT, null,
                "Only student accounts can be changed here.");
    }

    /** FR-09 rule 2: the address already has an account. */
    public static AdminRefusedException addressInUse() {
        return new AdminRefusedException(HttpStatus.CONFLICT, "email", "An account with that address already exists.");
    }

    /** FR-09 rule 2: nothing is created past the platform-wide daily message limit. */
    public static AdminRefusedException dailyLimitReached() {
        return new AdminRefusedException(HttpStatus.TOO_MANY_REQUESTS, null,
                "The daily limit on account messages has been reached. Nothing was created.");
    }

    /** FR-10 rule 3: the purge deletes what the administrator was shown, not whoever registered since. */
    public static AdminRefusedException studentCountChanged() {
        return new AdminRefusedException(HttpStatus.CONFLICT, null,
                "The number of student accounts changed. Look again before deleting.");
    }

    /** Decision 153: "delete every student's data" is switched off on this server (ADMIN_PURGE_ENABLED). */
    public static AdminRefusedException purgeDisabled() {
        return new AdminRefusedException(HttpStatus.FORBIDDEN, null,
                "Deleting every student's data is switched off on this server.");
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** The request field the refusal concerns, or null when it concerns the request as a whole. */
    public String getField() {
        return field;
    }
}
