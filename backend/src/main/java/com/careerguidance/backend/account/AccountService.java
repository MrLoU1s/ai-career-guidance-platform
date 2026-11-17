package com.careerguidance.backend.account;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.account.AccountCodes.Purpose;
import com.careerguidance.backend.auth.PasswordRules;
import com.careerguidance.backend.auth.SignInLimitedException;
import com.careerguidance.backend.password.PasswordToken;
import com.careerguidance.backend.password.PasswordTokenRepository;
import com.careerguidance.backend.password.SetPasswordTokens;
import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * Creating an account (FR-12) and recovering a password (FR-11), as Decision 134 changed them (sprint-8e-specification.md): the address
 * is proved by a six-digit code sent to it, and a proved code leads to the one set-password step both always shared. Sign-up is open to
 * any address.
 *
 * <p>Neither request says whether an account exists. Asking for a code returns nothing, whatever happened here; the only difference an
 * address makes is whether, and which, message is queued, and it is sent after the response (see {@link AccountMailer}). A wrong code,
 * an expired one and a code for an address that has none are one answer.
 *
 * <p>An account is created when its code is proved, never when it is asked for, so no account exists for an address nobody proved.
 */
@Service
public class AccountService {

    private final UserRepository users;
    private final PasswordTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final AccountProperties properties;
    private final AccountCodes codes;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AccountService(UserRepository users, PasswordTokenRepository tokens, PasswordEncoder passwordEncoder,
            ApplicationEventPublisher events, AccountProperties properties, AccountCodes codes, TransactionTemplate tx, Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.properties = properties;
        this.codes = codes;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * FR-12 step 1: a code for the address, whoever's it is. Consent has already been checked by validation. An address with an account
     * is sent a code too, in a message that says the account exists (rule 7); an address whose account is not an active student's is
     * sent nothing; a limit refuses in silence. Nothing about the address is stored but the code's own row.
     */
    @Transactional
    public void register(String email, String origin) {
        refuseWhilePaused();
        String address = User.normaliseEmail(email);
        Optional<User> existing = users.findByEmail(address);
        if (existing.isPresent() && !isEligible(existing.get())) {
            return;
        }
        AccountMessage.Kind kind = existing.isPresent() ? AccountMessage.Kind.ALREADY_REGISTERED : AccountMessage.Kind.FINISH_REGISTRATION;
        codes.issue(address, Purpose.REGISTER, origin).ifPresent(code -> events.publishEvent(new AccountMessage(kind, address, code)));
    }

    /** FR-11 step 1. Only an active student account is sent a code (rule 2); anything else changes nothing. */
    @Transactional
    public void requestReset(String email, String origin) {
        String address = User.normaliseEmail(email);
        users.findByEmail(address).filter(AccountService::isEligible)
                .flatMap(user -> codes.issue(address, Purpose.RESET, origin))
                .ifPresent(code -> events.publishEvent(new AccountMessage(AccountMessage.Kind.RESET, address, code)));
    }

    /**
     * The code typed back (FR-12 rules 5 and 8; FR-11). A proved code for a new address creates the account, with the name and the
     * consent the student gave; for an address that has an account it changes nothing on it. Either way it answers with a short-lived,
     * single-use token for the set-password step, which is never emailed.
     *
     * <p>The code is checked outside the transaction that follows, so a wrong try is counted even though this call then fails.
     *
     * @param name the name typed at sign-up; used only when the account is created here
     * @param consentAccepted the consent ticked at sign-up; required when the account is created here
     * @throws InvalidCodeException the code is wrong, expired, used, cancelled or was never sent; one answer for all
     * @throws SignInLimitedException too many wrong tries came from this network
     */
    public String verifyCode(String email, Purpose purpose, String code, String name, boolean consentAccepted, String origin) {
        if (purpose == Purpose.REGISTER) {
            refuseWhilePaused();
        }
        String address = User.normaliseEmail(email);
        Optional<java.time.Duration> wait = codes.waitFor(origin);
        if (wait.isPresent()) {
            throw new SignInLimitedException(wait.get());
        }
        if (!codes.verify(address, purpose, code, origin)) {
            throw new InvalidCodeException();
        }
        return tx.execute(status -> {
            Instant now = clock.instant();
            Optional<User> existing = users.findByEmail(address);
            User user;
            if (existing.isPresent()) {
                user = existing.filter(AccountService::isEligible).orElseThrow(InvalidCodeException::new);
            } else {
                // a reset code is only ever sent to an account; a registration without its consent or name creates nothing
                if (purpose != Purpose.REGISTER || !consentAccepted || name == null || name.isBlank()) {
                    throw new InvalidCodeException();
                }
                user = users.save(User.newStudent(address, name, now));
            }
            return issuePasswordStep(user, now);
        });
    }

    /**
     * The set-password step shared by FR-11 and FR-12. The password rule (Decision 100(a)) is checked before the token is used, so a
     * refused password does not use it up: first everything that needs no account, then, once the token has named the account, the rule
     * against containing its email address. Every token failure (unknown, expired, used, superseded, tampered, or the account no longer
     * eligible) is the same {@link InvalidLinkException}.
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

    /** Decision 153: with sign-up paused, nothing that creates or starts an account goes ahead; one answer, whoever asks. */
    public boolean signUpOpen() {
        return Boolean.TRUE.equals(properties.signUpOpen());
    }

    private void refuseWhilePaused() {
        if (!signUpOpen()) {
            throw new SignUpPausedException();
        }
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

    /** Also checked by the administrator's create (FR-09 rule 2), so one daily limit governs every message. */
    boolean dailyLimitReached(Instant now) {
        return codes.dailyLimitReached(now);
    }

    /** The token for the set-password step: only the latest works, it is stored hashed (FR-11 rule 3) and returned once. */
    private String issuePasswordStep(User user, Instant now) {
        tokens.markAllUnusedAsUsed(user.getId(), now);
        String raw = SetPasswordTokens.newToken();
        tokens.save(new PasswordToken(user.getId(), SetPasswordTokens.hash(raw), now, now.plus(properties.passwordStepLifetime())));
        return raw;
    }

    /** FR-09 rule 2 (as Decision 134 changed it): the message that tells a student an administrator made them an account. No link, no code. */
    void announce(User student) {
        events.publishEvent(new AccountMessage(AccountMessage.Kind.ADMIN_CREATED, student.getEmail(), null));
    }
}
