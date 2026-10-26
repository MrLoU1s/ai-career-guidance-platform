package com.careerguidance.backend.conversation;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Background jobs run one at a time, in the order they came, on a thread of their own (plan M-21): a job never waits for the model
 * to be idle and no student's request cancels it, because the hosted model serves many calls at once. A job that fails is dropped,
 * since it is an improvement and never something a student is waiting for. Only the job's kind is logged, never its content.
 */
public class QueuedBackgroundWork implements BackgroundWork {

    private static final Logger log = LoggerFactory.getLogger(QueuedBackgroundWork.class);

    private final boolean enabled;
    private final Set<String> queued = ConcurrentHashMap.newKeySet();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("background-work").factory());

    public QueuedBackgroundWork(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public void submit(String key, Job job) {
        if (!enabled || !queued.add(key)) {
            return;
        }
        worker.execute(() -> {
            try {
                job.run();
            } catch (RuntimeException e) {
                log.info("Background job {} dropped: {}", kind(key), e.getClass().getSimpleName());
            } finally {
                queued.remove(key);
            }
        });
    }

    /** The part of a key before its first colon (for example {@code extract}): what kind of job, never whose. */
    private static String kind(String key) {
        int colon = key.indexOf(':');
        return colon < 0 ? key : key.substring(0, colon);
    }
}
