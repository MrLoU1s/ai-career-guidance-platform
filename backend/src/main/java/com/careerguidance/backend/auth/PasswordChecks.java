package com.careerguidance.backend.auth;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Bounds how many password hashes are computed at the same moment (Decision 153; the flood findings L1 and L2 of the security
 * audit). A caller waits briefly for a place, so a class signing in together is served in turn, and past the wait gets
 * {@link SignInBusyException}, which costs almost nothing, instead of adding to the work the processor is already failing to finish.
 *
 * <p>The place is held only while the hash is computed, never while a database connection is: callers must not be inside a
 * transaction.
 */
@Component
public class PasswordChecks {

    private final Semaphore places;
    private final long waitMillis;

    @Autowired
    public PasswordChecks(PasswordCheckProperties properties) {
        this(properties.concurrent(), properties.maxWait().toMillis());
    }

    PasswordChecks(int concurrent, long waitMillis) {
        this.places = new Semaphore(concurrent, true);
        this.waitMillis = waitMillis;
    }

    /** Whether {@code raw} matches {@code hash}, once a place is free. */
    public boolean matches(PasswordEncoder encoder, String raw, String hash) {
        boolean got;
        try {
            got = places.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new SignInBusyException(retryAfter());
        }
        if (!got) {
            throw new SignInBusyException(retryAfter());
        }
        try {
            return encoder.matches(raw, hash);
        }
        finally {
            places.release();
        }
    }

    /** Places free at this moment; for tests. */
    int available() {
        return places.availablePermits();
    }

    private long retryAfter() {
        return Math.max(2, (waitMillis + 999) / 1000);
    }
}
