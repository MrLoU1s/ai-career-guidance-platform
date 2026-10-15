package com.careerguidance.backend.cvreview;

import java.util.List;

/**
 * The shapes of a review (G-b point 4; specification Part 2, Output). Stored as {@code cv_reviews.structured_feedback}
 * and returned to the student without {@link Checks}.
 */
public final class CvFeedback {

    private CvFeedback() {
    }

    /** One suggestion of a fixed panel: the CV section, the student's own line (or empty), and what to change. */
    public record Suggestion(String section, String quote, String change) {
    }

    /** One required skill of the chosen career: whether a line of the CV shows it in use, and that line. */
    public record SkillEvidence(String skill, boolean shown, String quote) {
    }

    /**
     * What the checks did (specification Part 4), stored for Stage 4's proportion of quoted lines that verify and never
     * shown to the student.
     *
     * @param produced suggestions the model wrote
     * @param kept suggestions that passed every check
     * @param quotesNotFound suggestions dropped because their quote is not in the extracted text
     * @param rewritesDropped suggestions dropped because their change carries a quoted rewrite
     * @param wordingDropped suggestions dropped for a score, rating or hiring-chance phrase
     * @param skillsDowngraded skills the model marked shown that are reported as not clearly shown
     * @param labelsDropped suggestions dropped because their section is not a short label (Decision 59); counted among
     *        the suggestions that passed every other check. Boxed, because Jackson 3 refuses to read a missing field
     *        into an {@code int}, and a review stored before this field existed has none: it reads as 0
     */
    public record Checks(int produced, int kept, int quotesNotFound, int rewritesDropped, int wordingDropped,
            int skillsDowngraded, Integer labelsDropped) {

        public Checks {
            labelsDropped = labelsDropped == null ? 0 : labelsDropped;
        }
    }

    /** The stored review: the three fixed panels, Relevance with a career (null without), and the check counts. */
    public record Stored(List<Suggestion> content, List<Suggestion> structure, List<Suggestion> presentation,
            List<SkillEvidence> relevance, Checks checks) {
    }

    /** The career a review was asked against, from {@code career_records}. */
    public record TargetCareer(String careerId, String title, List<String> requiredSkills) {
    }
}
