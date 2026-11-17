package com.careerguidance.backend.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The first administrator account (FR-01 rule 9). Both values come only from the environment
 * ({@code ADMIN_EMAIL}, {@code ADMIN_INITIAL_PASSWORD}). The password is used once, at the first start,
 * and should then be removed from the server's {@code .env}.
 */
@ConfigurationProperties("app.admin")
public record AdminProperties(String email, String initialPassword, boolean purgeEnabled) {

    boolean isConfigured() {
        return email != null && !email.isBlank() && initialPassword != null && !initialPassword.isBlank();
    }
}
