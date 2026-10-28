package com.careerguidance.backend.cvcoaching;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * CV coaching's limits (v2 plan 6.11; Decisions 97 and 98). Version 1's limits were set by a model reading seven tokens a second
 * (Decision 58: 1,000 words, three suggestions a panel); these are set by what a student needs (M-32).
 *
 * @param maxBytes the largest file read, a CV or a job description; a larger body is refused before it is read
 * @param maxPages the most pages a PDF may have
 * @param minWords fewer extracted words than this is what a scan's empty text layer looks like
 * @param maxWords the most words a CV may have
 * @param jobMinWords a job description shorter than this holds no requirements worth reading
 * @param jobMaxChars the longest job description kept
 * @param maxRequirements the most requirements read from one job description (C1)
 * @param evidenceLines how many CV lines, nearest in meaning, the model judges each requirement against (C2)
 * @param maxProjects the most gaps given a project (C4); the required ones first
 * @param maxRewrites the most of the student's lines rewritten for the job (C5)
 * @param maxTokens each step's output cap; a reply it cuts off is refused, because cut-off JSON is not a part
 * @param guidanceDocuments the CV-preparation documents "what a strong CV shows" is grounded in (Decision 60, 68(h))
 * @param staleAfter a run still RUNNING this long after it started was interrupted (the backend restarted): it is closed as failed,
 *        and the parts it stored stay shown
 */
@ConfigurationProperties("app.cv-coaching")
public record CoachingProperties(DataSize maxBytes, int maxPages, int minWords, int maxWords, int jobMinWords, int jobMaxChars,
        int maxRequirements, int evidenceLines, int maxProjects, int maxRewrites, int maxTokens, List<String> guidanceDocuments,
        Duration staleAfter) {

    public CoachingProperties {
        if (maxBytes == null || maxBytes.toBytes() < 1 || maxPages < 1 || minWords < 1 || maxWords < minWords || jobMinWords < 1
                || jobMaxChars < 100 || maxRequirements < 1 || evidenceLines < 1 || maxProjects < 1 || maxRewrites < 1
                || maxTokens < 1 || guidanceDocuments == null || guidanceDocuments.isEmpty() || staleAfter == null) {
            throw new IllegalStateException("app.cv-coaching: every limit must be set and positive, and max-words must not be "
                    + "below min-words.");
        }
        guidanceDocuments = List.copyOf(guidanceDocuments);
    }
}
