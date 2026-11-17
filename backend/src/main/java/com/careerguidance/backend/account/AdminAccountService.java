package com.careerguidance.backend.account;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.auth.AdminProperties;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-09 for the administrator (Decision 54, Decision 55): list accounts, create a student account that the
 * student completes through an emailed link, and deactivate or reactivate a student.
 *
 * <p>Nothing here can make an administrator. A created account is always a student, the role is never read
 * from a request, and the actions refuse an administrator's id, which is also why an administrator cannot lock
 * out any administrator, themselves included (Decision 55(b), (f)).
 */
@Service
public class AdminAccountService {

    /** FR-09 rule 1 (A7): the newest accounts, at most this many. */
    static final int LIST_LIMIT = 200;

    /** What the administrator may see of an account. No password, hash or token version, and nothing a student wrote. */
    public record AccountView(Long id, String email, Role role, boolean active, boolean passwordSet,
            Instant consentedAt) {

        static AccountView of(User user) {
            return new AccountView(user.getId(), user.getEmail(), user.getRole(), user.isActive(),
                    user.hasPassword(), user.getConsentedAt());
        }
    }

    /**
     * {@code total} is every account and {@code students} the student accounts among them: the purge screen
     * shows the second and sends it back, so a purge deletes what the administrator was shown (FR-10 rule 3).
     * {@code purgeEnabled} says whether the server allows "delete every student's data" at all (Decision 153), so the screen can leave the control out.
     */
    public record AccountList(List<AccountView> accounts, long total, long students, int shown, boolean purgeEnabled) {
    }

    private final UserRepository users;
    private final AccountService accountService;
    private final AccountProperties properties;
    private final Clock clock;
    private final AdminAudit audit;
    private final AdminProperties adminProperties;

    public AdminAccountService(UserRepository users, AccountService accountService, AccountProperties properties,
            Clock clock, AdminAudit audit, AdminProperties adminProperties) {
        this.audit = audit;
        this.adminProperties = adminProperties;
        this.users = users;
        this.accountService = accountService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AccountList list() {
        // FR-14 rule 3: an account whose own deletion is waiting is left out of the list; the lookup of a named person still finds it
        List<AccountView> shown = users.findByDeletionDueAtIsNull(PageRequest.of(0, LIST_LIMIT, Sort.by(Sort.Direction.DESC, "id")))
                .stream().map(AccountView::of).toList();
        return new AccountList(shown, users.count(), users.countByRole(Role.STUDENT), shown.size(),
                adminProperties.purgeEnabled());
    }

    /**
     * FR-09 rule 2. The administrator's attestation that the student has seen and accepted the consent statement
     * is checked by validation on the request (A4); it is what sets {@code consented_at}.
     */
    @Transactional
    public AccountView create(String email) {
        String address = User.normaliseEmail(email);
        if (users.findByEmail(address).isPresent()) {
            throw AdminRefusedException.addressInUse();
        }
        Instant now = clock.instant();
        if (accountService.dailyLimitReached(now)) {
            throw AdminRefusedException.dailyLimitReached();
        }
        User student = users.save(User.newStudent(address, now));
        // Decision 134: no link and no code in this message; the student asks for a code with "Forgot password?"
        accountService.announce(student);
        audit.record(AdminAudit.CREATE_ACCOUNT, student.getId(), null);
        return AccountView.of(student);
    }

    /** FR-09 rule 3. Repeating it is harmless (rule 6). */
    @Transactional
    public AccountView deactivate(long id) {
        User student = student(id);
        student.deactivate();
        audit.record(AdminAudit.DEACTIVATE, student.getId(), null);
        return AccountView.of(users.save(student));
    }

    /** FR-09 rule 4. */
    @Transactional
    public AccountView reactivate(long id) {
        User student = student(id);
        student.reactivate();
        audit.record(AdminAudit.REACTIVATE, student.getId(), null);
        return AccountView.of(users.save(student));
    }

    private User student(long id) {
        User user = users.findById(id).orElseThrow(AdminRefusedException::accountNotFound);
        if (user.getRole() != Role.STUDENT) {
            throw AdminRefusedException.notAStudent();
        }
        return user;
    }
}
