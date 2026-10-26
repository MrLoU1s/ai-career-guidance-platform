package com.careerguidance.backend.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.llm.ConsentGate;
import com.careerguidance.backend.llm.ConsentRequiredException;
import com.careerguidance.backend.user.User;

/**
 * The consent check in front of the hosted model: a student below {@link User#CONSENT_VERSION} is refused. An administrator holds
 * no consent (they have no profile or conversation) and is not gated, and an unknown account is refused like an unconsented one.
 */
@Component
public class JdbcConsentGate implements ConsentGate {

    private final JdbcTemplate jdbc;

    public JdbcConsentGate(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void require(long userId) {
        Boolean agreed = jdbc.query("SELECT role <> 'STUDENT' OR consent_version >= ? FROM users WHERE user_id = ?",
                rs -> rs.next() ? rs.getBoolean(1) : Boolean.FALSE, User.CONSENT_VERSION, userId);
        if (!Boolean.TRUE.equals(agreed)) {
            throw new ConsentRequiredException();
        }
    }
}
