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
 * The interest check (Decisions 83, 95 and 102), student only. Since Sprint 6C it is the adaptive check ({@link AdaptiveCheck}): the
 * client sends the questions asked so far with the answers, and the server gives the next question or the say-back; on Finish it keeps
 * the lines the student kept and the summary, never an answer. The result is always the caller's own: the student comes from the token's
 * subject, never from the request, so no student can read, replace or delete another's (NFR-05, DR-08). There is no call to read another
 * student's result, to list results, or to export one: no requirement covers one.
 */
@RestController
@RequestMapping("/api/interests")
@PreAuthorize("hasRole('STUDENT')")
public class InterestController {

    /**
     * The caller's interest check result: when it was taken, which check it came from ({@code adaptive}, or {@code mini-ip} for a
     * result saved before Sprint 6C), the kinds of interest it leans towards in words, strongest first, and for a Mini-IP result its six
     * scores out of {@code outOf} (empty for the adaptive check, which keeps no number).
     */
    public record ResultView(Instant takenAt, String check, List<String> leaning, int outOf, List<ScoreView> scores) {
    }

    public record ScoreView(String type, String label, int score) {
    }

    /** A facet the student kept: its words and where it was kept ({@code check} or {@code conversation}). */
    public record FacetView(long id, String content, String source) {
    }

    /** {@code asked}: the questions so far, in order, with the answers; {@code finish}: Finish now was pressed. */
    public record NextRequest(List<AdaptiveCheck.Asked> asked, Boolean finish) {
    }

    /** {@code asked}: every question answered; {@code lines}: the lines the student kept from the say-back. */
    public record SaveRequest(List<AdaptiveCheck.Asked> asked, List<AdaptiveCheck.KeptLine> lines) {
    }

    /** {@code saved} false means the answers gave nothing to keep: nothing was saved and any earlier result is as it was. */
    public record SavedView(boolean saved, ResultView result, List<FacetView> facets) {
    }

    /** Facets kept from a card the assistant offered in a conversation. */
    public record AddFacetsRequest(List<String> facets) {
    }

    private static final int OUT_OF = 20;

    private final AdaptiveCheck check;
    private final InterestChecks checks;
    private final InterestFacets facets;
    private final MemoryStore memory;
    private final FacetLabels labels;
    private final ApplicationEventPublisher events;

    public InterestController(AdaptiveCheck check, InterestChecks checks, InterestFacets facets, MemoryStore memory, FacetLabels labels,
            ApplicationEventPublisher events) {
        this.check = check;
        this.checks = checks;
        this.facets = facets;
        this.memory = memory;
        this.labels = labels;
        this.events = events;
    }

    /** The next question, or the say-back, after the answers so far. */
    @PostMapping("/next")
    public AdaptiveCheck.Step next(@AuthenticationPrincipal Jwt token, @RequestBody NextRequest request) {
        try {
            return check.next(ownerOf(token), request == null ? null : request.asked(), request != null && Boolean.TRUE.equals(request.finish()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** The caller's result, or 204 when they have none. */
    @GetMapping
    public ResponseEntity<ResultView> result(@AuthenticationPrincipal Jwt token) {
        return checks.summary(ownerOf(token)).map(found -> ResponseEntity.ok(view(found)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Keeps the finished check: its summary in place of any earlier result, and the kept lines in place of the lines the student had.
     * Answers that gave nothing to keep save nothing; answers or lines the check could not have given are refused, and nothing changes.
     */
    @PutMapping
    public SavedView save(@AuthenticationPrincipal Jwt token, @RequestBody SaveRequest request) {
        long owner = ownerOf(token);
        try {
            return check.save(owner, request == null ? null : request.asked(), request == null ? null : request.lines())
                    .map(saved -> {
                        labels.soon(owner);
                        // Decision 102(c): the kept lines are in the student's picture at once (a line with its kind) or soon after
                        events.publishEvent(new PictureReader.Changed(owner));
                        return new SavedView(true, view(checks.summary(owner).orElseThrow()), facetsOf(owner));
                    })
                    .orElseGet(() -> new SavedView(false, null, List.of()));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Deletes the caller's result (either check's) and, with it, their facets; 204 whether or not they had one. */
    @DeleteMapping
    @Transactional
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt token) {
        long owner = ownerOf(token);
        facets.deleteAll(owner);
        checks.delete(owner);
        events.publishEvent(new PictureReader.Changed(owner));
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
        long owner = ownerOf(token);
        if (!facets.delete(owner, id)) {
            return ResponseEntity.notFound().build();
        }
        events.publishEvent(new PictureReader.Changed(owner));
        return ResponseEntity.noContent().build();
    }

    private List<FacetView> facetsOf(long owner) {
        return facets.list(owner).stream().map(facet -> new FacetView(facet.id(), facet.content(), facet.source())).toList();
    }

    static ResultView view(InterestChecks.Summary summary) {
        List<String> leaning = summary.leaning().stream().map(InterestType::label).toList();
        if (!summary.miniIp()) {
            return new ResultView(summary.takenAt(), "adaptive", leaning, 0, List.of());
        }
        int[] scores = summary.scores();
        InterestType[] types = InterestType.values();
        List<ScoreView> views = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            views.add(new ScoreView(String.valueOf(types[i].code()), types[i].label(), scores[i]));
        }
        return new ResultView(summary.takenAt(), "mini-ip", leaning, OUT_OF, List.copyOf(views));
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
