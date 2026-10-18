package com.careerguidance.backend.assistant;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The dashboard's suggestion (item J2), student only and for the caller alone: the student is the token's subject, so no
 * request can ask about another student. The answer is {@code {"step": null}} when there is nothing to suggest.
 */
@RestController
@RequestMapping("/api/assistant")
@PreAuthorize("hasRole('STUDENT')")
public class NextStepController {

    private final NextStepSuggestion suggestion;

    public NextStepController(NextStepSuggestion suggestion) {
        this.suggestion = suggestion;
    }

    public record SuggestionView(NextStep step) {
    }

    @GetMapping("/next-step")
    public SuggestionView nextStep(@AuthenticationPrincipal Jwt token) {
        NextStep step = suggestion.forUser(Long.valueOf(token.getSubject()));
        return new SuggestionView(step);
    }
}
