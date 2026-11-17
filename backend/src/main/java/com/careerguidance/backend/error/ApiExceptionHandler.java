package com.careerguidance.backend.error;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.careerguidance.backend.account.AdminRefusedException;
import com.careerguidance.backend.account.FieldRejectedException;
import com.careerguidance.backend.account.InvalidLinkException;
import com.careerguidance.backend.assistant.InterestCheckNotWaitingException;
import com.careerguidance.backend.auth.DeletionScheduledException;
import com.careerguidance.backend.auth.InvalidCredentialsException;
import com.careerguidance.backend.auth.SignInLimitedException;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.AnswerFailure;
import com.careerguidance.backend.conversation.AnswerUnavailableException;
import com.careerguidance.backend.conversation.ConversationNotFoundException;
import com.careerguidance.backend.conversation.FeedbackNotAvailableException;
import com.careerguidance.backend.conversation.MoreNotAvailableException;
import com.careerguidance.backend.conversation.RewriteNotAvailableException;
import com.careerguidance.backend.conversation.ServiceBusyException;
import com.careerguidance.backend.conversation.StudentBusyException;
import com.careerguidance.backend.conversation.VersionRefusedException;
import com.careerguidance.backend.cvcoaching.CoachingExceptions;
import com.careerguidance.backend.cvcoaching.CvUnreadableException;
import com.careerguidance.backend.datasets.DatasetImportUnavailableException;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.llm.BudgetReachedException;
import com.careerguidance.backend.llm.ConsentRequiredException;
import com.careerguidance.backend.recommendation.AspirationMissingException;
import com.careerguidance.backend.recommendation.CareerRanking;
import com.careerguidance.backend.recommendation.InterestResultMissingException;
import com.careerguidance.backend.recommendation.CareerNotListedException;
import com.careerguidance.backend.recommendation.MarkRefusedException;
import com.careerguidance.backend.recommendation.ProfileInsufficientException;

