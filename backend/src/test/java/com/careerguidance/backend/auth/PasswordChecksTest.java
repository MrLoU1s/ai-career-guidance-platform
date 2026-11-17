package com.careerguidance.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Decision 153: only so many password checks run at once, a caller waits briefly for a place, and past the wait it is told the
 * service is busy without a check having run. The places are given back, whatever the check does.
 */
class PasswordChecksTest {

    @Test
    void aCheckRunsAndGivesItsPlaceBack() {
        PasswordChecks checks = new PasswordChecks(2, 100);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.matches("secret", "hash")).thenReturn(true);

        assertThat(checks.matches(encoder, "secret", "hash")).isTrue();
        assertThat(checks.available()).isEqualTo(2);
    }

    @Test
    void aPlaceIsGivenBackWhenTheCheckFails() {
        PasswordChecks checks = new PasswordChecks(1, 100);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.matches(anyString(), anyString())).thenThrow(new IllegalStateException("broken hash"));

        assertThatThrownBy(() -> checks.matches(encoder, "x", "y")).isInstanceOf(IllegalStateException.class);
        assertThat(checks.available()).isEqualTo(1);
    }

    @Test
    void whenEveryPlaceStaysTakenTheNextCallerIsToldTheServiceIsBusyAndNoCheckRuns() throws Exception {
        PasswordChecks checks = new PasswordChecks(1, 50);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        PasswordEncoder slow = mock(PasswordEncoder.class);
        when(slow.matches(anyString(), anyString())).thenAnswer(call -> {
            inside.countDown();
            release.await(5, TimeUnit.SECONDS);
            return true;
        });
        PasswordEncoder never = mock(PasswordEncoder.class);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> first = pool.submit(() -> checks.matches(slow, "a", "b"));
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> checks.matches(never, "c", "d"))
                    .isInstanceOf(SignInBusyException.class)
                    .hasMessage(SignInBusyException.MESSAGE);
            org.mockito.Mockito.verifyNoInteractions(never);

            release.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(checks.available()).isEqualTo(1);
        }
        finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void aCallerThatWaitsLongEnoughForAPlaceGetsIt() throws Exception {
        PasswordChecks checks = new PasswordChecks(1, 3000);
        CountDownLatch inside = new CountDownLatch(1);
        PasswordEncoder briefly = mock(PasswordEncoder.class);
        when(briefly.matches(anyString(), anyString())).thenAnswer(call -> {
            inside.countDown();
            Thread.sleep(150);
            return true;
        });
        PasswordEncoder quick = mock(PasswordEncoder.class);
        when(quick.matches(anyString(), anyString())).thenReturn(true);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> first = pool.submit(() -> checks.matches(briefly, "a", "b"));
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

            assertThat(checks.matches(quick, "c", "d")).isTrue();
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        }
        finally {
            pool.shutdownNow();
        }
    }
}
