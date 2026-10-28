package com.careerguidance.backend.recommendation;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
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
    private final CareerExplanations explanations;

    public RecommendationController(RecommendationService recommendations, CareerExplanations explanations) {
        this.recommendations = recommendations;
        this.explanations = explanations;
    }

    /** What a card's mark is set to: {@code interested}, {@code not-for-me}, or null to clear it. */
    public record MarkRequest(String mark) {
    }

    /**
     * Decision 94 option 5: the caller marks one career "Interested" or "Not for me", or clears the mark. The click is the keep: it is
     * a decision item in the caller's own memory, and the next list reads it. {@code 204}, or {@code 409} with the reason (memory
     * off, a career that is not active, an unknown mark). The student is always the token's; no body can name another.
     */
    @PutMapping("/{careerId}/mark")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void mark(@AuthenticationPrincipal Jwt token, @PathVariable String careerId, @RequestBody MarkRequest request) {
        recommendations.mark(Long.valueOf(token.getSubject()), careerId, request == null ? null : request.mark());
    }

    /**
     * Decision 94 option 6: "Why this might suit you" and "What it would take" for one career, written from the caller's own confirmed
     * data, with the skills the data does not show yet and the career's recorded route. No score, percentage or fit label; kept for
     * the data it was written from, so a second tap costs nothing. {@code 404} for a career that is not active, {@code 409} for a
     * profile without a programme or skill, {@code 503} when no usable text could be written.
     */
    @PostMapping("/{careerId}/explanation")
    public CareerExplanations.Explanation explain(@AuthenticationPrincipal Jwt token, @PathVariable String careerId) {
        return explanations.explain(Long.valueOf(token.getSubject()), careerId);
    }

    /**
     * The careers in rank order, or {@code 409} with a message directing the student to the profile, or {@code 503}
     * with the unavailable message (nothing is stored in either case).
     */
    @PostMapping
    public RecommendationView recommend(@AuthenticationPrincipal Jwt token) {
        return recommendations.recommend(Long.valueOf(token.getSubject()));
    }

    /**
     * The careers closest to the note the student saved about what they enjoy (Decision 73), or {@code 409} if they saved none.
     * It takes no body: what is ranked is the stored note. It is the same view as the main list, with no score, and nothing is
     * stored.
     */
    @PostMapping("/aspiration")
    public RecommendationView closeToWhatYouSaid(@AuthenticationPrincipal Jwt token) {
        return recommendations.closeToWhatYouEnjoy(Long.valueOf(token.getSubject()));
    }

    /**
     * "Careers linked to your interests" (Decision 83(b)): the careers whose O*NET occupation has the same shape of interests as the
     * caller's stored interest result, each with the reason it is listed, or {@code 409} if they have not taken the check. It takes no
     * body: what is compared is the caller's own stored result, and nothing a client sends can name another student's. No
     * correlation or score is sent, and nothing is stored.
     */
    @PostMapping("/interests")
    public InterestListView linkedToYourInterests(@AuthenticationPrincipal Jwt token) {
        return recommendations.linkedToYourInterests(Long.valueOf(token.getSubject()));
    }
}
