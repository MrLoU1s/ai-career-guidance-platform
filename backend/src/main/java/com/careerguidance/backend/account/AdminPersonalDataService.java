package com.careerguidance.backend.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.auth.AdminProperties;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-10 for the administrator (Decision 54, Decision 55): find a named person, delete one student's account and
 * everything held for it, or delete every student's.
 *
 * <p>The deletion is the {@code users} row alone. Every table that holds a student's data reaches it through a
 * foreign key with {@code ON DELETE CASCADE}, so the database removes the rest in the same transaction and a
 * failure part-way removes nothing. A schema test fails the build if a table is added that does not (FR-10 rule 8).
 * The one table the cascade cannot reach is the anonymous pilot table of the interest check (Decision 89(d)), which names no account,
 * so a purge of every student empties it as well; deleting one student cannot, because no row says whose it is.
 * Nothing here touches the knowledge base or the careers data, and an administrator's account is never a target.
 */
@Service
public class AdminPersonalDataService {

    private static final Logger log = LoggerFactory.getLogger(AdminPersonalDataService.class);

    /** What the administrator may see of the account they are about to delete: account facts, no content. */
    /** @param deletionDueAt when the student's own deletion is due (FR-14), or null; the administrator can still delete at once */
    public record LookupView(Long id, String email, Role role, boolean active, boolean passwordSet, java.time.Instant deletionDueAt,
            boolean consentCurrent) {
    }

    public record PurgeResult(int deleted) {
    }

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final AdminAudit audit;
    private final AdminProperties adminProperties;

    public AdminPersonalDataService(UserRepository users, JdbcTemplate jdbc, AdminAudit audit, AdminProperties adminProperties) {
        this.users = users;
        this.jdbc = jdbc;
        this.audit = audit;
        this.adminProperties = adminProperties;
    }

    /** FR-10 rule 1. The address arrives in a request body, never a URL, so no access log records it (A8). */
    @Transactional
    public LookupView lookup(String email) {
        User user = users.findByEmail(User.normaliseEmail(email)).orElseThrow(AdminRefusedException::accountNotFound);
        audit.record(AdminAudit.LOOK_UP, user.getId(), null);
        return new LookupView(user.getId(), user.getEmail(), user.getRole(), user.isActive(), user.hasPassword(),
                user.getDeletionDueAt(), user.getRole() == Role.STUDENT && user.getConsentVersion() >= User.CONSENT_VERSION);
    }

    /** FR-10 rule 2. Nothing identifying the student is logged. */
    @Transactional
    public void deleteStudent(long id) {
        User user = users.findById(id).orElseThrow(AdminRefusedException::accountNotFound);
        if (user.getRole() != Role.STUDENT) {
            throw AdminRefusedException.notAStudent();
        }
        users.delete(user);
        users.flush();
        audit.record(AdminAudit.DELETE_STUDENT, id, null);
        log.info("Personal data for one student was deleted.");
    }

    /**
     * FR-10 rule 3. The statement runs first and the count is checked after it, inside the same transaction: if it
     * is not the number the administrator was shown, the exception rolls the deletion back and nothing is lost.
     * That closes the gap a check-then-delete would leave for someone who registered in between.
     */
    @Transactional
    public PurgeResult purgeStudents(long expectedCount) {
        if (!adminProperties.purgeEnabled()) {
            throw AdminRefusedException.purgeDisabled();
        }
        int deleted = users.deleteAllByRole(Role.STUDENT);
        if (deleted != expectedCount) {
            throw AdminRefusedException.studentCountChanged();
        }
        // Decision 89(d): the anonymous pilot rows are linked to no account, so the cascade does not reach them; a purge empties the table too
        jdbc.update("DELETE FROM interest_pilot_responses");
        // Decision 134: a sign-up or reset code hangs from no account (it may be asked for before one exists), so the purge empties its
        // table too; a row holds only keyed hashes, and is deleted within a day in any case
        jdbc.update("DELETE FROM account_codes");
        audit.record(AdminAudit.PURGE_STUDENTS, null, deleted);
        log.info("Personal data for {} students was deleted.", deleted);
        return new PurgeResult(deleted);
    }
}
