package com.careerguidance.backend.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How many password checks may run at once, in {@code app.auth.password-checks} (Decision 153).
 *
 * <p>A bcrypt check costs tens of milliseconds of one processor core, and the server has two. Without a bound, a flood of
 * sign-ins (even with addresses that do not exist, which are checked against a decoy) uses the processor up and slows every
 * other request. With a bound, a real class signing in together queues for a moment and the surplus is told to try again.
 *
 * @param concurrent the most password checks running at the same moment
 * @param maxWait how long a sign-in waits for a free place before it is told the service is busy
 */
@ConfigurationProperties("app.auth.password-checks")
public record PasswordCheckProperties(int concurrent, Duration maxWait) {

    public PasswordCheckProperties {
        concurrent = concurrent <= 0 ? 3 : concurrent;
        maxWait = maxWait == null ? Duration.ofSeconds(2) : maxWait;
    }
}
