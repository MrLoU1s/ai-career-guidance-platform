package com.careerguidance.backend.conversation;

import java.util.function.BooleanSupplier;

/**
 * Work that uses the model only when no student needs it (design record 3.8; Decision 80(f)): the rolling summary (item M1)
 * and extracted notes (item M2). Behind an interface so it can move to a shared queue if the backend ever runs as more than one
 * instance (design record 3.6); today it is one worker thread beside the generation guard.
 */
public interface BackgroundWork {

    /** One job. {@code cancelled} turns true when a student's request has taken the model back; the job must then write nothing. */
    @FunctionalInterface
    interface Job {
        void run(BooleanSupplier cancelled);
    }

    /**
     * Queues {@code job} under {@code key}; a job already queued under the same key is not queued twice. Nothing happens when
     * background work is switched off.
     */
    void submit(String key, Job job);
}
