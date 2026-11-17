package com.careerguidance.backend.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Token settings (FR-01 rule 3).
 *
 * @param signingKey base64 HMAC key, at least 256 bits; secret, supplied only by the environment
 * @param tokenLifetime lifetime of a normal sign-in
 * @param keptTokenLifetime lifetime when "Keep me signed in" is ticked
 * @param adminTokenLifetime lifetime of an administrator's token, whatever "Keep me signed in" says (Decision 153): the
 *        administrator's token can delete other people's data, so it is shortened to 30 minutes when not set
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(String signingKey, Duration tokenLifetime, Duration keptTokenLifetime, Duration adminTokenLifetime) {

    public AuthProperties {
        adminTokenLifetime = adminTokenLifetime == null ? Duration.ofMinutes(30) : adminTokenLifetime;
    }
}
