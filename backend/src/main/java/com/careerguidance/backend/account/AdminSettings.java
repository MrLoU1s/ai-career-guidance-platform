package com.careerguidance.backend.account;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The settings an administrator changes while the server runs (Decision 154; V38 {@code app_settings}). Only one so far: whether new accounts
 * may be created. The server's own setting ({@code SIGNUP_OPEN}) is the starting value and applies until the administrator has set one;
 * after that the stored value wins, so closing sign-up in the middle of a flood takes effect on the next request and needs no restart.
 */
@Component
public class AdminSettings {

    static final String SIGN_UP_OPEN = "sign_up_open";

    private final JdbcTemplate jdbc;
    private final AccountProperties properties;

    public AdminSettings(JdbcTemplate jdbc, AccountProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /** True when new accounts may be created: the stored value if the administrator has set one, otherwise the server's setting. */
    public boolean signUpOpen() {
        List<String> stored = jdbc.queryForList("SELECT value FROM app_settings WHERE name = ?", String.class, SIGN_UP_OPEN);
        if (stored.isEmpty()) {
            return Boolean.TRUE.equals(properties.signUpOpen());
        }
        return "true".equals(stored.getFirst());
    }

    /** Whether the administrator has set sign-up here, so the screen can say the value no longer comes from the server's file. */
    public boolean signUpSetHere() {
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM app_settings WHERE name = ?", Integer.class, SIGN_UP_OPEN);
        return rows != null && rows > 0;
    }

    public void setSignUpOpen(boolean open) {
        jdbc.update("INSERT INTO app_settings (name, value, updated_at) VALUES (?, ?, now()) "
                + "ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value, updated_at = now()", SIGN_UP_OPEN, String.valueOf(open));
    }
}
