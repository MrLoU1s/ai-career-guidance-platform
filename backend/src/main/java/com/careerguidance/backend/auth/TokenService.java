package com.careerguidance.backend.auth;

import java.time.Clock;
import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;

/**
 * Issues the one access token of FR-01 rule 3. There is no refresh token.
 */
@Service
public class TokenService {

    /** The claim carrying the account's role; read back as the ROLE_ authority. */
    public static final String ROLE_CLAIM = "role";

    /** The claim carrying {@code users.token_version}; checked on every request (FR-01 rule 5). */
    public static final String VERSION_CLAIM = "ver";

    private final JwtEncoder encoder;
    private final AuthProperties properties;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, AuthProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    public record IssuedToken(String value, Instant expiresAt) {
    }

    public IssuedToken issue(User user, boolean keepSignedIn) {
        Instant now = clock.instant();
        // Decision 153: an administrator's token is short and "Keep me signed in" does not lengthen it
        Instant expiresAt = user.getRole() == Role.ADMINISTRATOR
                ? now.plus(properties.adminTokenLifetime())
                : now.plus(keepSignedIn ? properties.keptTokenLifetime() : properties.tokenLifetime());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(user.getId()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(ROLE_CLAIM, user.getRole().name())
                .claim(VERSION_CLAIM, user.getTokenVersion())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(value, expiresAt);
    }
}
