package com.careerguidance.backend.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The limit on failed sign-ins (Decision 100(b)), in {@code app.auth.sign-in-limit}.
 *
 * @param perAddress failures for one email address, within the window, before attempts wait
 * @param perOrigin different email addresses failing from one address of origin, within the window, before
 *        attempts from it wait (Decision 102(k): addresses, not failures)
 * @param window how long a failure is remembered
 * @param waitTime how long after the latest failure the next attempt may be made, once a limit is met
 */
@ConfigurationProperties("app.auth.sign-in-limit")
public record SignInLimitProperties(int perAddress, int perOrigin, Duration window, Duration waitTime) {
}
