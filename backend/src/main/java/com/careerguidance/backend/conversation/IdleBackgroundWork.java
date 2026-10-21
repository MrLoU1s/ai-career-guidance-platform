package com.careerguidance.backend.conversation;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One worker thread that runs queued jobs while the generation guard is idle (design record 3.8; Decision 80(f)). A job runs
 * holding the model's slot; a student's request cancels it at once (the guard interrupts this thread), and a cancelled job goes
 * back to the end of the queue, to be tried at most {@link #MAX_ATTEMPTS} times. A job that fails for any other reason is
 * dropped: it is an improvement, never something a student is waiting for. Only the job's kind is logged, never its content.
 */
public class IdleBackgroundWork implements BackgroundWork {

    private static final Logger log = LoggerFactory.getLogger(IdleBackgroundWork.class);

    static final int MAX_ATTEMPTS = 3;

    private record Pending(String key, Job job, int attempts) {
    }

    private final GenerationGuard guard;
    private final boolean enabled;
    private final Duration pause;
    private final Deque<Pending> queue = new ArrayDeque<>();
    private final Set<String> queued = new HashSet<>();
    private Thread worker;

    /** @param pause how long the worker waits before looking again when the guard is busy or the queue is empty */
    public IdleBackgroundWork(GenerationGuard guard, boolean enabled, Duration pause) {
        this.guard = guard;
        this.enabled = enabled;
        this.pause = pause;
    }

    @Override
    public synchronized void submit(String key, Job job) {
        if (!enabled || !queued.add(key)) {
            return;
        }
        queue.addLast(new Pending(key, job, 0));
        if (worker == null) {
            worker = Thread.ofPlatform().daemon().name("background-work").start(this::work);
        }
        notifyAll();
    }

    /** How many jobs wait; for tests. */
    synchronized int waiting() {
        return queue.size();
    }

    private void work() {
        while (true) {
            Pending next;
            try {
                next = take();
            } catch (InterruptedException e) {
                // only a student's request interrupts this thread, and only while a job runs; carry on waiting
                continue;
            }
            run(next);
        }
    }

    private synchronized Pending take() throws InterruptedException {
        while (queue.isEmpty()) {
            wait();
        }
        return queue.peekFirst();
    }

    private void run(Pending pending) {
        if (!guard.idle()) {
            rest();
            return;
        }
        boolean ran;
        try {
            ran = guard.runInBackground(() -> {
                pending.job().run(guard::backgroundCancelled);
                return Boolean.TRUE;
            }).isPresent();
        } catch (RuntimeException e) {
            if (guard.backgroundCancelled()) {
                retryLater(pending);
            } else {
                log.info("Background job {} dropped: {}", kind(pending.key()), e.getClass().getSimpleName());
                finish(pending);
            }
            return;
        }
        if (!ran) {
            rest();
        } else if (guard.backgroundCancelled()) {
            retryLater(pending);
        } else {
            finish(pending);
        }
    }

    private synchronized void finish(Pending pending) {
        queue.remove(pending);
        queued.remove(pending.key());
    }

    private synchronized void retryLater(Pending pending) {
        queue.remove(pending);
        if (pending.attempts() + 1 >= MAX_ATTEMPTS) {
            queued.remove(pending.key());
            log.info("Background job {} dropped after {} cancelled attempts", kind(pending.key()), MAX_ATTEMPTS);
            return;
        }
        queue.addLast(new Pending(pending.key(), pending.job(), pending.attempts() + 1));
    }

    private void rest() {
        try {
            Thread.sleep(pause);
        } catch (InterruptedException e) {
            // see work()
        }
    }

    /** The part of a key before its first colon (for example {@code summary}): what kind of job, never whose. */
    private static String kind(String key) {
        int colon = key.indexOf(':');
        return colon < 0 ? key : key.substring(0, colon);
    }
}
