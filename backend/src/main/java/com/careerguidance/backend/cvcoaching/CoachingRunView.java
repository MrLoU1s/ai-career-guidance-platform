package com.careerguidance.backend.cvcoaching;

import java.time.Instant;
import java.util.Map;

/**
 * One coaching run as the student sees it (v2 plan 6.11): its status, what it was coached against, and its parts, each with its own
 * status (pending, running, done or failed) so the screen can show progress and every part the moment it is ready. There is no
 * score, percentage, rating, readiness value or verdict anywhere in it (FR-05's non-outputs, kept; Decision 97(5)).
 *
 * @param status RUNNING, DONE or FAILED (interrupted)
 * @param jobTitle the job description's title, when the run used one
 * @param parts analysis, requirements, evidence, projects, rewrites and strongCv, in that order
 */
public record CoachingRunView(long coachingRunId, Instant createdAt, String status, Career career, String jobTitle,
        Map<String, Object> parts) {

    /**
     * What the run was coached against (Decision 149).
     *
     * @param careerId the catalogue career's id; null for a direction
     * @param kind {@code career} or {@code direction}: a direction's data was written by the model, and the screen says so
     * @param target the prefixed id to coach against again ({@code career:C001}, {@code direction:12}); null when a profile was cleared
     */
    public record Career(String careerId, String title, String kind, String target) {
    }

    public record Summary(long coachingRunId, Instant createdAt, String status, Career career, String jobTitle) {
    }
}
