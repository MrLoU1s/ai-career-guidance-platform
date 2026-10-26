package com.careerguidance.backend.assistant;

/**
 * What a turn reports while it runs, for a student who is watching it (item B4, design record 3.7): the step it has
 * reached and the answer as it is written. Nothing here changes what the turn does or stores; a turn nobody is watching
 * uses {@link #NONE}. A listener is called on the thread that runs the turn and must not block it.
 */
public interface TurnListener {

    /**
     * The steps a student is told about. The wire names are the SSE events' values. A guidance turn (Decision 92) reports
     * {@code thinking} while the model decides, then a step for each tool it runs ({@code searching}, {@code searching-web},
     * {@code reading-profile}, {@code reading}), then {@code writing}; the flows that keep their own prompts report the older steps.
     */
    enum Step {
        UNDERSTANDING("understanding"), READING_PROFILE("reading-profile"), SEARCHING("searching"), QUEUED("queued"),
        WRITING("writing"), THINKING("thinking"), SEARCHING_WEB("searching-web"), READING("reading");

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

    /**
     * What has been written so far is not the answer: the model wrote it and then called a tool, so the screen drops it and waits
     * for the next round's text (Decision 92(a)).
     */
    default void reset() {
    }
}
