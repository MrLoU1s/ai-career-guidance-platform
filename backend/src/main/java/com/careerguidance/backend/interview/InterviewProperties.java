package com.careerguidance.backend.interview;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Interview practice's limits (v2 plan 6.11; Decisions 97 and 99). Version 1's were set by a model writing seven tokens a second
 * (five fixed questions, answers of 1,200 characters, a 500-token reply; M-30); these are set by what a practice session needs.
 *
 * @param questions how many questions the blueprint asks for (I2's 5 to 8)
 * @param minQuestions fewer checked questions than this and the blueprint is written again once, then the session fails
 * @param maxQuestions the most questions kept
 * @param maxAnswerChars the longest answer accepted
 * @param maxFollowUps the most follow-ups after one question (I4)
 * @param webSearches the most web searches one session's points may make, for its technical questions (I3)
 * @param passagesPerQuestion the knowledge-base passages nearest each question that its points may cite
 * @param maxTokens the output cap of a preparation step; a reply it cuts off is refused, because cut-off JSON is not a plan
 * @param feedbackMaxTokens the output cap of the feedback on one answer
 * @param guidanceDocuments the interview documents the points are grounded in, beside the career's own profile
 * @param staleAfter a session still PREPARING this long after its last change was interrupted: it is closed as failed
 */
@ConfigurationProperties("app.interview")
public record InterviewProperties(int questions, int minQuestions, int maxQuestions, int maxAnswerChars, int maxFollowUps,
        int webSearches, int passagesPerQuestion, int maxTokens, int feedbackMaxTokens, List<String> guidanceDocuments,
        Duration staleAfter) {

    public InterviewProperties {
        if (minQuestions < 1 || questions < minQuestions || maxQuestions < questions || maxAnswerChars < 100 || maxFollowUps < 0
                || webSearches < 0 || passagesPerQuestion < 1 || maxTokens < 1 || feedbackMaxTokens < 1 || guidanceDocuments == null
                || guidanceDocuments.isEmpty() || staleAfter == null) {
            throw new IllegalStateException("app.interview: every limit must be set, min-questions <= questions <= max-questions, "
                    + "and guidance-documents must name at least one document.");
        }
        guidanceDocuments = List.copyOf(guidanceDocuments);
    }
}
