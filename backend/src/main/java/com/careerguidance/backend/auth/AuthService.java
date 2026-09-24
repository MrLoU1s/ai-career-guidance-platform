package com.careerguidance.backend.auth;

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
 */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;

    /** A real hash of a throwaway value, checked when there is no real hash to check against. */
    private final String timingDecoy;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.timingDecoy = passwordEncoder.encode("timing-decoy-not-a-password");
    }

    public record SignedIn(String accessToken, Instant expiresAt, Role role) {
    }

    @Transactional(readOnly = true)
    public SignedIn signIn(String email, String password, boolean keepSignedIn) {
        Optional<User> found = users.findByEmail(User.normaliseEmail(email));
        String hash = found.filter(User::hasPassword).map(User::getPasswordHash).orElse(timingDecoy);
        // bcrypt reads at most 72 bytes; a longer input cannot be anyone's password (FR-11 rule 8).
        boolean matches = PasswordRules.fitsHashingLimit(password)
                ? passwordEncoder.matches(password, hash)
                : passwordEncoder.matches("", timingDecoy);

        if (found.isEmpty() || !found.get().hasPassword() || !found.get().isActive() || !matches) {
            throw new InvalidCredentialsException();
        }
        User user = found.get();
        TokenService.IssuedToken token = tokens.issue(user, keepSignedIn);
        return new SignedIn(token.value(), token.expiresAt(), user.getRole());
    }
}
