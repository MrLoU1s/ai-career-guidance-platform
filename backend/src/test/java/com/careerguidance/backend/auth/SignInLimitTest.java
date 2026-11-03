package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Decision 100(b)'s limit, on a clock the test moves. */
class SignInLimitTest {

    private static final String ADDRESS = "amara@strathmore.edu";
    private static final String ORIGIN = "198.51.100.7";

    private MutableClock clock;
    private SignInLimit limit;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        limit = new SignInLimit(new SignInLimitProperties(3, 5, Duration.ofMinutes(15), Duration.ofSeconds(60)), clock);
    }

    @Test
    void anAddressWaitsOnceItsFailuresMeetTheLimitAndOnlyForTheShortWait() {
        fail(ADDRESS, ORIGIN, 2);
        assertThat(limit.waitFor(ADDRESS, ORIGIN)).isEmpty();
        fail(ADDRESS, ORIGIN, 1);
        assertThat(limit.waitFor(ADDRESS, ORIGIN)).contains(Duration.ofSeconds(60));

        clock.advance(Duration.ofSeconds(45));
        assertThat(limit.waitFor(ADDRESS, ORIGIN)).contains(Duration.ofSeconds(15));
        clock.advance(Duration.ofSeconds(15));
        assertThat(limit.waitFor(ADDRESS, ORIGIN)).isEmpty();
    }

    @Test
    void anotherOriginTryingTheSameAddressWaitsToo() {
        fail(ADDRESS, ORIGIN, 3);
        assertThat(limit.waitFor(ADDRESS, "203.0.113.9")).isPresent();
        assertThat(limit.waitFor("other@strathmore.edu", "203.0.113.9")).isEmpty();
    }

    @Test
    void anOriginTryingManyAddressesMeetsItsOwnLimit() {
        for (int i = 0; i < 5; i++) {
            limit.recordFailure("student" + i + "@strathmore.edu", ORIGIN);
        }
        assertThat(limit.waitFor("fresh@strathmore.edu", ORIGIN)).isPresent();
        assertThat(limit.waitFor("fresh@strathmore.edu", "203.0.113.9")).isEmpty();
    }

    @Test
    void anOriginCountsDifferentAddressesNotFailures() {
        // a student on a shared campus network mistyping many times is one address, and holds nobody else up
        fail(ADDRESS, ORIGIN, 2);
        fail("second@strathmore.edu", ORIGIN, 2);
        for (int i = 0; i < 3; i++) {
            limit.recordFailure("third@strathmore.edu", ORIGIN);
        }
        assertThat(limit.waitFor("fresh@strathmore.edu", ORIGIN)).isEmpty();
        fail("fourth@strathmore.edu", ORIGIN, 1);
        fail("fifth@strathmore.edu", ORIGIN, 1);
        assertThat(limit.waitFor("fresh@strathmore.edu", ORIGIN)).contains(Duration.ofSeconds(60));
    }

    @Test
    void anAddressThatSignsInLeavesItsOriginsCount() {
        for (int i = 0; i < 4; i++) {
            limit.recordFailure("student" + i + "@strathmore.edu", ORIGIN);
        }
        limit.recordSuccess("student0@strathmore.edu", ORIGIN);
        limit.recordFailure("student4@strathmore.edu", ORIGIN);
        assertThat(limit.waitFor("fresh@strathmore.edu", ORIGIN)).isEmpty();
    }

    @Test
    void anOriginsAddressesOlderThanTheWindowAreForgotten() {
        for (int i = 0; i < 4; i++) {
            limit.recordFailure("student" + i + "@strathmore.edu", ORIGIN);
        }
        clock.advance(Duration.ofMinutes(16));
        limit.recordFailure("student4@strathmore.edu", ORIGIN);
        assertThat(limit.waitFor("fresh@strathmore.edu", ORIGIN)).isEmpty();
    }

    @Test
    void failuresOlderThanTheWindowAreForgotten() {
        fail(ADDRESS, ORIGIN, 2);
        clock.advance(Duration.ofMinutes(16));
        fail(ADDRESS, ORIGIN, 1);
        assertThat(limit.waitFor(ADDRESS, ORIGIN)).isEmpty();
    }

    @Test
    void aSuccessfulSignInClearsItsAddressButNotTheOthersFromItsOrigin() {
        for (int i = 0; i < 5; i++) {
            limit.recordFailure("student" + i + "@strathmore.edu", ORIGIN);
        }
        fail(ADDRESS, ORIGIN, 3);
        limit.recordSuccess(ADDRESS, ORIGIN);
        assertThat(limit.waitFor(ADDRESS, "203.0.113.9")).isEmpty();
        // the five other addresses still hold the origin
        assertThat(limit.waitFor("third@strathmore.edu", ORIGIN)).isPresent();
    }

    @Test
    void theSweepDropsKeysWhoseFailuresHaveExpired() {
        fail(ADDRESS, ORIGIN, 2);
        assertThat(limit.tracked()).isEqualTo(2);
        clock.advance(Duration.ofMinutes(16));
        limit.sweep();
        assertThat(limit.tracked()).isZero();
    }

    @Test
    void theRefusalSaysHowLongToWaitInWholeSeconds() {
        assertThat(new SignInLimitedException(Duration.ofMillis(59_200)).getMessage())
                .isEqualTo("Too many sign-in attempts. Wait 60 seconds and try again.");
        assertThat(new SignInLimitedException(Duration.ofMillis(300)).getWaitSeconds()).isEqualTo(1);
    }

    private void fail(String address, String origin, int times) {
        for (int i = 0; i < times; i++) {
            limit.recordFailure(address, origin);
        }
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