/**
 * The one place error responses are shaped. Every error is an RFC 9457 Problem Details body
 * ({@code application/problem+json}), the framework's own format: extending
 * {@link ResponseEntityExceptionHandler} gives every standard Spring MVC exception that shape,
 * and this class adds only what the specification needs on top.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** One invalid field of a request body. */
    public record FieldProblem(String field, String message) {
    }

    /**
     * Bean Validation failures name each field (FR-01, FR-02, FR-11, FR-12 exceptions). The rejected
     * value is never echoed back, because it may be a password.
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldProblem> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
                .toList();
        ProblemDetail body = ex.getBody();
        body.setDetail("One or more fields are invalid.");
        body.setProperty("errors", errors);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    /** FR-01: one message for every sign-in failure. */
    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail handleInvalidCredentials(InvalidCredentialsException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, InvalidCredentialsException.MESSAGE);
    }

    /**
     * FR-14 rules 3 and 4: the right password for an account whose own deletion is waiting, with the date it is due, so the screen can
     * offer to restore it; or the date has passed.
     */
    @ExceptionHandler(DeletionScheduledException.class)
    ProblemDetail handleDeletionScheduled(DeletionScheduledException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setProperty("code", ex.tooLate() ? "deletion-too-late" : "deletion-scheduled");
        problem.setProperty("deletionDueAt", ex.due().toString());
        return problem;
    }

    /** Decision 100(b): too many failed sign-ins; the same for every address, with how long to wait. */
    @ExceptionHandler(SignInLimitedException.class)
    ResponseEntity<ProblemDetail> handleSignInLimited(SignInLimitedException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getWaitSeconds()))
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage()));
    }

    /** Decision 153: sign-up is switched off; one plain answer that says nothing about any address. */
    @ExceptionHandler(com.careerguidance.backend.account.SignUpPausedException.class)
    ResponseEntity<ProblemDetail> handleSignUpPaused(com.careerguidance.backend.account.SignUpPausedException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "300")
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage()));
    }

    /** Decision 153: every place for a password check stayed taken; not a failed sign-in, so nothing is counted. */
    @ExceptionHandler(com.careerguidance.backend.auth.SignInBusyException.class)
    ResponseEntity<ProblemDetail> handleSignInBusy(com.careerguidance.backend.auth.SignInBusyException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage()));
    }

    /** FR-11 / FR-12: one message for every unusable set-password link. */
    /** One answer for every code that does not prove its address (Decision 134; FR-12 rule 5). */
    @ExceptionHandler(com.careerguidance.backend.account.InvalidCodeException.class)
    ProblemDetail handleInvalidCode(com.careerguidance.backend.account.InvalidCodeException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, com.careerguidance.backend.account.InvalidCodeException.MESSAGE);
    }

    @ExceptionHandler(InvalidLinkException.class)
    ProblemDetail handleInvalidLink(InvalidLinkException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, InvalidLinkException.MESSAGE);
    }

    /** A field refused by a service-level rule, in the same shape as Bean Validation's field errors. */
    @ExceptionHandler(FieldRejectedException.class)
    ProblemDetail handleFieldRejected(FieldRejectedException ex) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "One or more fields are invalid.");
        body.setProperty("errors", List.of(new FieldProblem(ex.getField(), ex.getMessage())));
        return body;
    }

    /**
     * FR-09 exceptions: an administrator's request the platform refuses. The administrator is authenticated, so
     * unlike the public endpoints these say why (an address already in use, a non-student id, the daily limit).
     */
    @ExceptionHandler(AdminRefusedException.class)
    ProblemDetail handleAdminRefused(AdminRefusedException ex) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        if (ex.getField() != null) {
            body.setProperty("errors", List.of(new FieldProblem(ex.getField(), ex.getMessage())));
        }
        return body;
    }

    /**
     * NFR-05: a signed-in caller with the wrong role. {@code @PreAuthorize} throws inside Spring MVC, so
     * this advice sees it before the security filter chain would; without this handler the catch-all
     * below would turn a correct refusal into a 500.
     */
    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "You do not have access to this resource.");
    }

    /** Item X2: "Tell me more" after a message it cannot follow; the screen never offers it there, so this is a stale page. */
    /** Decision 83(e): a stronger version was asked for where there is no answer to rewrite; nothing was generated or stored. */
    @ExceptionHandler(RewriteNotAvailableException.class)
    ProblemDetail handleRewriteNotAvailable(RewriteNotAvailableException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, RewriteNotAvailableException.MESSAGE);
    }

    @ExceptionHandler(FeedbackNotAvailableException.class)
    ProblemDetail handleFeedbackNotAvailable(FeedbackNotAvailableException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, FeedbackNotAvailableException.MESSAGE);
    }

    @ExceptionHandler(MoreNotAvailableException.class)
    ProblemDetail handleMoreNotAvailable(MoreNotAvailableException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, MoreNotAvailableException.MESSAGE);
    }

    /**
     * FR-06 exceptions (Decision 99): a practice session the platform refuses before anything is generated or stored (a career that
     * cannot be chosen, a session being prepared, an answer above the maximum length or sent twice, a session that has finished, a
     * session of version 1). It says why.
     */
    @ExceptionHandler(com.careerguidance.backend.interview.InterviewExceptions.Refused.class)
    ProblemDetail handleInterviewRefused(com.careerguidance.backend.interview.InterviewExceptions.Refused ex) {
        return ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
    }

    /** A direction profile not given (Decision 149): its status and the one sentence the picker shows. */
    @ExceptionHandler(com.careerguidance.backend.targets.TargetRefused.class)
    ProblemDetail handleTargetRefused(com.careerguidance.backend.targets.TargetRefused ex) {
        return ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
    }

    /** UC-03: no such conversation for this student; another student's looks exactly the same (NFR-05). */
    /** E3's refusals (sprint-8b-specification.md): each says why, and nothing was generated or stored. */
    @ExceptionHandler(VersionRefusedException.class)
    ProblemDetail handleVersionRefused(VersionRefusedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(ConversationNotFoundException.class)
    ProblemDetail handleConversationNotFound(ConversationNotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Conversation not found.");
    }

    /**
     * NFR-11: one request in flight per student, a chat question or a CV review (Decision 58, R2(d)). One message for
     * both screens, since either can be refused because of the other.
     */
    @ExceptionHandler(StudentBusyException.class)
    ProblemDetail handleStudentBusy(StudentBusyException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, StudentBusyException.MESSAGE);
    }

    /** UC-05's alternate flow: the file cannot be read; the problem is named and nothing was stored (G-b point 6). */
    @ExceptionHandler(CvUnreadableException.class)
    ProblemDetail handleCvUnreadable(CvUnreadableException ex) {
        return ProblemDetail.forStatusAndDetail(ex.reason().status(), ex.reason().message());
    }

    /** A retired or unknown career cannot be coached against; nothing was stored. */
    @ExceptionHandler(CoachingExceptions.CareerNotSelectable.class)
    ProblemDetail handleCareerNotSelectable(CoachingExceptions.CareerNotSelectable ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, CoachingExceptions.CareerNotSelectable.MESSAGE);
    }

    /** No such coaching run or job description for this student; another student's looks exactly the same (NFR-05). */
    @ExceptionHandler(CoachingExceptions.NotFound.class)
    ProblemDetail handleCoachingNotFound(CoachingExceptions.NotFound ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, CoachingExceptions.NotFound.MESSAGE);
    }

    /** No such record entry or CV version for this student; another student's looks exactly the same (FR-13; NFR-05). */
    @ExceptionHandler(com.careerguidance.backend.record.RecordEntries.NotFound.class)
    ProblemDetail handleRecordNotFound(com.careerguidance.backend.record.RecordEntries.NotFound ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, com.careerguidance.backend.record.RecordEntries.NotFound.MESSAGE);
    }

    /** A CV that could not be divided into entries, or a line no usable rewrite came back for; nothing was saved (FR-13). */
    @ExceptionHandler(com.careerguidance.backend.record.CvSplitter.Unusable.class)
    ProblemDetail handleRecordUnusable(com.careerguidance.backend.record.CvSplitter.Unusable ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage());
    }

    /** Coaching needs a career or a job description to coach against. */
    @ExceptionHandler(CoachingExceptions.NoTarget.class)
    ProblemDetail handleNoTarget(CoachingExceptions.NoTarget ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, CoachingExceptions.NoTarget.MESSAGE);
    }

    /** One coaching run at a time for a student. */
    @ExceptionHandler(CoachingExceptions.RunInProgress.class)
    ProblemDetail handleRunInProgress(CoachingExceptions.RunInProgress ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, CoachingExceptions.RunInProgress.MESSAGE);
    }

    /** A job description too short or too long to read; the words say which. */
    @ExceptionHandler(CoachingExceptions.JobDescriptionUnusable.class)
    ProblemDetail handleJobDescriptionUnusable(CoachingExceptions.JobDescriptionUnusable ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage());
    }

    /**
     * The student has not agreed to the current consent statement (v2 plan 6.3). 403 with a stable code the frontend reads to
     * show the statement; nothing was sent to the model.
     */
    @ExceptionHandler(ConsentRequiredException.class)
    ProblemDetail handleConsentRequired(ConsentRequiredException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
        problem.setProperty("code", "CONSENT_REQUIRED");
        return problem;
    }

    /** A daily token budget is used up (v2 plan 6.8): refused before any model call, in plain words, until tomorrow. */
    @ExceptionHandler(BudgetReachedException.class)
    ProblemDetail handleBudgetReached(BudgetReachedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }

    /** NFR-11: the generation queue is full, so the request is refused at once rather than left waiting. */
    @ExceptionHandler(ServiceBusyException.class)
    ProblemDetail handleServiceBusy(ServiceBusyException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, AnswerFailure.BUSY);
    }

    /**
     * FR-03 exceptions: an unavailable model, a timeout, an unloaded knowledge base or a failed sanity check. One
     * retry message; nothing was stored and nothing is retried automatically. Only the cause's type and message are
     * logged, never the student's question.
     */
    @ExceptionHandler({ModelUnavailableException.class, KnowledgeBaseUnavailableException.class,
            AnswerUnavailableException.class})
    ProblemDetail handleAnswerUnavailable(RuntimeException ex) {
        log.warn("No answer produced: {}: {}", ex.getClass().getSimpleName(), ex.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, AnswerFailure.UNAVAILABLE);
    }

    /** UC-07 and UC-08: a second import while one runs is refused at once; nothing was changed (specification Part 2). */
    @ExceptionHandler(CareersImporter.ImportRunningException.class)
    ProblemDetail handleImportRunning(CareersImporter.ImportRunningException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** UC-08: the model server could not embed the passages, so the import could not be prepared; nothing was changed. */
    @ExceptionHandler(DatasetImportUnavailableException.class)
    ProblemDetail handleImportUnavailable(DatasetImportUnavailableException ex) {
        log.warn("Dataset import not prepared: {}", ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, DatasetImportUnavailableException.MESSAGE);
    }

    /** UC-04's alternate flow: a profile without a programme and a skill is directed to the profile (G-f point 3). */
    @ExceptionHandler(ProfileInsufficientException.class)
    ProblemDetail handleProfileInsufficient(ProfileInsufficientException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Decision 73: no saved note about what the student enjoys, so there is no second list; the screen shows nothing for it. */
    @ExceptionHandler(AspirationMissingException.class)
    ProblemDetail handleAspirationMissing(AspirationMissingException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, AspirationMissingException.MESSAGE);
    }

    /** Decision 83(d): the conversation is not waiting for the interest check; the screen goes back to it as it is. */
    @ExceptionHandler(InterestCheckNotWaitingException.class)
    ProblemDetail handleInterestCheckNotWaiting(InterestCheckNotWaitingException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, InterestCheckNotWaitingException.MESSAGE);
    }

    /** Decision 83(b): no interest check result, so there is no list of careers linked to interests; the screen offers the check. */
    @ExceptionHandler(InterestResultMissingException.class)
    ProblemDetail handleInterestResultMissing(InterestResultMissingException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Decision 94 option 6: an explanation was asked for a career that is not active. */
    @ExceptionHandler(CareerNotListedException.class)
    ProblemDetail handleCareerNotListed(CareerNotListedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, CareerNotListedException.MESSAGE);
    }

    /** Decision 94 option 5: a mark on a career was refused (memory off, a career not active, an unknown mark); nothing was stored. */
    @ExceptionHandler(MarkRefusedException.class)
    ProblemDetail handleMarkRefused(MarkRefusedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * FR-04 exceptions: the recommender cannot rank (unreachable, still stale after its one refresh, or an unusable
     * ranking). One message for every cause; nothing was stored, and the TF-IDF baseline is never a fallback (G-a
     * point 4). The cause was logged where it arose, with no profile or ranking in it.
     */
    @ExceptionHandler(CareerRanking.UnavailableNowException.class)
    ProblemDetail handleRecommendationsUnavailable(CareerRanking.UnavailableNowException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Recommendations are temporarily unavailable. Nothing was saved. Please try again in a few minutes.");
    }

    /** Anything unanticipated: a generic 500 that says nothing about the internals. */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, AnswerFailure.UNEXPECTED);
    }
}
