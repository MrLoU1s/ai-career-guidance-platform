package com.careerguidance.backend.cvreview;

import java.time.Instant;
import java.util.List;

import com.careerguidance.backend.conversation.MessageView.RetrievedFrom;
import com.careerguidance.backend.cvreview.CvFeedback.SkillEvidence;
import com.careerguidance.backend.cvreview.CvFeedback.Suggestion;

/**
 * One review as the student sees it (specification Part 2, Output): the three fixed panels, Relevance with a career,
 * and the "Retrieved from:" documents (G-e point 8). Never the extracted text, the check counts or the similarities.
 *
 * <p>{@code analysis} is what can be read off the CV's text with no model (Decision 75): what it shows, and the checks that did
 * not pass. It is computed from the stored text whenever a review is opened, so a review made before it existed has it too.
 */
public record CvReviewView(Long cvReviewId, Instant createdAt, Career career, List<Suggestion> content,
        List<Suggestion> structure, List<Suggestion> presentation, List<SkillEvidence> relevance,
        List<RetrievedFrom> retrievedFrom, CvAnalysis.Result analysis) {

    public record Career(String careerId, String title) {
    }

    /** One line of the "Past reviews" list (R7): when, and against which career. */
    public record Summary(Long cvReviewId, Instant createdAt, Career career) {
    }
}
