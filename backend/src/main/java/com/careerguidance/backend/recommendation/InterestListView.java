package com.careerguidance.backend.recommendation;

import java.time.Instant;
import java.util.List;

/**
 * "Careers linked to your interests" as a student is shown it (Decision 83(b), (g)(5); Decision 89(e)(6), (7)): the careers in order,
 * each with its record fields, any route notes and the reason it is listed, the day the interest check was taken, for the subtitle,
 * and whether at least one task card was answered, which adds "and ordered by the tasks you said you would enjoy" to the subtitle.
 * There is deliberately no field for a correlation, score, percentage, fit label or rank value, and none for a card's answer: the list
 * is ordered, and says why, and nothing more (FR-04 Not output, as Decision 81(a) narrowed it). A test asserts this record's exact set
 * of fields.
 */
public record InterestListView(Instant takenAt, boolean orderedByTasks, List<Result> results) {

    /** One career: the same fields as a card of the first list ({@link RecommendationView.Result}), and {@code reason}. */
    public record Result(int rank, String careerId, String title, String industry, String description,
            List<String> requiredSkills, String entryRoutes, List<String> routeNotes, String reason) {
    }
}
