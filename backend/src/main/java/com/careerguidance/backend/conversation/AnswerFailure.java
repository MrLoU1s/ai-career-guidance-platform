package com.careerguidance.backend.conversation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.careerguidance.backend.assistant.InterviewRefusedException;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.llm.BudgetReachedException;
import com.careerguidance.backend.llm.ConsentRequiredException;

/**
 * Why a question got no answer, in the status and the words the student is shown (NFR-11, FR-03 exceptions). The plain
 * endpoint turns these into an HTTP error through {@code ApiExceptionHandler}; the streamed one, which has already sent
 * its headers by the time a model fails, sends the same status and words in an {@code error} event. One place for the
 * words, so the two cannot drift. Only the cause's type and message are logged, never the student's question.
 */
public record AnswerFailure(int status, String message) {

    public static final String BUSY = "The careers assistant is busy. Please try again in a moment.";
    public static final String UNAVAILABLE = "An answer could not be produced right now. Please try again.";
    public static final String UNEXPECTED = "Something went wrong. Please try again.";

    private static final Logger log = LoggerFactory.getLogger(AnswerFailure.class);

    public static AnswerFailure of(Throwable cause) {
        if (cause instanceof StudentBusyException) {
            return new AnswerFailure(429, StudentBusyException.MESSAGE);
        }
        if (cause instanceof ConsentRequiredException consent) {
            return new AnswerFailure(403, consent.getMessage());
        }
        if (cause instanceof BudgetReachedException budget) {
            return new AnswerFailure(429, budget.getMessage());
        }
        if (cause instanceof ServiceBusyException) {
            return new AnswerFailure(503, BUSY);
        }
        if (cause instanceof ModelUnavailableException || cause instanceof KnowledgeBaseUnavailableException
                || cause instanceof AnswerUnavailableException) {
            log.warn("No answer produced: {}: {}", cause.getClass().getSimpleName(), cause.getMessage());
            return new AnswerFailure(503, UNAVAILABLE);
        }
        if (cause instanceof MoreNotAvailableException) {
            return new AnswerFailure(409, MoreNotAvailableException.MESSAGE);
        }
        if (cause instanceof InterviewRefusedException refused) {
            // FR-06's exceptions say why, in the same words the plain endpoint sends: an answer above the maximum, a session that
            // has finished
            return new AnswerFailure(refused.getStatus().value(), refused.getMessage());
        }
        if (cause instanceof ConversationNotFoundException) {
            return new AnswerFailure(404, "Conversation not found.");
        }
        log.error("Unhandled exception while streaming an answer", cause);
        return new AnswerFailure(500, UNEXPECTED);
    }
}
