package com.careerguidance.backend.cvreview;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * FR-05's limits and the review's model call (Decision 58, specification R1 and R2).
 *
 * @param maxBytes the largest file read; a larger body is refused before it is read
 * @param maxPages the most pages a PDF may have (a DOCX has no page count without layout, so it is bounded by words)
 * @param minWords fewer extracted words than this is what a scan's empty text layer looks like
 * @param maxWords the most extracted words reviewed, so the prompt and the reply fit the shared window and the limit
 * @param maxSuggestionsPerPanel how many suggestions the schema allows in each of the three fixed panels
 * @param maxTokens the review's output cap; a reply it cuts off fails, because cut-off JSON is not a review
 * @param timeout how long the review's model call may take before it is abandoned (NFR-11's 180 s is for chat answers)
 * @param guidanceDocuments the CV-preparation documents the review is grounded in, named one by one (Decision 60, 68(h)): a
 *        document added to the knowledge base does not lengthen the prompt until it is listed here
 */
@ConfigurationProperties("app.cv-review")
public record CvReviewProperties(DataSize maxBytes, int maxPages, int minWords, int maxWords,
        int maxSuggestionsPerPanel, int maxTokens, Duration timeout, List<String> guidanceDocuments) {

    public CvReviewProperties {
        if (maxBytes == null || maxBytes.toBytes() < 1 || maxPages < 1 || minWords < 1 || maxWords < minWords
                || maxSuggestionsPerPanel < 1 || maxTokens < 1 || timeout == null || guidanceDocuments == null
                || guidanceDocuments.isEmpty()) {
            throw new IllegalStateException("app.cv-review: every limit must be set and positive, and max-words must "
                    + "not be below min-words.");
        }
    }
}
