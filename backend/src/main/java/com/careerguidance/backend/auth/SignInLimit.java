package com.careerguidance.backend.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The limit on failed sign-ins (Decision 100(b); v2 plan §6.16), per address and per address of origin.
 *
 * <p>Each failure is remembered for {@code window}. When an address has {@code perAddress} failures in the window,
 * or {@code perOrigin} <em>different addresses</em> have failed from one origin, the next attempt waits until
 * {@code wait} after the latest failure; an attempt refused for waiting is not checked and not counted, so a guess
 * made during the wait learns nothing. An origin counts addresses, not failures (Decision 102(k)): many students on
 * one campus network share an origin, and one of them mistyping five times is one address, while guessing across
 * accounts is many. A successful sign-in clears its address and takes it out of its origin's count, so students who
 * mistyped and then got in do not add up against their network.
 *
 * <p>Nothing here reveals an account: an unknown address is counted exactly like a known one, and the refusal is
 * the same. The wait is short (a minute to start) so that someone who knows a student's address cannot use it to
 * keep them out for long; the residual case, an attacker who keeps failing on one address from many origins, holds
 * the student to one attempt a minute while it lasts (Decision 101).
 *
 * <p>Held in memory in the one backend instance (Decision 64(e): no Redis), and lost on a restart, which only
 * forgives. The maps are bounded: expired entries are swept every few minutes, and above {@link #MAX_TRACKED} keys a
 * new key is not tracked (the limit fails open rather than using the server's memory up).
 */
@Component
public class SignInLimit {

    private static final Logger log = LoggerFactory.getLogger(SignInLimit.class);

    static final int MAX_TRACKED = 100_000;

    /** The most addresses remembered for one origin: far above any limit, so it only bounds memory. */
    static final int MAX_PER_ORIGIN = 10_000;

    private final SignInLimitProperties properties;
    private final Clock clock;
    private final Map<String, Deque<Instant>> byAddress = new ConcurrentHashMap<>();
    /** Per origin, each address that failed from it and the time of its latest failure there. */
    private final Map<String, Map<String, Instant>> byOrigin = new ConcurrentHashMap<>();

    public SignInLimit(SignInLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** How long this attempt must wait, or empty when it may go ahead. */
    public Optional<Duration> waitFor(String address, String origin) {
        Instant now = clock.instant();
        Instant until = latest(waitUntil(byAddress, address, properties.perAddress(), now), originWaitUntil(origin, now));
        if (until == null || !until.isAfter(now)) {
            return Optional.empty();
        }
        return Optional.of(Duration.between(now, until));
    }

    public void recordFailure(String address, String origin) {
        Instant now = clock.instant();
        record(byAddress, address, now);
        recordOrigin(origin, address, now);
    }

    public void recordSuccess(String address, String origin) {
        if (address == null) {
            return;
        }
        byAddress.remove(address);
        Map<String, Instant> addresses = origin == null ? null : byOrigin.get(origin);
        if (addresses != null) {
            synchronized (addresses) {
                addresses.remove(address);
            }
        }
    }

    /** Drops every key whose latest failure has left the window. */
    @Scheduled(fixedDelayString = "PT5M")
    void sweep() {
        Instant cutoff = clock.instant().minus(properties.window());
        sweep(byAddress, cutoff);
        byOrigin.entrySet().removeIf(entry -> {
            Map<String, Instant> addresses = entry.getValue();
            synchronized (addresses) {
                addresses.values().removeIf(last -> last.isBefore(cutoff));
                return addresses.isEmpty();
            }
        });
    }

    /** Forgets every failure (the tests; a restart does the same). */
    void clear() {
        byAddress.clear();
        byOrigin.clear();
    }

    int tracked() {
        return byAddress.size() + byOrigin.size();
    }

    private Instant waitUntil(Map<String, Deque<Instant>> failures, String key, int limit, Instant now) {
        if (key == null) {
            return null;
        }
        Deque<Instant> times = failures.get(key);
        if (times == null) {
            return null;
        }
        synchronized (times) {
            dropOlderThan(times, now.minus(properties.window()));
            if (times.size() < limit) {
                return null;
            }
            return times.peekLast().plus(properties.waitTime());
        }
    }

    private void record(Map<String, Deque<Instant>> failures, String key, Instant now) {
        if (key == null) {
            return;
        }
        if (!failures.containsKey(key) && failures.size() >= MAX_TRACKED) {
            log.warn("The sign-in limit is tracking {} keys; a new one was not tracked.", MAX_TRACKED);
            return;
        }
        Deque<Instant> times = failures.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (times) {
            dropOlderThan(times, now.minus(properties.window()));
            times.addLast(now);
            // Only as many as the limit are ever needed to decide.
            while (times.size() > properties.perAddress()) {
                times.removeFirst();
            }
        }
    }

    /** When an origin's attempts may go on, or null: the latest failure plus the wait, once enough addresses have failed. */
    private Instant originWaitUntil(String origin, Instant now) {
        Map<String, Instant> addresses = origin == null ? null : byOrigin.get(origin);
        if (addresses == null) {
            return null;
        }
        synchronized (addresses) {
            Instant cutoff = now.minus(properties.window());
            addresses.values().removeIf(last -> last.isBefore(cutoff));
            if (addresses.size() < properties.perOrigin()) {
                return null;
            }
            return addresses.values().stream().max(Instant::compareTo).orElseThrow().plus(properties.waitTime());
        }
    }

    private void recordOrigin(String origin, String address, Instant now) {
        if (origin == null || address == null) {
            return;
        }
        if (!byOrigin.containsKey(origin) && byOrigin.size() >= MAX_TRACKED) {
            log.warn("The sign-in limit is tracking {} origins; a new one was not tracked.", MAX_TRACKED);
            return;
        }
        Map<String, Instant> addresses = byOrigin.computeIfAbsent(origin, ignored -> new HashMap<>());
        synchronized (addresses) {
            if (!addresses.containsKey(address) && addresses.size() >= MAX_PER_ORIGIN) {
                return;
            }
            addresses.put(address, now);
        }
    }

    private static void sweep(Map<String, Deque<Instant>> failures, Instant cutoff) {
        failures.entrySet().removeIf(entry -> {
            Deque<Instant> times = entry.getValue();
            synchronized (times) {
                Instant last = times.peekLast();
                return last == null || last.isBefore(cutoff);
            }
        });
    }

    private static void dropOlderThan(Deque<Instant> times, Instant cutoff) {
        while (!times.isEmpty() && times.peekFirst().isBefore(cutoff)) {
            times.removeFirst();
        }
    }

    private static Instant latest(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.isAfter(b) ? a : b;
    }
}
