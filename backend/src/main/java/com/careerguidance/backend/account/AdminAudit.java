package com.careerguidance.backend.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * The record of what an administrator did (Decision 153; V37). Called by each administrator action inside its own transaction, so an action
 * that fails leaves no row and an action that succeeds always leaves one. It writes the administrator's account number (the token's subject),
 * the action, the account concerned as a number, and a count; never an address, a name or anything a student wrote.
 */
@Component
public class AdminAudit {

    /** The actions recorded; a fixed list so the table stays easy to read. */
    public static final String CREATE_ACCOUNT = "CREATE_ACCOUNT";
    public static final String DEACTIVATE = "DEACTIVATE";
    public static final String REACTIVATE = "REACTIVATE";
    public static final String LOOK_UP = "LOOK_UP";
    public static final String DELETE_STUDENT = "DELETE_STUDENT";
    public static final String PURGE_STUDENTS = "PURGE_STUDENTS";
    public static final String IMPORT_DATASETS = "IMPORT_DATASETS";
    public static final String SIGN_UP_PAUSED = "SIGN_UP_PAUSED";
    public static final String SIGN_UP_RESUMED = "SIGN_UP_RESUMED";
    public static final String ADMIN_SIGN_IN = "ADMIN_SIGN_IN";
    public static final String ADMIN_SIGN_IN_FAILED = "ADMIN_SIGN_IN_FAILED";

    /** Why a student was deactivated: a fixed list, never free text, so the record cannot come to hold anything personal. */
    public static final java.util.Set<String> REASONS = java.util.Set.of("ABUSE", "REQUEST", "TEST", "OTHER");

    private final JdbcTemplate jdbc;

    public AdminAudit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One row; {@code targetId} and {@code count} may be null. */
    public void record(String action, Long targetId, Integer count) {
        record(action, targetId, count, null, null);
    }

    /** One row with a reason (a deactivation) or an outcome (an import); either may be null. */
    public void record(String action, Long targetId, Integer count, String reason, String outcome) {
        recordFor(currentAdministrator(), action, targetId, count, reason, outcome);
    }

    /**
     * One row for a named administrator, for the moments when nobody is signed in yet: an administrator's sign-in, and a failed try at it.
     * The account number is the administrator's own, never what was typed.
     */
    public void recordFor(long adminId, String action, Long targetId, Integer count, String reason, String outcome) {
        jdbc.update("INSERT INTO admin_actions (admin_id, action, target_id, count, reason, outcome) VALUES (?, ?, ?, ?, ?, ?)",
                adminId, action, targetId, count, reason, outcome);
    }

    private static long currentAdministrator() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        try {
            return Long.parseLong(authentication.getName());
        }
        catch (RuntimeException ex) {
            // only reachable if a caller is not behind the administrator role; refuse rather than record "nobody"
            throw new IllegalStateException("An administrator action was recorded with no administrator signed in.");
        }
    }
}
