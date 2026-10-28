package com.careerguidance.backend.cvcoaching;

/** CV coaching's refusals, each with the words the student sees (mapped in {@code ApiExceptionHandler}). */
public final class CoachingExceptions {

    private CoachingExceptions() {
    }

    /** Another student's run or job description, or one that does not exist: the same 404 (NFR-05). */
    public static class NotFound extends RuntimeException {

        public static final String MESSAGE = "That coaching or job description was not found.";

        public NotFound() {
            super(MESSAGE);
        }
    }

    /** The chosen career is not an active career. */
    public static class CareerNotSelectable extends RuntimeException {

        public static final String MESSAGE = "That career cannot be chosen. Choose one from the list, or coach against a job "
                + "description.";

        public CareerNotSelectable() {
            super(MESSAGE);
        }
    }

    /** Neither a career nor a job description: there is nothing to coach the CV against. */
    public static class NoTarget extends RuntimeException {

        public static final String MESSAGE = "Choose a career, a job description, or both, to coach your CV against.";

        public NoTarget() {
            super(MESSAGE);
        }
    }

    /** One run at a time for a student: a second while the first is running is refused. */
    public static class RunInProgress extends RuntimeException {

        public static final String MESSAGE = "Your CV is already being coached. Wait for that to finish, then start another.";

        public RunInProgress() {
            super(MESSAGE);
        }
    }

    /** A job description that is too short or too long to read. */
    public static class JobDescriptionUnusable extends RuntimeException {

        public JobDescriptionUnusable(String message) {
            super(message);
        }
    }
}
