package com.careerguidance.backend.recommendation;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * FR-04 / UC-04, student only: rank the careers against the caller's own profile. The profile is always the
 * caller's, from the token's subject, so no student can name another's (NFR-05, DR-08). It is a POST because it
 * stores a result, and it takes no body: what is ranked is the stored profile, and nothing a client sends can add
 * a route preference or a score to it. There is no history, save or re-rank endpoint: no requirement covers one
 * (FR-04 Not output).
 */
@RestController
@RequestMapping("/api/recommendations")
@PreAuthorize("hasRole('STUDENT')")
public class RecommendationController {

    private final RecommendationService recommendations;

    public RecommendationController(RecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    /**
     * The careers in rank order, or {@code 409} with a message directing the student to the profile, or {@code 503}
     * with the unavailable message (nothing is stored in either case).
     */
    @PostMapping
    public RecommendationView recommend(@AuthenticationPrincipal Jwt token) {
        return recommendations.recommend(Long.valueOf(token.getSubject()));
    }
}
