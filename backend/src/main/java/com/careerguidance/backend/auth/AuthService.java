package com.careerguidance.backend.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * Sign-in (FR-01). Every failure — unknown address, wrong password, deactivated account, or an account
 * whose password has not been set yet — ends in the same {@link InvalidCredentialsException}, and a
 * password check runs in every case so that response time does not reveal which one it was (rule 7).
 *
 * <p>Before any of that, the limit on failed sign-ins (Decision 100(b)): an address or origin with too many recent
 * failures waits, whatever the password, and is told how long.
 */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final SignInLimit limit;
    private final java.time.Clock clock;

    /** A real hash of a throwaway value, checked when there is no real hash to check against. */
    private final String timingDecoy;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens, SignInLimit limit,
            java.time.Clock clock) {
        this.clock = clock;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.limit = limit;
        this.timingDecoy = passwordEncoder.encode("timing-decoy-not-a-password");
    }

    public record SignedIn(String accessToken, Instant expiresAt, Role role) {
    }

    /**
     * FR-01 sign-in. An account whose own deletion is waiting (FR-14 rule 3) is told so after its password matched, and given no token.
     *
     * @throws DeletionScheduledException the password matched and the account is locked
     */
    @Transactional(readOnly = true)
    public SignedIn signIn(String email, String password, boolean keepSignedIn, String origin) {
        User user = checked(email, password, origin);
        if (user.isLocked()) {
            throw new DeletionScheduledException(user.getDeletionDueAt(), !user.getDeletionDueAt().isAfter(clock.instant()));
        }
        TokenService.IssuedToken token = tokens.issue(user, keepSignedIn);
        return new SignedIn(token.value(), token.expiresAt(), user.getRole());
    }

    /**
     * FR-14 rule 4: "Restore my account". The same checks as sign-in; a locked account whose date has not passed is unlocked, with
     * nothing removed, and signed in. An account that is not locked is simply signed in.
     *
     * @throws DeletionScheduledException with {@code tooLate} once the date has passed
     */
    @Transactional
    public SignedIn restore(String email, String password, boolean keepSignedIn, String origin) {
        User user = checked(email, password, origin);
        if (user.isLocked()) {
            if (!user.getDeletionDueAt().isAfter(clock.instant())) {
                throw new DeletionScheduledException(user.getDeletionDueAt(), true);
            }
            user.restore();
            users.save(user);
        }
        TokenService.IssuedToken token = tokens.issue(user, keepSignedIn);
        return new SignedIn(token.value(), token.expiresAt(), user.getRole());
    }

    /** The account the address and password name, after the limit and with the same timing for every failure (rule 7). */
    private User checked(String email, String password, String origin) {
        String address = User.normaliseEmail(email);
        Optional<Duration> wait = limit.waitFor(address, origin);
        if (wait.isPresent()) {
            throw new SignInLimitedException(wait.get());
        }
        Optional<User> found = users.findByEmail(address);
        String hash = found.filter(User::hasPassword).map(User::getPasswordHash).orElse(timingDecoy);
        // bcrypt reads at most 72 bytes; a longer input cannot be anyone's password (FR-11 rule 8).
        boolean matches = PasswordRules.fitsHashingLimit(password)
                ? passwordEncoder.matches(password, hash)
                : passwordEncoder.matches("", timingDecoy);

        if (found.isEmpty() || !found.get().hasPassword() || !found.get().isActive() || !matches) {
            limit.recordFailure(address, origin);
            throw new InvalidCredentialsException();
        }
        limit.recordSuccess(address, origin);
        return found.get();
    }
}
