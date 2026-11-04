package com.careerguidance.backend.auth;

import java.util.Optional;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-01 rule 5: a signature and an expiry are not enough. The account must still exist, still be
 * active, and still hold the version the token was issued with, so that deactivation (FR-09) and a
 * password reset (FR-11) take effect on the very next request rather than when the token expires. An account whose own deletion is
 * waiting (FR-14) is refused as well, whatever version its token carries.
 *
 * <p>This is a lookup by primary key on each request, not a server session: nothing is stored per
 * sign-in and session creation stays stateless.
 */
public class AccountStateValidator implements OAuth2TokenValidator<Jwt> {

    /** Deliberately one description for every case, so the response reveals nothing about the account. */
    private static final OAuth2Error NO_LONGER_VALID = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN,
            "The token is no longer valid", null);

    private final UserRepository users;

    public AccountStateValidator(UserRepository users) {
        this.users = users;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Optional<User> user = parseId(jwt.getSubject()).flatMap(users::findById);
        Object version = jwt.getClaims().get(TokenService.VERSION_CLAIM);
        boolean valid = user.isPresent()
                && user.get().isActive()
                && !user.get().isLocked()
                && version instanceof Number number
                && number.intValue() == user.get().getTokenVersion();
        return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(NO_LONGER_VALID);
    }

    private static Optional<Long> parseId(String subject) {
        try {
            return Optional.of(Long.valueOf(subject));
        }
        catch (NumberFormatException | NullPointerException ex) {
            return Optional.empty();
        }
    }
}
