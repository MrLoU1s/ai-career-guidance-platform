package com.careerguidance.backend.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-14 (Decision 112(a); sprint-8b-specification.md): a student's own deletion of their account, scheduled. The press locks the
 * account at once (every session ends, sign-in only restores it, the consent gate refuses it the model, the background jobs skip it,
 * the administrator's list leaves it out); after {@code app.account.deletion.after} (14 days) a daily job deletes it through FR-10's
 * deletion, the {@code users} row and its cascade (Decision 55(c)). Until then signing in and pressing Restore gives it back whole.
 *
 * <p>The routes take nothing but the token: no account can be named, so no student can reach another's (NFR-05).
 */
public final class AccountDeletion {

    private AccountDeletion() {
    }

    /** When the account would be, or is to be, deleted. */
    public record DeletionView(Instant deletionDueAt) {
    }

    @RestController
    @RequestMapping("/api/account/deletion")
    @PreAuthorize("hasRole('STUDENT')")
    public static class Controller {

        private final UserRepository users;
        private final TransactionTemplate tx;
        private final Clock clock;
        private final Duration after;

        public Controller(UserRepository users, TransactionTemplate tx, Clock clock,
                @Value("${app.account.deletion.after:14d}") Duration after) {
            this.users = users;
            this.tx = tx;
            this.clock = clock;
            this.after = after;
        }

        /** Now plus the period, to the second: what is stored is what the student is told. */
        private Instant dueFromNow() {
            return clock.instant().plus(after).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        }

        /** The date a deletion pressed now would happen, for the confirmation to name (FR-14 rule 1). Changes nothing. */
        @GetMapping
        public DeletionView preview(@AuthenticationPrincipal Jwt token) {
            return new DeletionView(dueFromNow());
        }

        /** FR-14 rule 2: the account is locked now and deleted at the date returned. The token used here stops working at once. */
        @PostMapping
        @ResponseStatus(HttpStatus.OK)
        public DeletionView schedule(@AuthenticationPrincipal Jwt token) {
            return tx.execute(status -> {
                User user = users.findById(Long.valueOf(token.getSubject())).orElseThrow();
                Instant due = dueFromNow();
                user.scheduleDeletion(due);
                users.save(user);
                return new DeletionView(due);
            });
        }
    }

    /**
     * FR-14 rule 5: every day, the accounts whose date has passed are deleted, one at a time, each with everything held for it, by the
     * same statement as the administrator's deletion. Only the count is logged.
     */
    @Component
    public static class Job {

        private static final Logger log = LoggerFactory.getLogger(Job.class);

        private final JdbcTemplate jdbc;
        private final TransactionTemplate tx;
        private final Clock clock;

        public Job(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
            this.jdbc = jdbc;
            this.tx = tx;
            this.clock = clock;
        }

        @Scheduled(cron = "${app.account.deletion.cron:0 0 3 * * *}", zone = "${app.account.deletion.zone:Africa/Nairobi}")
        public void run() {
            deleteDue();
        }

        /** Deletes every student account whose own deletion is due; returns how many. */
        public int deleteDue() {
            List<Long> due = jdbc.queryForList("SELECT user_id FROM users WHERE role = ? AND deletion_due_at IS NOT NULL "
                    + "AND deletion_due_at <= ? ORDER BY deletion_due_at", Long.class, Role.STUDENT.name(),
                    java.sql.Timestamp.from(clock.instant()));
            int deleted = 0;
            for (Long id : due) {
                // each in its own transaction, and checked again inside it: a restore in between keeps the account
                Integer one = tx.execute(status -> jdbc.update("DELETE FROM users WHERE user_id = ? AND role = ? AND deletion_due_at "
                        + "IS NOT NULL AND deletion_due_at <= ?", id, Role.STUDENT.name(), java.sql.Timestamp.from(clock.instant())));
                deleted += one == null ? 0 : one;
            }
            if (deleted > 0) {
                log.info("{} account(s) whose own deletion was due were deleted.", deleted);
            }
            return deleted;
        }
    }
}
