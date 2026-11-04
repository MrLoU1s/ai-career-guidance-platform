package com.careerguidance.backend.conversation;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careerguidance.backend.assistant.AssistantProperties;
import com.careerguidance.backend.assistant.StarterQuestions;
import com.careerguidance.backend.assistant.TurnListener;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/**
 * FR-03 / UC-03, student only: start a conversation, ask in it, and reopen an earlier one; since Sprint 8B also edit a message,
 * regenerate an answer, switch between versions and stop an answer (E3; Decision 100(i)), and delete or rename a conversation
 * (Decision 112(f)). Every conversation is the caller's own, from the token's subject; another student's conversation, or a message in
 * one, answers 404 (NFR-05).
 */
@RestController
@RequestMapping("/api/conversations")
@PreAuthorize("hasRole('STUDENT')")
public class ConversationController {

    private final ConversationService conversations;
    private final AnswerStreamer streamer;
    private final AssistantProperties assistant;
    private final StarterQuestions starters;

    public ConversationController(ConversationService conversations, AnswerStreamer streamer,
            AssistantProperties assistant, StarterQuestions starters) {
        this.conversations = conversations;
        this.streamer = streamer;
        this.assistant = assistant;
        this.starters = starters;
    }

    /**
     * What an empty conversation offers, all the caller's own: three questions (item P3; the greeting's own first, v2 plan 6.9),
     * "Welcome back" (the model's from their kept items and last conversation, else the fixed one from their latest event; null for
     * none), and the items the memory job suggested that wait for them to keep (Decision 80(d)), for the keep card.
     */
    public record StartersView(List<String> questions, String welcome, List<StarterQuestions.Suggested> pending) {
    }

