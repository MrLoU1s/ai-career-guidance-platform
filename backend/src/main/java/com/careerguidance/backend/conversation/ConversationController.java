package com.careerguidance.backend.conversation;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * FR-03 / UC-03, student only: start a conversation, ask in it, and reopen an earlier one. Every conversation is
 * the caller's own, from the token's subject; another student's conversation answers 404 (NFR-05).
 * There is no rename or delete: no requirement covers either.
 */
@RestController
@RequestMapping("/api/conversations")
@PreAuthorize("hasRole('STUDENT')")
public class ConversationController {

    private final ConversationService conversations;

    public ConversationController(ConversationService conversations) {
        this.conversations = conversations;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationView start(@AuthenticationPrincipal Jwt token) {
        return conversations.start(ownerOf(token));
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

    /** The answer, or the not-covered reply; 503 with a retry message when no answer can be produced now. */
    @PostMapping("/{conversationId}/messages")
    public MessageView ask(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId,
            @Valid @RequestBody AskRequest request) {
        return conversations.ask(ownerOf(token), conversationId, request.question());
    }

    private static Long ownerOf(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
