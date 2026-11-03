package com.careerguidance.backend.auth;

import java.time.Duration;

/**
 * A sign-in refused because too many attempts failed (Decision 100(b)). The same for every address, known or not,
 * and it says how long to wait.
 */
public class SignInLimitedException extends RuntimeException {

    private final long waitSeconds;

    public SignInLimitedException(Duration wait) {
        super(message(Math.max(1, (wait.toMillis() + 999) / 1000)));
        this.waitSeconds = Math.max(1, (wait.toMillis() + 999) / 1000);
    }

    public long getWaitSeconds() {
        return waitSeconds;
    }

    static String message(long seconds) {
        return "Too many sign-in attempts. Wait " + seconds + (seconds == 1 ? " second" : " seconds")
                + " and try again.";
    }
}
