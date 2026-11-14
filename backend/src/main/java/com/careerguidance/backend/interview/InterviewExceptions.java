package com.careerguidance.backend.interview;

import org.springframework.http.HttpStatus;

/** Interview practice's refusals (FR-06's exceptions, Decision 99), each with its status and the words the student sees. */
public final class InterviewExceptions {

    private InterviewExceptions() {
    }

    /** A refusal the handler maps to its own status and words. */
    public static class Refused extends RuntimeException {

        private final HttpStatus status;

        Refused(HttpStatus status, String message) {
            super(message);
            this.status = status;
        }

        public HttpStatus getStatus() {
            return status;
        }
    }

    /** Another student's session, or one that does not exist: the same 404 (NFR-05). */
    public static class NotFound extends Refused {

        public static final String MESSAGE = "That practice session was not found.";

        public NotFound() {
            super(HttpStatus.NOT_FOUND, MESSAGE);
        }
    }

    /** FR-06: no career, no session; a retired or unknown one cannot be chosen. */
    public static class CareerNotSelectable extends Refused {

        public static final String MESSAGE = "That career cannot be chosen for interview practice. Choose one from the list.";

        public CareerNotSelectable() {
            super(HttpStatus.UNPROCESSABLE_CONTENT, MESSAGE);
        }
    }

    /**
     * A direction whose nearest catalogue careers give it no field the formats catalogue knows (Decision 149): practice cannot choose
     * how to ask, so it says so instead of guessing.
     */
    public static class NoFormats extends Refused {

        public static final String MESSAGE = "This direction is not close enough to any career in our catalogue for us to know how its "
                + "interviews are run. Practise for the catalogue career closest to it instead.";

        public NoFormats() {
            super(HttpStatus.UNPROCESSABLE_CONTENT, MESSAGE);
        }
    }

    /** One session being prepared at a time for a student. */
    public static class Preparing extends Refused {

        public static final String MESSAGE = "Your last practice is still being prepared. Wait for it to be ready, then start another.";

        public Preparing() {
            super(HttpStatus.CONFLICT, MESSAGE);
        }
    }

    /** A session that is being prepared, has finished or could not be prepared takes no answers. */
    public static class NotAnswering extends Refused {

        public static final String MESSAGE = "This practice session is not taking answers.";

        public NotAnswering() {
            super(HttpStatus.CONFLICT, MESSAGE);
        }
    }

    /**
     * The answer was sent for a point the session has passed: the same answer sent twice over a stalling connection, or from a second
     * tab. Nothing is stored; the screen reads the session again.
     */
    public static class MovedOn extends Refused {

        public static final String MESSAGE = "This practice has moved on since your screen last looked. It has been brought up to date.";

        public MovedOn() {
            super(HttpStatus.CONFLICT, MESSAGE);
        }
    }

    /** An empty answer, or one above the longest the session accepts. */
    public static class AnswerUnusable extends Refused {

        public AnswerUnusable(String message) {
            super(HttpStatus.UNPROCESSABLE_CONTENT, message);
        }

        static AnswerUnusable tooLong(int length, int max) {
            return new AnswerUnusable("Please keep your answer to " + String.format("%,d", max) + " characters. It is "
                    + String.format("%,d", length) + " now.");
        }

        static AnswerUnusable empty() {
            return new AnswerUnusable("Write your answer first, or press Skip this question.");
        }
    }

    /** A stronger version is offered once, for an answer of twenty words or more. */
    public static class NoStronger extends Refused {

        public static final String MESSAGE = "A stronger version cannot be written for this answer.";

        public NoStronger() {
            super(HttpStatus.CONFLICT, MESSAGE);
        }
    }

    /** A session of version 1 (a conversation of kind INTERVIEW): it can be read, and no longer answered. */
    public static class Earlier extends Refused {

        public static final String MESSAGE = "This practice session was made by an earlier version of the platform. You can read it, "
                + "and start a new practice from Interview practice.";

        public Earlier() {
            super(HttpStatus.CONFLICT, MESSAGE);
        }
    }
}
