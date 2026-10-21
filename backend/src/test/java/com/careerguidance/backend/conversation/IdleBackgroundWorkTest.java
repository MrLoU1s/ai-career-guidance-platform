package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * Background work (design record 3.8; Decision 80(f)): it runs only while no student needs the model, and a student's request
 * takes the model back at once: the job's thread is interrupted, the student gets the slot, and the job is tried again later.
 */
class IdleBackgroundWorkTest {

    private final GenerationGuard guard = new GenerationGuard(1, 1);
    private final IdleBackgroundWork work = new IdleBackgroundWork(guard, true, Duration.ofMillis(10));

    @Test
    void aJobWaitsWhileAStudentHasARequestInFlightAndRunsOnceTheyAreDone() throws Exception {
        CountDownLatch studentIn = new CountDownLatch(1);
        CountDownLatch studentDone = new CountDownLatch(1);
        Thread student = Thread.ofVirtual().start(() -> guard.forStudent(7L, () -> {
            studentIn.countDown();
            await(studentDone);
            return null;
        }));
        studentIn.await(5, TimeUnit.SECONDS);
        CountDownLatch ran = new CountDownLatch(1);

        work.submit("summary:1:3", cancelled -> ran.countDown());

        assertThat(ran.await(200, TimeUnit.MILLISECONDS)).as("not while the student's request is in flight").isFalse();
        studentDone.countDown();
        student.join();
        assertThat(ran.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void aStudentsRequestCancelsTheRunningJobTakesTheSlotAndTheJobRunsAgainLater() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        work.submit("summary:1:3", cancelled -> {
            if (attempts.incrementAndGet() == 1) {
                started.countDown();
                try {
                    Thread.sleep(10_000); // a long model call, as far as the guard can tell
                } catch (InterruptedException e) {
                    assertThat(cancelled.getAsBoolean()).isTrue();
                    throw new IllegalStateException("the call was closed");
                }
            }
            finished.countDown();
        });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        long before = System.nanoTime();
        String answered = guard.forStudent(7L, () -> guard.generate(7L, () -> "the student's answer"));

        assertThat(answered).isEqualTo("the student's answer");
        assertThat(Duration.ofNanos(System.nanoTime() - before)).as("the student did not wait for the job")
                .isLessThan(Duration.ofSeconds(5));
        assertThat(finished.await(5, TimeUnit.SECONDS)).as("tried again once the model was idle").isTrue();
        assertThat(attempts).hasValue(2);
    }

    @Test
    void aJobQueuedTwiceUnderOneKeyRunsOnceAndNothingRunsWhenSwitchedOff() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch hold = new CountDownLatch(1);
        CountDownLatch first = new CountDownLatch(1);
        work.submit("block", cancelled -> {
            first.countDown();
            await(hold);
        });
        first.await(5, TimeUnit.SECONDS);
        work.submit("summary:1:3", cancelled -> runs.incrementAndGet());
        work.submit("summary:1:3", cancelled -> runs.incrementAndGet());
        hold.countDown();
        for (int i = 0; i < 500 && work.waiting() > 0; i++) {
            Thread.sleep(10);
        }
        assertThat(runs).hasValue(1);

        IdleBackgroundWork off = new IdleBackgroundWork(guard, false, Duration.ofMillis(10));
        off.submit("summary:2:3", cancelled -> runs.incrementAndGet());
        assertThat(off.waiting()).isZero();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