    @GetMapping("/starters")
    public StartersView starters(@AuthenticationPrincipal Jwt token) {
        long userId = ownerOf(token);
        return new StartersView(starters.forUser(userId), starters.welcome(userId), starters.pending(userId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationView start(@AuthenticationPrincipal Jwt token, @Valid @RequestBody(required = false) StartRequest request) {
        return conversations.start(ownerOf(token), request);
    }

    @GetMapping
    public List<ConversationView> list(@AuthenticationPrincipal Jwt token) {
        return conversations.list(ownerOf(token));
    }

    /**
     * Whether the caller's own question is waiting for the model or being answered (Decision 53, D5). The page polls
     * it only while a question is in flight; the answer itself still arrives as the response to the question.
     */
    @GetMapping("/answer-status")
    public AnswerStatusView answerStatus(@AuthenticationPrincipal Jwt token) {
        return conversations.answerStatus(ownerOf(token));
    }

    @GetMapping("/{conversationId}/messages")
    public List<MessageView> messages(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId) {
        return conversations.messages(ownerOf(token), conversationId);
    }

    /**
     * The answer, or the not-covered reply; 503 with a retry message when no answer can be produced now. A caller that
     * accepts {@code text/event-stream} is streamed the answer as it is written (item B4) and gets the same message in the
     * final {@code done} event; every other caller gets the message as plain JSON, as before. A conversation that is not the
     * caller's is a plain 404 either way, before any stream is opened.
     */
    @PostMapping("/{conversationId}/messages")
    public MessageView ask(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId,
            @Valid @RequestBody AskRequest request, HttpServletRequest http, HttpServletResponse response)
            throws IOException {
        long userId = ownerOf(token);
        if (assistant.streaming().enabled() && wantsStream(http)) {
            conversations.requireOwned(userId, conversationId);
            streamer.stream(response, listener -> conversations.ask(userId, conversationId, request.question(),
                    request.isMore(), request.isRewrite(), request.editOf(), listener));
            return null;
        }
        return conversations.ask(userId, conversationId, request.question(), request.isMore(), request.isRewrite(), request.editOf(),
                TurnListener.NONE);
    }

    /** "Regenerate" (E3 plan §4): the answer's question answered again, streamed like a question; 409 when it cannot be. */
    @PostMapping("/{conversationId}/messages/{messageId}/regenerate")
    public MessageView regenerate(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId, @PathVariable long messageId,
            HttpServletRequest http, HttpServletResponse response) throws IOException {
        long userId = ownerOf(token);
        if (assistant.streaming().enabled() && wantsStream(http)) {
            conversations.requireOwned(userId, conversationId);
            streamer.stream(response, listener -> conversations.regenerate(userId, conversationId, messageId, listener));
            return null;
        }
        return conversations.regenerate(userId, conversationId, messageId, TurnListener.NONE);
    }

    /** @param messageId the version to show */
    public record HeadRequest(@jakarta.validation.constraints.NotNull Long messageId) {
    }

    /** The version arrows (E3 plan §4): shows the branch under the version chosen, as the student left it; returns the path. */
    @PutMapping("/{conversationId}/head")
    public List<MessageView> switchVersion(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId,
            @Valid @RequestBody HeadRequest request) {
        return conversations.switchTo(ownerOf(token), conversationId, request.messageId());
    }

    /** Stop (E3 plan §6): the answer being written in this conversation stops; what it wrote is stored with the question. */
    @PostMapping("/{conversationId}/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stop(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId) {
        conversations.stop(ownerOf(token), conversationId);
    }

    /** Deletes the conversation with everything held for it (Decision 112(f)). */
    @org.springframework.web.bind.annotation.DeleteMapping("/{conversationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId) {
        conversations.delete(ownerOf(token), conversationId);
    }

    /** @param title the student's name for it; blank gives back the title from its first question */
    public record RenameRequest(
            @jakarta.validation.constraints.Size(max = 60, message = "A name can be at most 60 characters.") String title) {
    }

    @PutMapping("/{conversationId}/title")
    public ConversationView rename(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId,
            @Valid @RequestBody RenameRequest request) {
        return conversations.rename(ownerOf(token), conversationId, request.title());
    }

    /** {@code helpful}: true for "Helpful", false for "Not helpful", null to take the vote back. */
    public record FeedbackRequest(Boolean helpful) {
    }

    /** What the answer now carries. */
    public record FeedbackView(Boolean helpful) {
    }

    /**
     * The student's "Helpful / not helpful" on one answer of their own conversation (item X3). Another student's conversation is a
     * plain 404; a message that is not a rateable answer is 409. The vote is stored with the message, and a "not helpful" adds to
     * the aggregate gap log, which holds no user and no text.
     */
    @PutMapping("/{conversationId}/messages/{messageId}/feedback")
    public FeedbackView feedback(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId, @PathVariable long messageId,
            @RequestBody FeedbackRequest body) {
        return new FeedbackView(conversations.rate(ownerOf(token), conversationId, messageId, body == null ? null : body.helpful()));
    }

    /** How the interest check ended: {@code done} (a result is stored) or {@code declined} (the student pressed Not now). */
    public record InterestCheckOutcome(String outcome) {
    }

    /**
     * The student came back to this conversation from the interest check (Decision 83(d)): the exploration goes on with its next
     * message, which is the answer. {@code 409} when the conversation is not waiting for the check; the screen then shows the conversation
     * as it is. Nothing the client sends can name another student's conversation or result.
     */
    @PostMapping("/{conversationId}/interest-check")
    public MessageView afterInterestCheck(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId,
            @RequestBody InterestCheckOutcome body) {
        String outcome = body == null || body.outcome() == null ? "" : body.outcome();
        if (!outcome.equals("done") && !outcome.equals("declined")) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Say whether the interest check was finished or declined.");
        }
        return conversations.afterInterestCheck(ownerOf(token), conversationId, outcome.equals("done"));
    }

    private static boolean wantsStream(HttpServletRequest http) {
        String accept = http.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.toLowerCase(Locale.ROOT).contains(MediaType.TEXT_EVENT_STREAM_VALUE);
    }

    private static Long ownerOf(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
