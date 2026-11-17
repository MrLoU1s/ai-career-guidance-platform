package com.careerguidance.backend.account;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for creating an account (FR-12) and recovering a password (FR-11), as Decision 134 changed them: a six-digit code by email
 * in place of every link, and sign-up open to any address (there is no allowlist of domains any more; {@code REGISTRATION_EMAIL_DOMAINS}
 * is read by nothing).
 *
 * @param baseUrl the platform's public address ({@code APP_BASE_URL}): where Google returns a sign-in to; fixed by configuration and never
 *        taken from a request's Host header, which an attacker controls (host-header injection), and behind the tunnel is plain http
 * @param mailFrom the sender address ({@code MAIL_FROM})
 * @param codeLifetime how long a code works
 * @param codeResendWait how soon an address may be sent another code
 * @param codesPerAddressPerHour the most codes an address is sent in an hour
 * @param codesPerOriginPerHour the most codes sent at one network's asking in an hour
 * @param codeTries the wrong tries that cancel a code
 * @param codeTriesPerOrigin the wrong tries from one network, within {@code codeTriesWindow}, before it waits {@code codeTriesWait}
 * @param passwordStepLifetime how long the token a proved code gives for the set-password step works
 * @param messagesPerDay the daily limit on account messages, kept below the relay's daily quota
 */
@ConfigurationProperties("app.account")
public record AccountProperties(String baseUrl, String mailFrom, Duration codeLifetime, Duration codeResendWait,
        int codesPerAddressPerHour, int codesPerOriginPerHour, int codeTries, int codeTriesPerOrigin, Duration codeTriesWindow,
        Duration codeTriesWait, Duration passwordStepLifetime, int messagesPerDay, Boolean signUpOpen) {

    public AccountProperties {
        // Decision 153: open unless SIGNUP_OPEN says otherwise
        signUpOpen = signUpOpen == null ? Boolean.TRUE : signUpOpen;
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("app.account.base-url is not set. Supply APP_BASE_URL in .env.");
        }
        if (mailFrom == null || mailFrom.isBlank()) {
            throw new IllegalStateException("app.account.mail-from is not set. Supply MAIL_FROM in .env.");
        }
        baseUrl = baseUrl.strip().replaceAll("/+$", "");
        codeLifetime = codeLifetime == null ? Duration.ofMinutes(10) : codeLifetime;
        codeResendWait = codeResendWait == null ? Duration.ofSeconds(60) : codeResendWait;
        codesPerAddressPerHour = codesPerAddressPerHour <= 0 ? 5 : codesPerAddressPerHour;
        codesPerOriginPerHour = codesPerOriginPerHour <= 0 ? 20 : codesPerOriginPerHour;
        codeTries = codeTries <= 0 ? 5 : codeTries;
        codeTriesPerOrigin = codeTriesPerOrigin <= 0 ? 30 : codeTriesPerOrigin;
        codeTriesWindow = codeTriesWindow == null ? Duration.ofMinutes(15) : codeTriesWindow;
        codeTriesWait = codeTriesWait == null ? Duration.ofSeconds(60) : codeTriesWait;
        passwordStepLifetime = passwordStepLifetime == null ? Duration.ofMinutes(15) : passwordStepLifetime;
        messagesPerDay = messagesPerDay <= 0 ? 80 : messagesPerDay;
    }
}
