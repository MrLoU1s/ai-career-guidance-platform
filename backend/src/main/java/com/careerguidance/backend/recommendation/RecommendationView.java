package com.careerguidance.backend.recommendation;

import java.util.List;

/**
 * What a student is shown (FR-04 output; Figure 4.12): the careers in rank order, each with its record fields and any
 * route notes. There is deliberately no field for a similarity, score, percentage, label, explanation, version or
 * count of anything: the scores are stored for evaluation and omitted from every response (FR-04 Not output;
 * G-a acceptance test 3). A test asserts this record's exact set of fields.
 */
public record RecommendationView(List<Result> results) {

    /**
     * One career, as the card shows it. {@code requiredSkills} is the dataset's list, split on its own separator;
     * {@code entryRoutes} is the recorded text exactly as it is (it is prose, and splitting it would rewrite a
     * sourced field); {@code routeNotes} is always present and empty when there are none.
     */
    public record Result(int rank, String careerId, String title, String industry, String description,
            List<String> requiredSkills, String entryRoutes, List<String> routeNotes) {
    }
}
