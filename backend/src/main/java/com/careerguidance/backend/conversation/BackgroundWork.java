package com.careerguidance.backend.conversation;

/**
 * Work no student waits for (design record 3.8, as version 2 changes it: plan M-21), today the extracted notes of a finished
 * conversation (item M2). Version 1 ran it only while the local model was idle and cancelled it for any student's request; with the
 * hosted model it is an ordinary job, whose model call takes a place among the platform's calls like any other. Behind an interface
 * so it can move to a shared queue if the backend ever runs as more than one instance (design record 3.6).
 */
public interface BackgroundWork {

    /** One job. */
    @FunctionalInterface
    interface Job {
        void run();
    }

    /**
     * Queues {@code job} under {@code key}; a job already queued under the same key is not queued twice. Nothing happens when
     * background work is switched off.
     */
    void submit(String key, Job job);
}
