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

/**
 * FR-06 / UC-06, student only: start a practice interview for a chosen career, list the caller's sessions, and describe one. The
 * answers and the guidance travel through the conversation calls ({@code /api/conversations/{id}/messages}), which already serve
 * a session as they serve a chat. Every session is the caller's own, from the token's subject; another student's is a 404 (NFR-05).
 * There is no call to rename, delete, share or export a session: no requirement covers one.
 */
@RestController
@RequestMapping("/api/interviews")
@PreAuthorize("hasRole('STUDENT')")
public class InterviewController {

    private final InterviewSessions sessions;

    public InterviewController(InterviewSessions sessions) {
        this.sessions = sessions;
    }

    /**
     * @param careerId the career to practise for; missing or blank means no session (FR-06's exception)
     * @param exampleKind where the student's examples will come from: {@code study}, {@code volunteering} or {@code work}; missing or
     *        anything else means no preference (Decision 74)
     */
    public record StartInterview(String careerId, String exampleKind) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InterviewView start(@AuthenticationPrincipal Jwt token, @RequestBody(required = false) StartInterview request) {
        return sessions.start(ownerOf(token), request == null ? null : request.careerId(),
                request == null ? null : request.exampleKind());
    }

    @GetMapping
    public List<InterviewView> list(@AuthenticationPrincipal Jwt token) {
        return sessions.list(ownerOf(token));
    }

    @GetMapping("/{conversationId}")
    public InterviewView get(@AuthenticationPrincipal Jwt token, @PathVariable long conversationId) {
        return sessions.get(ownerOf(token), conversationId);
    }

    private static Long ownerOf(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
