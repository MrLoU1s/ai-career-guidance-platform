package com.careerguidance.backend.interview;

import java.util.Map;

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
 * FR-06 / UC-06, version 2 (Decision 99), student only: start a practice session, list the caller's sessions and their progress,
 * read one, answer it, and ask for a stronger version of an answer. Every session is the caller's own, from the token's subject;
 * another student's is a 404 (NFR-05). There is no call to rename, delete, share or export a session: no requirement covers one, and
 * FR-10's deletion of the account removes them.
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
     * @param jobDescriptionId one of the student's kept job descriptions, or none (I2)
     * @param exampleKind where the student's examples will come from: {@code study}, {@code volunteering} or {@code work}
     */
    public record StartInterview(String careerId, Long jobDescriptionId, String exampleKind, Boolean includeProjects) {
    }

    /** Starts a session; its blueprint is prepared in the background, so this answers at once (202). */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Long> start(@AuthenticationPrincipal Jwt token, @RequestBody(required = false) StartInterview request) {
        return Map.of("interviewSessionId", sessions.start(ownerOf(token), request == null ? null : request.careerId(),
                request == null ? null : request.jobDescriptionId(), request == null ? null : request.exampleKind(),
                request != null && Boolean.TRUE.equals(request.includeProjects())));
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal Jwt token) {
        return sessions.list(ownerOf(token));
    }

    /** I6: the requirements practised across the student's finished sessions, and those that keep coming back. */
    @GetMapping("/progress")
    public Map<String, Object> progress(@AuthenticationPrincipal Jwt token) {
        return sessions.progress(ownerOf(token));
    }

    /** The session as it now stands; read again by the screen while it is being prepared. */
    @GetMapping("/{sessionId}")
    public Map<String, Object> open(@AuthenticationPrincipal Jwt token, @PathVariable long sessionId) {
        return sessions.open(ownerOf(token), sessionId);
    }

    /**
     * @param seen how many turns the student's screen showed when they sent this
     * @param action {@code answer} (the default), {@code skip}, {@code move-on} (past a follow-up) or {@code end}
     * @param text the answer, for {@code answer}
     */
    public record Move(int seen, String action, String text) {
    }

    @PostMapping("/{sessionId}/turns")
    public Map<String, Object> act(@AuthenticationPrincipal Jwt token, @PathVariable long sessionId, @RequestBody Move move) {
        return sessions.act(ownerOf(token), sessionId, move.seen(), move.action(), move.text());
    }

    /** "Show me a stronger version" of the answer in turn {@code n} (Decision 83(e); M-31). */
    @PostMapping("/{sessionId}/turns/{n}/stronger")
    public Map<String, Object> stronger(@AuthenticationPrincipal Jwt token, @PathVariable long sessionId, @PathVariable int n) {
        return sessions.stronger(ownerOf(token), sessionId, n);
    }

    private static Long ownerOf(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
