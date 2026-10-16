package com.careerguidance.backend.assistant;

/**
 * What a turn reports while it runs, for a student who is watching it (item B4, design record 3.7): the step it has
 * reached and the answer as it is written. Nothing here changes what the turn does or stores; a turn nobody is watching
 * uses {@link #NONE}. A listener is called on the thread that runs the turn and must not block it.
 */
public interface TurnListener {

    /** The steps a student is told about, in the order a turn reaches them. The wire names are the SSE events' values. */
    enum Step {
        UNDERSTANDING("understanding"), READING_PROFILE("reading-profile"), SEARCHING("searching"), QUEUED("queued"),
        WRITING("writing");

        private final String wire;

        Step(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    TurnListener NONE = new TurnListener() {
    };

    default void status(Step step) {
    }

    /** A piece of the answer as the model writes it. The final text may differ (it is checked and trimmed at the end). */
    default void delta(String text) {
    }
}
