package com.careerguidance.backend.datasets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** The start-up import waits for the model server, and only for it. No database or model is involved. */
class StartupImportRetryTest {

    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(StartupImportRetryTest.class);
    private static final Duration WAIT = Duration.ofSeconds(30);

    private final DatasetReport report = mock(DatasetReport.class);
    private final List<Duration> slept = new ArrayList<>();

    @Test
    void anImportRefusedWhileTheModelServerLoadsIsTriedAgainAndThenLoads() {
        AtomicInteger calls = new AtomicInteger();
        DatasetReport got = StartupImportRetry.run(() -> {
            if (calls.incrementAndGet() < 3) {
                throw new DatasetImportUnavailableException(new RuntimeException("connection refused"));
            }
            return report;
        }, 10, WAIT, slept::add, LOG);

        assertThat(got).isSameAs(report);
        assertThat(calls).hasValue(3);
        assertThat(slept).containsExactly(WAIT, WAIT);
    }

    @Test
    void itGivesUpAfterTheRetriesAndSaysSo() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> StartupImportRetry.run(() -> {
            calls.incrementAndGet();
            throw new DatasetImportUnavailableException(new RuntimeException("still down"));
        }, 2, WAIT, slept::add, LOG)).isInstanceOf(DatasetImportUnavailableException.class);

        assertThat(calls).hasValue(3);
        assertThat(slept).hasSize(2);
    }

    @Test
    void anyOtherFailureEndsTheAttemptAtOnce() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> StartupImportRetry.run(() -> {
            calls.incrementAndGet();
            throw new IllegalStateException("a real fault");
        }, 10, WAIT, slept::add, LOG)).isInstanceOf(IllegalStateException.class);

        assertThat(calls).hasValue(1);
        assertThat(slept).isEmpty();
    }
}
