package com.careerguidance.backend.conversation;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * NFR-11 (Decision 38): one question in flight per student, a small bounded queue for the model, and a fast,
 * explicit refusal when the queue is full. The model answers one question at a time on this hardware whatever
 * the software does (two at once share the same cores and each takes about twice as long), so the guard adds
 * order and honesty rather than a limit: nobody floods the queue, and nobody waits minutes behind a spinner.
 */
public class GenerationGuard {

    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    private final Semaphore running;
    private final int admissionLimit;
    private final AtomicInteger admitted = new AtomicInteger();

    public GenerationGuard(int maxConcurrent, int queueDepth) {
        this.running = new Semaphore(maxConcurrent, true);
        this.admissionLimit = maxConcurrent + queueDepth;
    }

    /** The whole of one student's question: a second question from the same student while the first runs is refused. */
    public <T> T forStudent(long userId, Supplier<T> work) {
        if (!inFlight.add(userId)) {
            throw new StudentBusyException();
        }
        try {
            return work.get();
        } finally {
            inFlight.remove(userId);
        }
    }

    /**
     * One model call. It runs at once if a slot is free, waits in order if the queue has room, and is refused at once
     * otherwise. Retrieval and the not-covered reply never come through here: they make no model call.
     */
    public <T> T generate(Supplier<T> work) {
        if (admitted.incrementAndGet() > admissionLimit) {
            admitted.decrementAndGet();
            throw new ServiceBusyException();
        }
        try {
            running.acquireUninterruptibly();
            try {
                return work.get();
            } finally {
                running.release();
            }
        } finally {
            admitted.decrementAndGet();
        }
    }
}
