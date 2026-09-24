package com.careerguidance.backend.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Token settings (FR-01 rule 3).
 *
 * @param signingKey base64 HMAC key, at least 256 bits; secret, supplied only by the environment
 * @param tokenLifetime lifetime of a normal sign-in
 * @param keptTokenLifetime lifetime when "Keep me signed in" is ticked
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(String signingKey, Duration tokenLifetime, Duration keptTokenLifetime) {
}
