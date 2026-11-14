package com.careerguidance.backend.recommendation;

import java.time.Instant;
import java.util.List;

/**
 * "Careers linked to your interests" as a student is shown it (Decision 83(b), (g)(5); Decision 95(d)): the careers in order,
 * each with its record fields, any route notes and the reason it is listed, the day the interest check was taken, for the subtitle,
 * and whether the order took in what the student kept about the work they enjoy (Decision 95(d)), which adds a clause to the subtitle.
 * There is deliberately no field for a correlation, score, percentage, fit label or rank value, and none for a place under a facet: the list
 * is ordered, and says why, and nothing more (FR-04 Not output, as Decision 81(a) narrowed it). A test asserts this record's exact set
 * of fields.
 */
public record InterestListView(Instant takenAt, boolean orderedByFacets, List<Result> results) {

    /**
     * One career: the same fields as a card of the first list ({@link RecommendationView.Result}), {@code reason}, and {@code field},
     * the identifier of the field the career's KeSCO code places it in (Decision 147), a label and never a score.
     */
    public record Result(int rank, String careerId, String title, String industry, String description,
            List<String> requiredSkills, String entryRoutes, List<String> routeNotes, String reason, String field) {
    }
}
