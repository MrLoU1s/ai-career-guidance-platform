package com.careerguidance.backend.interest;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The interest check (Decision 83; where-to-start plan, Phase 2), student only. The result is always the caller's own: the student
 * comes from the token's subject, never from the request, so no student can read, replace or delete another's (NFR-05, DR-08). A
 * client sends the answers to the 30 activities and the server scores them; only the six sums and the date are kept, never an
 * answer. There is no call to read another student's result, to list results, or to export one: no requirement covers one.
 */
@RestController
@RequestMapping("/api/interests")
@PreAuthorize("hasRole('STUDENT')")
public class InterestController {

    /** The activities as the screen shows them, one at a time: their words and position only, never their type. */
    public record ItemView(int position, String text) {
    }

    public record AnswerView(int score, String label) {
    }

    /** The check: its activities, its five answers, and the attribution its licence requires and the licence's address (shown at the screen's foot). */
    public record CheckView(String instrument, String attribution, String licenceUrl, List<ItemView> items,
            List<AnswerView> answers) {
    }

    public record ScoreView(String type, String label, int score) {
    }

    /** The six scores out of {@code outOf}, in O*NET's order, and when they were taken. */
    public record ResultView(Instant takenAt, int outOf, List<ScoreView> scores) {
    }

    /** {@code answers}: one choice (0 to 4) for each activity, in the order the screen showed them. */
    public record AnswersRequest(List<Integer> answers) {
    }

    /** {@code saved} false means a flat profile: nothing was saved and any earlier result is as it was. */
    public record SavedView(boolean saved, ResultView result) {
    }

    private static final int OUT_OF = InterestItems.PER_TYPE * 4;

    private final InterestItems instrument;
    private final InterestResults results;
    private final String attribution;

    public InterestController(InterestItems instrument, InterestResults results, InterestAttribution attribution) {
        this.instrument = instrument;
        this.results = results;
        this.attribution = attribution.text();
    }

    @GetMapping("/check")
    public CheckView check() {
        return new CheckView(instrument.instrument(), attribution, instrument.licenceUrl(),
                instrument.items().stream().map(item -> new ItemView(item.position(), item.text())).toList(),
                instrument.answers().stream().map(answer -> new AnswerView(answer.score(), answer.label())).toList());
    }

    /** The caller's result, or 204 when they have none. */
    @GetMapping
    public ResponseEntity<ResultView> result(@AuthenticationPrincipal Jwt token) {
        return results.find(ownerOf(token)).map(found -> ResponseEntity.ok(view(found)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Scores the answers and keeps the six sums in place of any earlier result. A flat profile saves nothing (Decision 83(c)); an
     * answer list that is not 30 choices of the five is refused, and nothing changes.
     */
    @PutMapping
    public SavedView save(@AuthenticationPrincipal Jwt token, @RequestBody AnswersRequest request) {
        int[] answers = request == null || request.answers() == null ? null
                : request.answers().stream().mapToInt(answer -> answer == null ? -1 : answer).toArray();
        int[] scores;
        try {
            scores = InterestScoring.score(instrument.items(), answers);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        if (InterestScoring.flat(scores)) {
            return new SavedView(false, null);
        }
        return new SavedView(true, view(results.save(ownerOf(token), scores, instrument.instrument(), instrument.scale())));
    }

    /** Deletes the caller's result; 204 whether or not they had one. */
    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt token) {
        results.delete(ownerOf(token));
        return ResponseEntity.noContent().build();
    }

    static ResultView view(InterestResults.Result result) {
        int[] scores = result.scores();
        InterestType[] types = InterestType.values();
        List<ScoreView> views = new java.util.ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            views.add(new ScoreView(String.valueOf(types[i].code()), types[i].label(), scores[i]));
        }
        return new ResultView(result.takenAt(), OUT_OF, List.copyOf(views));
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
