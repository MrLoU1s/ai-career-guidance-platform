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
