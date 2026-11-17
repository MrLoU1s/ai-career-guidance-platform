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

    private final JdbcTemplate jdbc;

    public AdminAudit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One row; {@code targetId} and {@code count} may be null. */
    public void record(String action, Long targetId, Integer count) {
        jdbc.update("INSERT INTO admin_actions (admin_id, action, target_id, count) VALUES (?, ?, ?, ?)",
                currentAdministrator(), action, targetId, count);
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
