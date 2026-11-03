package com.careerguidance.backend.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.auth.PasswordRules;
import com.careerguidance.backend.password.PasswordToken;
import com.careerguidance.backend.password.PasswordTokenRepository;
import com.careerguidance.backend.password.SetPasswordTokens;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * Self-registration (FR-12) and password recovery (FR-11), which share one mechanism: an emailed,
 * single-use, time-limited link to one set-password step (Decision 41(b)).
 *
 * <p>Neither request says whether an account exists. Registration and reset requests return nothing,
 * whatever happened here; the only difference an address makes is whether a message is queued, and it
 * is sent after the response (see {@link AccountMailer}).
 */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofHours(24);

    private final UserRepository users;
    private final PasswordTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final AccountProperties properties;
    private final Clock clock;

    public AccountService(UserRepository users, PasswordTokenRepository tokens, PasswordEncoder passwordEncoder,
            ApplicationEventPublisher events, AccountProperties properties, Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * FR-12. Consent has already been checked by validation (rule 4). A refused domain is the one
     * outcome the caller learns about, because the allowlist is not secret (rule 5).
     */
    @Transactional
    public void register(String email) {
        String address = User.normaliseEmail(email);
        if (!properties.admitsForRegistration(address)) {
            throw new FieldRejectedException("email", "Registration is open to addresses at: "
                    + String.join(", ", properties.registrationEmailDomains()));
        }
        Instant now = clock.instant();
        Optional<User> existing = users.findByEmail(address);
        if (existing.isPresent()) {
            if (isEligible(existing.get())) {
                sendWithinLimits(existing.get(), AccountMessage.Kind.ALREADY_REGISTERED, now);
            }
            return;
        }
        // Checked before the account is created: over the limit, nothing is stored or sent (rule 6).
        if (dailyLimitReached(now)) {
            return;
        }
        User student = users.save(User.newStudent(address, now));
        issueAndQueue(student, AccountMessage.Kind.FINISH_REGISTRATION, now);
    }

    /** FR-11 step 1. Only an active student account is eligible (rule 2); anything else changes nothing. */
    @Transactional
    public void requestReset(String email) {
        Instant now = clock.instant();
        users.findByEmail(User.normaliseEmail(email))
                .filter(AccountService::isEligible)
                .ifPresent(user -> sendWithinLimits(user, AccountMessage.Kind.RESET, now));
    }

    /**
     * The set-password step shared by FR-11 and FR-12. The password rule (Decision 100(a)) is checked before the
     * link is used, so a refused password does not use the link up: first everything that needs no account, then,
     * once the link has named the account, the rule against containing its email address. Every link failure —
     * unknown, expired, used, superseded, tampered, or the account no longer eligible — is the same
     * {@link InvalidLinkException}.
     */
    @Transactional
    public void setPassword(String rawToken, String newPassword) {
        refuseUnless(PasswordRules.unmet(newPassword, null));
        Instant now = clock.instant();
        PasswordToken token = tokens.findByTokenHash(SetPasswordTokens.hash(rawToken))
                .filter(candidate -> candidate.isUsableAt(now))
                .orElseThrow(InvalidLinkException::new);
        User user = users.findById(token.getUserId())
                .filter(AccountService::isEligible)
                .orElseThrow(InvalidLinkException::new);
        refuseUnless(PasswordRules.unmet(newPassword, user.getEmail()));
        if (tokens.markUsedIfUnused(token.getId(), now) == 0) {
            throw new InvalidLinkException();
        }
        user.changePassword(passwordEncoder.encode(newPassword));
        users.save(user);
        tokens.markAllUnusedAsUsed(user.getId(), now);
    }

    private static void refuseUnless(Set<PasswordRules.Rule> unmet) {
        if (!unmet.isEmpty()) {
            throw new FieldRejectedException("newPassword", PasswordRules.message(unmet));
        }
    }

    /** FR-11 rule 2: exists, active, student. An account with no password yet is eligible. */
    private static boolean isEligible(User user) {
        return user.getRole() == Role.STUDENT && user.isActive();
    }

    private void sendWithinLimits(User user, AccountMessage.Kind kind, Instant now) {
        long recentForAccount = tokens.countByUserIdAndCreatedAtAfter(user.getId(), now.minus(HOUR));
        if (recentForAccount >= properties.messagesPerAccountPerHour() || dailyLimitReached(now)) {
            return;
        }
        issueAndQueue(user, kind, now);
    }

    /** Also used by the administrator's create (FR-09 rule 2), so one daily limit governs every message. */
    boolean dailyLimitReached(Instant now) {
        boolean reached = tokens.countByCreatedAtAfter(now.minus(DAY)) >= properties.messagesPerDay();
        if (reached) {
            log.warn("The daily limit on account messages has been reached; a message was not sent.");
        }
        return reached;
    }

    /** Only the latest link works (rule 5); the new one is queued to send after commit. */
    void issueAndQueue(User user, AccountMessage.Kind kind, Instant now) {
        tokens.markAllUnusedAsUsed(user.getId(), now);
        String raw = SetPasswordTokens.newToken();
        tokens.save(new PasswordToken(user.getId(), SetPasswordTokens.hash(raw), now,
                now.plus(properties.linkLifetime())));
        events.publishEvent(new AccountMessage(kind, user.getEmail(), link(raw)));
    }

    /**
     * FR-11 rule 6: the token rides in the URL fragment, which browsers never send to a server or put in
     * a Referer header, so it cannot reach the proxy's or the backend's logs.
     */
    private String link(String rawToken) {
        return properties.baseUrl() + "/set-password#token=" + rawToken;
    }
}
