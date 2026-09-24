package com.careerguidance.backend.account;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for registration (FR-12) and recovery (FR-11).
 *
 * @param baseUrl where emailed links point ({@code APP_BASE_URL}); fixed by configuration and never
 *        taken from a request's Host header, which an attacker controls (host-header injection)
 * @param mailFrom the sender address ({@code MAIL_FROM})
 * @param linkLifetime how long a set-password link works (FR-11 rule 4)
 * @param messagesPerAccountPerHour limit (a) of FR-11 rule 9
 * @param messagesPerDay limit (b) of FR-11 rule 9, kept below the relay's daily quota
 * @param registrationEmailDomains FR-12 rule 5; empty means any domain may register
 */
@ConfigurationProperties("app.account")
public record AccountProperties(String baseUrl, String mailFrom, Duration linkLifetime, int messagesPerAccountPerHour,
        int messagesPerDay, List<String> registrationEmailDomains) {

    public AccountProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("app.account.base-url is not set. Supply APP_BASE_URL in .env.");
        }
        if (mailFrom == null || mailFrom.isBlank()) {
            throw new IllegalStateException("app.account.mail-from is not set. Supply MAIL_FROM in .env.");
        }
        baseUrl = baseUrl.strip().replaceAll("/+$", "");
        registrationEmailDomains = registrationEmailDomains == null ? List.of()
                : registrationEmailDomains.stream()
                        .map(String::strip).filter(domain -> !domain.isEmpty())
                        .map(domain -> domain.toLowerCase(Locale.ROOT)).toList();
    }

    /** The domain must match exactly, so {@code strathmore.edu} does not admit {@code x.strathmore.edu}. */
    boolean admitsForRegistration(String normalisedEmail) {
        if (registrationEmailDomains.isEmpty()) {
            return true;
        }
        String domain = normalisedEmail.substring(normalisedEmail.lastIndexOf('@') + 1);
        return registrationEmailDomains.contains(domain);
    }
}
