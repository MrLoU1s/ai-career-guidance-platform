package com.careerguidance.backend.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.auth.AdminProperties;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-09 for the administrator (Decision 54, 55, 154): find accounts, and deactivate or reactivate a student.
 *
 * <p>Nothing here can make an account or an administrator, and there is no way to create an account for someone (Decision 154). The
 * actions refuse an administrator's id, which is also why an administrator cannot lock out any administrator, themselves included
 * (Decision 55(b), (f)).
 *
 * <p>What an administrator may see of an account is its facts, never anything a student wrote: whether it is active, whether a password
 * was chosen, which consent statement it agreed to and whether that is the current one, when it was made, and nothing else.
 */
@Service
public class AdminAccountService {

    /** The most accounts one page returns. */
    static final int MAX_PAGE = 100;

    /** The states the list can be narrowed to. A student whose own deletion is waiting is in none of them (FR-14 rule 3). */
    static final Set<String> STATES = Set.of("all", "active", "deactivated", "waiting");

    /**
     * What the administrator may see of an account. No password, hash or token version, and nothing a student wrote.
     *
     * @param consentCurrent true when the account agreed to the current consent statement; false means the student is asked again
     *        at their next sign-in and, until they agree, the assistant cannot answer them
     * @param createdAt when the account was made; null for an administrator's and for none that has no record
     */
    public record AccountView(Long id, String email, Role role, boolean active, boolean passwordSet, Instant consentedAt,
            int consentVersion, boolean consentCurrent, Instant createdAt) {
    }

    /**
     * {@code total} is every account and {@code students} the student accounts among them: the purge screen shows the second and sends it
     * back, so a purge deletes what the administrator was shown (FR-10 rule 3). {@code matching} is how many the search and filter found,
     * {@code shown} how many this page holds. {@code pendingDeletion} counts the students whose own deletion is waiting: they are left out
     * of the list (FR-14 rule 3) and only counted. {@code purgeEnabled} says whether the server allows "delete every student's data" at all.
     */
    public record AccountList(List<AccountView> accounts, long total, long students, long matching, int shown, int page,
            int pageSize, long pendingDeletion, boolean purgeEnabled) {
    }

    private static final String COLUMNS = "user_id, email, role, active, password_hash IS NOT NULL AS password_set, consented_at, "
            + "consent_version, created_at";

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final AdminAudit audit;
    private final AdminProperties adminProperties;

    public AdminAccountService(UserRepository users, JdbcTemplate jdbc, AdminAudit audit, AdminProperties adminProperties) {
        this.users = users;
        this.jdbc = jdbc;
        this.audit = audit;
        this.adminProperties = adminProperties;
    }

    @Transactional(readOnly = true)
    public AccountList list(String query, String state, int page, int size) {
        String wanted = state == null || !STATES.contains(state) ? "all" : state;
        int pageSize = size < 1 ? 50 : Math.min(size, MAX_PAGE);
        int pageNumber = Math.max(page, 0);

        // FR-14 rule 3: an account whose own deletion is waiting is left out of the list; the lookup of a named person still finds it
        StringBuilder where = new StringBuilder("deletion_due_at IS NULL");
        List<Object> arguments = new ArrayList<>();
        String needle = query == null ? "" : query.strip().toLowerCase();
        if (!needle.isEmpty()) {
            where.append(" AND email LIKE ? ESCAPE '\\'");
            arguments.add("%" + needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        switch (wanted) {
            case "active" -> where.append(" AND role = 'STUDENT' AND active AND password_hash IS NOT NULL");
            case "deactivated" -> where.append(" AND role = 'STUDENT' AND NOT active");
            case "waiting" -> where.append(" AND role = 'STUDENT' AND active AND password_hash IS NULL");
            default -> { }
        }

        Long matching = jdbc.queryForObject("SELECT count(*) FROM users WHERE " + where, Long.class, arguments.toArray());
        List<Object> pageArguments = new ArrayList<>(arguments);
        pageArguments.add(pageSize);
        pageArguments.add((long) pageNumber * pageSize);
        List<AccountView> rows = jdbc.query("SELECT " + COLUMNS + " FROM users WHERE " + where
                + " ORDER BY user_id DESC LIMIT ? OFFSET ?", AdminAccountService::view, pageArguments.toArray());
        Long pending = jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT' AND deletion_due_at IS NOT NULL",
                Long.class);
        return new AccountList(rows, users.count(), users.countByRole(Role.STUDENT), matching == null ? 0 : matching, rows.size(),
                pageNumber, pageSize, pending == null ? 0 : pending, adminProperties.purgeEnabled());
    }

    /** FR-09 rule 3. Repeating it is harmless (rule 6). The reason is one of the fixed list and is kept in the administrator's record. */
    @Transactional
    public AccountView deactivate(long id, String reason) {
        String why = reason == null ? "" : reason.strip().toUpperCase();
        if (!AdminAudit.REASONS.contains(why)) {
            throw AdminRefusedException.reasonRequired();
        }
        User student = student(id);
        student.deactivate();
        users.save(student);
        audit.record(AdminAudit.DEACTIVATE, student.getId(), null, why, null);
        return one(id);
    }

    /** FR-09 rule 4. */
    @Transactional
    public AccountView reactivate(long id) {
        User student = student(id);
        student.reactivate();
        users.save(student);
        audit.record(AdminAudit.REACTIVATE, student.getId(), null);
        return one(id);
    }

    private User student(long id) {
        User user = users.findById(id).orElseThrow(AdminRefusedException::accountNotFound);
        if (user.getRole() != Role.STUDENT) {
            throw AdminRefusedException.notAStudent();
        }
        return user;
    }

    private AccountView one(long id) {
        users.flush();
        return jdbc.queryForObject("SELECT " + COLUMNS + " FROM users WHERE user_id = ?", AdminAccountService::view, id);
    }

    private static AccountView view(ResultSet rs, int row) throws SQLException {
        int version = rs.getInt("consent_version");
        java.sql.Timestamp consented = rs.getTimestamp("consented_at");
        java.sql.Timestamp created = rs.getTimestamp("created_at");
        Role role = Role.valueOf(rs.getString("role"));
        return new AccountView(rs.getLong("user_id"), rs.getString("email"), role, rs.getBoolean("active"),
                rs.getBoolean("password_set"), consented == null ? null : consented.toInstant(), version,
                role == Role.STUDENT && version >= User.CONSENT_VERSION, created == null ? null : created.toInstant());
    }
}
