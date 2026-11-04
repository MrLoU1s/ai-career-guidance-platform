package com.careerguidance.backend.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.llm.ConsentGate;
import com.careerguidance.backend.llm.ConsentRequiredException;
import com.careerguidance.backend.user.User;

/**
 * The consent check in front of the hosted model: a student below {@link User#CONSENT_VERSION} is refused. An administrator holds
 * no consent (they have no profile or conversation) and is not gated, and an unknown account is refused like an unconsented one. A
 * student whose own deletion is waiting (FR-14; Decision 112(a)) is refused like one too: the gate stands in front of the one door
 * text leaves through, so no feature and no background job can send a locked account's data.
 */
@Component
public class JdbcConsentGate implements ConsentGate {

    private final JdbcTemplate jdbc;

    public JdbcConsentGate(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void require(long userId) {
        // a locked account (FR-14) is refused here too: nothing of it reaches the model, from a turn or from any background job
        Boolean agreed = jdbc.query("SELECT role <> 'STUDENT' OR (consent_version >= ? AND deletion_due_at IS NULL) FROM users "
                + "WHERE user_id = ?",
                rs -> rs.next() ? rs.getBoolean(1) : Boolean.FALSE, User.CONSENT_VERSION, userId);
        if (!Boolean.TRUE.equals(agreed)) {
            throw new ConsentRequiredException();
        }
    }
}
