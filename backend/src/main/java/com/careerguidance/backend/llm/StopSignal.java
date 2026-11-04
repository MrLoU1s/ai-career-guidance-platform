package com.careerguidance.backend.llm;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The student's Stop, as the turn that is answering them sees it (E3 plan §6; Decision 100(i)). Stop is a request of its own, because
 * a dropped connection is not a stop (ledger V-31): the conversation service marks the running turn, and the turn and the model client
 * read the mark here, on the thread that runs the turn. The streaming client checks it on every line the provider sends and closes the
 * connection at once, so the tokens stop being written and paid for; the turn checks it between tool rounds.
 */
public final class StopSignal {

    /** Thrown where a stop is noticed, carrying the part of the answer the model had written in the current call. */
    public static final class Stopped extends RuntimeException {

        private final String written;

        public Stopped(String written) {
            super("stopped by the student", null, false, false);
            this.written = written == null ? "" : written;
        }

        public String written() {
            return written;
        }
    }

    private static final ThreadLocal<BooleanSupplier> CURRENT = new ThreadLocal<>();

    private StopSignal() {
    }

    /** Runs {@code work} with {@code stopped} as this thread's stop mark. */
    public static <T> T watching(BooleanSupplier stopped, Supplier<T> work) {
        BooleanSupplier before = CURRENT.get();
        CURRENT.set(stopped);
        try {
            return work.get();
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }

    /** Whether the student has asked the turn on this thread to stop. */
    public static boolean requested() {
        BooleanSupplier stopped = CURRENT.get();
        return stopped != null && stopped.getAsBoolean();
    }

    /** Throws {@link Stopped} with {@code written} when a stop has been asked for. */
    public static void check(CharSequence written) {
        if (requested()) {
            throw new Stopped(written == null ? "" : written.toString());
        }
    }

    /** The {@link Stopped} in {@code failure}'s causes, or null: a client may wrap what the reading code threw. */
    public static Stopped in(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof Stopped stopped) {
                return stopped;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return null;
    }
}
