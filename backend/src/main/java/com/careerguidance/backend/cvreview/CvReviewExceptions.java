package com.careerguidance.backend.cvreview;

/** The CV review's refusals other than an unreadable file (specification Part 2, Exceptions). Nothing is stored. */
public final class CvReviewExceptions {

    private CvReviewExceptions() {
    }

    /** The chosen career is retired or unknown (G-b exceptions: a retired career is not selectable). */
    public static class CareerNotSelectable extends RuntimeException {
        public static final String MESSAGE = "That career can no longer be chosen. Choose another, or review without one.";

        public CareerNotSelectable() {
            super(MESSAGE);
        }
    }

    /** No such review for this student; another student's looks exactly the same (NFR-05; G-h acceptance test 2). */
    public static class NotFound extends RuntimeException {
        public static final String MESSAGE = "CV review not found.";

        public NotFound() {
            super(MESSAGE);
        }
    }

    /**
     * No review could be produced now: the model unavailable, too slow, cut off or off the schema; nothing left after the
     * checks; the knowledge base not loaded; or the student deleted while the review ran (G-b point 6; G-e point 6). One
     * message for every cause. The cause's own message is for the log line and never names the CV's content.
     */
    public static class Unavailable extends RuntimeException {
        public static final String MESSAGE = "A review could not be produced right now. Nothing was saved. Please try again.";

        public Unavailable(String why) {
            super(why);
        }
    }
}
