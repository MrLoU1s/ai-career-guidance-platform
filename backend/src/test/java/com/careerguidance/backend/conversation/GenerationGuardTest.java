package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** NFR-11's shape (Decision 38): one question per student, a bounded queue, and an immediate refusal when full. */
class GenerationGuardTest {

    private final ExecutorService threads = Executors.newCachedThreadPool();

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    @Test
    void aSecondQuestionFromTheSameStudentIsRefusedWhileTheFirstRuns() throws Exception {
        GenerationGuard guard = new GenerationGuard(1, 2);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<String> first = threads.submit(() -> guard.forStudent(7L, () -> {
            inside.countDown();
            await(release);
            return "first";
        }));
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> guard.forStudent(7L, () -> "second")).isInstanceOf(StudentBusyException.class);
        assertThat(guard.forStudent(8L, () -> "another student")).isEqualTo("another student");

        release.countDown();
        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("first");
        assertThat(guard.forStudent(7L, () -> "after")).isEqualTo("after");
    }

    @Test
    void whenTheRunningSlotAndTheQueueAreFullTheNextIsRefusedAtOnce() throws Exception {
        GenerationGuard guard = new GenerationGuard(1, 2);
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<Future<String>> admitted = new ArrayList<>();
        admitted.add(threads.submit(() -> guard.generate(() -> {
            running.countDown();
            await(release);
            return "running";
        })));
        assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
        admitted.add(threads.submit(() -> guard.generate(() -> "queued 1")));
        admitted.add(threads.submit(() -> guard.generate(() -> "queued 2")));
        waitUntilQueued(guard, 3);

        long started = System.nanoTime();
        assertThatThrownBy(() -> guard.generate(() -> "fourth")).isInstanceOf(ServiceBusyException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).isLessThan(500);

        release.countDown();
        for (Future<String> f : admitted) {
            f.get(5, TimeUnit.SECONDS);
        }
        assertThat(guard.generate(() -> "room again")).isEqualTo("room again");
    }

    @Test
    void aFailedGenerationFreesItsPlace() {
        GenerationGuard guard = new GenerationGuard(1, 0);
        assertThatThrownBy(() -> guard.generate(() -> {
            throw new IllegalStateException("model went away");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(guard.generate(() -> "next")).isEqualTo("next");
        assertThat(guard.forStudent(1L, () -> "student free")).isEqualTo("student free");
    }

    // --- Decision 53, D5: a student's own question is waiting, or being answered, or neither -------------------

    @Test
    void aStudentWhoIsNotAskingIsNone() {
        GenerationGuard guard = new GenerationGuard(1, 1);
        assertThat(guard.stateOf(1L)).isEqualTo(GenerationGuard.AnswerState.NONE);
    }

    @Test
    void aQuestionThatNeverReachesTheModelIsAnsweringAndNeverWaiting() {
        GenerationGuard guard = new GenerationGuard(1, 1);
        guard.forStudent(1L, () -> {
            assertThat(guard.stateOf(1L)).isEqualTo(GenerationGuard.AnswerState.ANSWERING);
            return "not covered: no model call";
        });
        assertThat(guard.stateOf(1L)).isEqualTo(GenerationGuard.AnswerState.NONE);
    }

    @Test
    void theQuestionHoldingTheSlotIsAnsweringTheOneBehindItIsWaitingAndEachSeesOnlyItsOwn() throws Exception {
        GenerationGuard guard = new GenerationGuard(1, 1);
        CountDownLatch firstHasSlot = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondHasSlot = new CountDownLatch(1);
        CountDownLatch releaseSecond = new CountDownLatch(1);

        Future<String> first = threads.submit(() -> guard.forStudent(1L, () -> guard.generate(1L, () -> {
            firstHasSlot.countDown();
            await(releaseFirst);
            return "first";
        })));
        assertThat(firstHasSlot.await(5, TimeUnit.SECONDS)).isTrue();
        Future<String> second = threads.submit(() -> guard.forStudent(2L, () -> guard.generate(2L, () -> {
            secondHasSlot.countDown();
            await(releaseSecond);
            return "second";
        })));
        waitForState(guard, 2L, GenerationGuard.AnswerState.WAITING);

        assertThat(guard.stateOf(1L)).isEqualTo(GenerationGuard.AnswerState.ANSWERING);
        assertThat(guard.stateOf(2L)).isEqualTo(GenerationGuard.AnswerState.WAITING);
        assertThat(guard.stateOf(3L)).as("a student with nothing in flight").isEqualTo(GenerationGuard.AnswerState.NONE);

        releaseFirst.countDown();
        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("first");
        assertThat(secondHasSlot.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(guard.stateOf(2L)).as("once it has the slot").isEqualTo(GenerationGuard.AnswerState.ANSWERING);
        assertThat(guard.stateOf(1L)).isEqualTo(GenerationGuard.AnswerState.NONE);

        releaseSecond.countDown();
        assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("second");
        assertThat(guard.stateOf(2L)).isEqualTo(GenerationGuard.AnswerState.NONE);
    }

    @Test
    void aRefusedQuestionLeavesNoWaitingMarkBehind() throws Exception {
        GenerationGuard guard = new GenerationGuard(1, 0);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<String> first = threads.submit(() -> guard.forStudent(1L, () -> guard.generate(1L, () -> {
            holding.countDown();
            await(release);
            return "first";
        })));
        assertThat(holding.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> guard.forStudent(2L, () -> guard.generate(2L, () -> "refused")))
                .isInstanceOf(ServiceBusyException.class);
        assertThat(guard.stateOf(2L)).isEqualTo(GenerationGuard.AnswerState.NONE);

        release.countDown();
        first.get(5, TimeUnit.SECONDS);
    }

    private static void waitForState(GenerationGuard guard, long userId, GenerationGuard.AnswerState expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (guard.stateOf(userId) != expected && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(guard.stateOf(userId)).isEqualTo(expected);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The two queued tasks have been admitted when the admission count reaches three; poll briefly for it. */
    private static void waitUntilQueued(GenerationGuard guard, int expected) throws Exception {
        java.lang.reflect.Field field = GenerationGuard.class.getDeclaredField("admitted");
        field.setAccessible(true);
        java.util.concurrent.atomic.AtomicInteger admitted = (java.util.concurrent.atomic.AtomicInteger) field.get(guard);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (admitted.get() < expected && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(admitted.get()).isEqualTo(expected);
    }
}
