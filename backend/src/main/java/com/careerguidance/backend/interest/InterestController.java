package com.careerguidance.backend.interest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.picture.PictureReader;

/**
 * The interest check (Decisions 83, 89 and 95), student only. The result is always the caller's own: the student comes from the token's
 * subject, never from the request, so no student can read, replace or delete another's (NFR-05, DR-08). A client sends the answers to
 * the 30 activities and the facets the student kept from the say-back, and the server scores the first; only the six sums, the kept
 * facets and the date are kept, never an answer to an activity or to an adaptive question (the pilot row, when the setting is on and
 * the student ticked its box, holds the 30 answers and no user). There is no call to read another student's result, to list results,
 * or to export one: no requirement covers one.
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

    /**
     * The check: its activities, its five answers, and the attribution its licence requires and the licence's address (shown at the
     * screen's foot). {@code pilotEnabled} is the server's setting: the box at the end of the check is shown only while it is on.
     * {@code maxQuestions} is the most adaptive questions the second part asks.
     */
    public record CheckView(String instrument, String attribution, String licenceUrl, boolean pilotEnabled, int maxQuestions,
            List<ItemView> items, List<AnswerView> answers) {
    }

    public record ScoreView(String type, String label, int score) {
    }

    /** A facet the student kept: its words and where it was kept ({@code check} or {@code conversation}). */
    public record FacetView(long id, String content, String source) {
    }

    /** The six scores out of {@code outOf}, in O*NET's order, and when they were taken. */
    public record ResultView(Instant takenAt, int outOf, List<ScoreView> scores) {
    }

    /**
     * A facet kept from the say-back: the words, whether the student changed the model's words first, and the direction ({@code for}
     * or {@code against}) and strength ({@code strong} or {@code mild}) the model wrote with it (Decision 102(a)); a label that is
     * missing or not one of those values leaves the facet for the labelling job.
     */
    public record FacetRequest(String text, Boolean edited, String direction, String strength) {

        public FacetRequest(String text, Boolean edited) {
            this(text, edited, null, null);
        }
    }

    /**
     * {@code answers}: one choice (0 to 4) for each activity, in the order the screen showed them. {@code facets}: what the student
     * kept from the say-back, or absent when the check ended without one. {@code pilot} is the box at the end of the check; it is read
     * only while the server's setting is on.
     */
    public record SaveRequest(List<Integer> answers, List<FacetRequest> facets, Boolean pilot) {
    }

    /** {@code saved} false means a flat profile: nothing was saved and any earlier result is as it was. */
    public record SavedView(boolean saved, ResultView result, List<FacetView> facets) {
    }

    /** Facets kept from a card the assistant offered in a conversation. */
    public record AddFacetsRequest(List<String> facets) {
    }

    private static final int OUT_OF = InterestItems.PER_TYPE * 4;

    private final InterestItems instrument;
    private final InterestResults results;
    private final InterestFacets facets;
    private final InterestCheckService check;
    private final InterestPilot pilot;
    private final MemoryStore memory;
    private final InterestProperties properties;
    private final FacetLabels labels;
    private final ApplicationEventPublisher events;
    private final String attribution;

    public InterestController(InterestItems instrument, InterestResults results, InterestAttribution attribution,
            InterestFacets facets, InterestCheckService check, InterestPilot pilot, MemoryStore memory, InterestProperties properties,
            FacetLabels labels, ApplicationEventPublisher events) {
        this.instrument = instrument;
        this.results = results;
        this.facets = facets;
        this.check = check;
        this.pilot = pilot;
        this.memory = memory;
        this.properties = properties;
        this.labels = labels;
        this.events = events;
        this.attribution = attribution.text();
    }

    @GetMapping("/check")
    public CheckView check() {
        return new CheckView(instrument.instrument(), attribution, instrument.licenceUrl(), pilot.enabled(),
                properties.questions().maxQuestions(),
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
     * Scores the answers and keeps the six sums and the kept facets in place of any earlier result. A flat profile saves nothing
     * (Decision 83(c)); an answer list that is not 30 choices of the five, an empty or overlong facet and more facets than a say-back
     * offers are refused, and nothing changes.
     */
    @PutMapping
    public SavedView save(@AuthenticationPrincipal Jwt token, @RequestBody SaveRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer every one of the " + instrument.items().size() + " activities.");
        }
        List<InterestCheckService.KeptFacet> kept = request.facets() == null ? null
                : request.facets().stream().map(facet -> facet == null ? null
                        : new InterestCheckService.KeptFacet(facet.text(), Boolean.TRUE.equals(facet.edited()),
                                InterestFacets.Label.of(facet.direction(), facet.strength()))).toList();
        long owner = ownerOf(token);
        try {
            return check.save(owner, new InterestCheckService.Submission(request.answers(), kept, Boolean.TRUE.equals(request.pilot())))
                    .map(saved -> {
                        labels.soon(owner);
                        // Decision 102(c): the kept lines are read into the student's picture soon after
                        events.publishEvent(new PictureReader.Changed(owner));
                        return new SavedView(true, view(saved.result()), facetsOf(owner));
                    })
                    .orElseGet(() -> new SavedView(false, null, List.of()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Deletes the caller's result and, with it, their facets; 204 whether or not they had one. */
    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt token) {
        check.delete(ownerOf(token));
        return ResponseEntity.noContent().build();
    }

    /** The caller's facets, in the order they were kept. */
    @GetMapping("/facets")
    public List<FacetView> facets(@AuthenticationPrincipal Jwt token) {
        return facetsOf(ownerOf(token));
    }

    /**
     * Keeps facets from a card the assistant offered in a guided exploration (Decision 95(f)): the student's press is the keep. Added
     * after those the student has, at most {@link InterestFacets#MAX} in all; a copy goes to memory when memory is on.
     */
    @PostMapping("/facets")
    @Transactional
    public List<FacetView> addFacets(@AuthenticationPrincipal Jwt token, @RequestBody AddFacetsRequest request) {
        long owner = ownerOf(token);
        List<String> sent = request == null || request.facets() == null ? List.of() : request.facets();
        if (sent.isEmpty() || sent.size() > InterestFacets.MAX
                || sent.stream().anyMatch(text -> text == null || text.isBlank() || text.strip().length() > InterestFacets.MAX_CONTENT)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each thing you keep needs a few words, and at most "
                    + InterestFacets.MAX_CONTENT + " characters.");
        }
        List<String> added = facets.add(owner, sent);
        memory.keepInterests(owner, added.stream().map(text -> new MemoryStore.KeptInterest(text, false)).toList(),
                MemoryStore.INTEREST_FACET, false);
        labels.soon(owner);
        events.publishEvent(new PictureReader.Changed(owner));
        return facetsOf(owner);
    }

    /** Deletes one of the caller's facets; 404 if it is not theirs. Its copy in memory is the memory panel's to delete. */
    @DeleteMapping("/facets/{id}")
    public ResponseEntity<Void> deleteFacet(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        return facets.delete(ownerOf(token), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    private List<FacetView> facetsOf(long owner) {
        return facets.list(owner).stream().map(facet -> new FacetView(facet.id(), facet.content(), facet.source())).toList();
    }

    static ResultView view(InterestResults.Result result) {
        int[] scores = result.scores();
        InterestType[] types = InterestType.values();
        List<ScoreView> views = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            views.add(new ScoreView(String.valueOf(types[i].code()), types[i].label(), scores[i]));
        }
        return new ResultView(result.takenAt(), OUT_OF, List.copyOf(views));
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
