package com.careerguidance.backend.assistant;

/**
 * The intent found for one message and how it was found.
 *
 * @param intent the intent; {@link Intent#ASK} when nothing was confident
 * @param by {@link Source#RULE} (a keyword rule fired), {@link Source#VOTE} (the nearest centroid was close enough and
 *        clearly nearer than the next) or {@link Source#FALLBACK} (neither, so the default)
 * @param similarity the nearest centroid's cosine similarity; 0 when the vote did not run
 * @param margin how much nearer it was than the runner-up; 0 when the vote did not run
 */
public record Detection(Intent intent, Source by, double similarity, double margin) {

    public enum Source {
        RULE, VOTE, FALLBACK
    }

    static Detection fallback() {
        return new Detection(Intent.ASK, Source.FALLBACK, 0, 0);
    }

    static Detection rule(Intent intent) {
        return new Detection(intent, Source.RULE, 1, 1);
    }
}
