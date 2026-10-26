package com.careerguidance.backend.conversation;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * NFR-11 (Decision 38, as Decision 90 reshapes it): one request in flight per student, a bounded number of model calls in
 * progress across the platform, a bounded queue behind them, and a fast, explicit refusal when the queue is full. With the
 * hosted model the hardware no longer decides how many calls can run at once, so the two numbers are settings the platform
 * chooses for its own protection and the provider's rate limits (16 and 32 to start): the guard keeps nobody from flooding the
 * queue, and nobody waits minutes behind a spinner.
 *
 * <p>It also answers the one question the student's page may ask while waiting (Decision 53, D5): is my own question
 * waiting for a place, or being answered? {@link #stateOf} describes only the asking student.
 *
 * <p>Background work (design record 3.8; Decision 80(f)) borrows a place only when no student has anything in flight or queued,
 * and gives it back the moment a student's request arrives: the background thread is interrupted, which closes its call, and
 * the student then takes the place. Sprint 2 removes this borrowing (v2 plan M-21): background jobs become ordinary jobs.
 */
public class GenerationGuard {

    /** A student's own question, as far as the platform can say: not running, queued for the model, or in progress. */
    public enum AnswerState {
        NONE, WAITING, ANSWERING
    }

    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    private final Set<Long> waiting = ConcurrentHashMap.newKeySet();
    private final Semaphore running;
    private final int admissionLimit;
    private final AtomicInteger admitted = new AtomicInteger();
    private volatile Thread background;
    private volatile boolean backgroundCancelled;

    public GenerationGuard(int maxConcurrent, int queueDepth) {
        this.running = new Semaphore(maxConcurrent, true);
        this.admissionLimit = maxConcurrent + queueDepth;
    }

    /** The whole of one student's question: a second question from the same student while the first runs is refused. */
    public <T> T forStudent(long userId, Supplier<T> work) {
        if (!inFlight.add(userId)) {
            throw new StudentBusyException();
        }
        cancelBackground();
        try {
            return work.get();
        } finally {
            inFlight.remove(userId);
        }
    }

    /**
     * Where this student's question stands. {@code WAITING} means it has been admitted and is queued for the model's
     * slot; {@code ANSWERING} that it is in progress and not queued (retrieval or generation); {@code NONE} that the
     * student has nothing in flight. A question the knowledge base does not cover never reaches the queue, so it is
     * never {@code WAITING}.
     */
    public AnswerState stateOf(long userId) {
        if (!inFlight.contains(userId)) {
            return AnswerState.NONE;
        }
        return waiting.contains(userId) ? AnswerState.WAITING : AnswerState.ANSWERING;
    }

    /**
     * One model call. It runs at once if a slot is free, waits in order if the queue has room, and is refused at once
     * otherwise. Retrieval and the not-covered reply never come through here: they make no model call.
     */
    public <T> T generate(Supplier<T> work) {
        return generate(null, work);
    }

    /** As {@link #generate(Supplier)}, recording that this student's question is queued while it waits for a slot. */
    public <T> T generate(Long userId, Supplier<T> work) {
        return generate(userId, () -> {
        }, work);
    }

    /** As above, and {@code onQueued} runs once if the question must wait for a slot (item B4's "queued" step). */
    public <T> T generate(Long userId, Runnable onQueued, Supplier<T> work) {
        if (admitted.incrementAndGet() > admissionLimit) {
            admitted.decrementAndGet();
            throw new ServiceBusyException();
        }
        // counted first, then cancelled: background work that checks idle() after this point sees the call and stands down
        cancelBackground();
        try {
            acquireSlot(userId, onQueued);
            try {
                return work.get();
            } finally {
                running.release();
            }
        } finally {
            admitted.decrementAndGet();
        }
    }

    /** A free slot is taken without ever showing as queued; only a question that must wait is marked WAITING. */
    private void acquireSlot(Long userId, Runnable onQueued) {
        try {
            // The timed form honours the semaphore's fairness, so an earlier waiter is never overtaken.
            if (running.tryAcquire(0, TimeUnit.SECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (userId != null) {
            waiting.add(userId);
        }
        onQueued.run();
        try {
            running.acquireUninterruptibly();
        } finally {
            if (userId != null) {
                waiting.remove(userId);
            }
        }
    }

    /** True when no student has a request in flight and no model call is admitted or queued. */
    public boolean idle() {
        return inFlight.isEmpty() && admitted.get() == 0;
    }

    /**
     * Runs {@code work} on the calling thread holding the model's slot, but only if nobody needs it: empty, with nothing run,
     * when a student has anything in flight or the slot is taken. While it runs, any student request interrupts this thread
     * (see {@link #backgroundCancelled}); the work should give up and let the exception pass. One background job at a time.
     */
    public synchronized <T> Optional<T> runInBackground(Supplier<T> work) {
        if (!idle() || !running.tryAcquire()) {
            return Optional.empty();
        }
        backgroundCancelled = false;
        background = Thread.currentThread();
        try {
            // a student may have arrived between the check and taking the slot; they would have found no thread to interrupt
            if (!idle()) {
                return Optional.empty();
            }
            return Optional.ofNullable(work.get());
        } finally {
            background = null;
            running.release();
            Thread.interrupted(); // a late interrupt must not leak into the worker's next wait
        }
    }

    /** True once a student's request has cancelled the background work now running (or that last ran). */
    public boolean backgroundCancelled() {
        return backgroundCancelled;
    }

    private void cancelBackground() {
        Thread worker = background;
        if (worker != null) {
            backgroundCancelled = true;
            worker.interrupt();
        }
    }
}
