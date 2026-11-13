package com.careerguidance.backend.picture;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.picture.StudentPicture.Entry;
import com.careerguidance.backend.picture.StudentPicture.Type;

/**
 * "The work I want" on the Profile screen (Decision 102(c), R-3; item 6B.3), student only: the student's own picture, each entry
 * changeable (wanted or avoided, strongly or a little) or removable, and what they bring, removable. The picture is always the
 * caller's: the student comes from the token's subject, never from the request, so no student can read or change another's (NFR-05,
 * DR-08). Nothing is added here: entries come only from what the student saved or kept with a press elsewhere. No score, number or
 * fit label is shown (FR-04's non-outputs).
 */
@RestController
@RequestMapping("/api/picture")
@PreAuthorize("hasRole('STUDENT')")
public class PictureController {

    /** One work entry as the panel shows it: the kind in words, how strongly, where it came from, and the words it came from. */
    public record WorkView(long id, String kind, String label, String strength, String source, String origin, String words) {
    }

    /** One thing the student brings, in a few words, and where it was read from. */
    public record FactView(long id, String content, String source) {
    }

    /** A kind of work the student has no entry for yet: what the sheet that adds one lists (Sprint 8E.3). */
    public record AvailableKind(String kind, String label, String sentence) {
    }

    /**
     * @param reading true while something the student saved or kept is still to be read into the picture
     * @param available the kinds of work the student has no entry for, in the order of the list of kinds
     */
    public record PictureView(List<WorkView> wanted, List<WorkView> avoided, List<FactView> brings, boolean reading,
            List<AvailableKind> available) {
    }

    /** A kind of work to add (an identifier from the list of kinds) and whether it is wanted ({@code for}) or to avoid ({@code against}). */
    public record AddRequest(String kind, String direction) {
    }

    /** A work entry changed: {@code for} or {@code against}, {@code strong} or {@code mild}. */
    public record ChangeRequest(String direction, String strength) {
    }

    private final StudentPicture picture;
    private final ApplicationEventPublisher events;

    public PictureController(StudentPicture picture, ApplicationEventPublisher events) {
        this.picture = picture;
        this.events = events;
    }

    @GetMapping
    public PictureView view(@AuthenticationPrincipal Jwt token) {
        long userId = ownerOf(token);
        StudentPicture.Picture now = picture.current(userId);
        if (!now.unread().isEmpty()) {
            events.publishEvent(new PictureReader.Changed(userId));
        }
        WorkKinds kinds = picture.kinds();
        // Decision 146: the strand entries sit in the same two lists as the kinds, each labelled with its field
        List<Entry> work = new java.util.ArrayList<>(now.work());
        work.addAll(now.strands());
        List<WorkView> wanted = work.stream().filter(e -> e.direction() == Direction.FOR).map(e -> view(e, kinds)).toList();
        List<WorkView> avoided = work.stream().filter(e -> e.direction() == Direction.AGAINST).map(e -> view(e, kinds)).toList();
        List<FactView> brings = now.of(Type.FACT).stream().map(e -> new FactView(e.id(), e.value(), e.source().stored())).toList();
        List<AvailableKind> available = picture.notYetHad(now).stream().map(k -> new AvailableKind(k.id(), k.label(), k.sentence())).toList();
        return new PictureView(wanted, avoided, brings, !now.unread().isEmpty(), available);
    }

    /**
     * The student adds a kind of work from the list (Sprint 8E.3): wanted or to avoid, strongly, as their own entry. The kind must be one
     * the platform lists (nothing is typed); one the student already has, in either direction, is a conflict. Always for the caller.
     */
    @PostMapping
    public ResponseEntity<WorkView> add(@AuthenticationPrincipal Jwt token, @RequestBody AddRequest request) {
        Direction direction = request == null ? null : Direction.of(request.direction());
        if (direction == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say whether you want this work or would rather avoid it.");
        }
        long userId = ownerOf(token);
        long[] created = new long[1];
        switch (picture.add(userId, request.kind(), direction, created)) {
            case UNKNOWN_KIND -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a kind of work from the list.");
            case ALREADY_HAVE -> throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "You already have this kind of work in your lists. Change it there.");
            case ADDED -> {
                WorkKinds kinds = picture.kinds();
                Entry entry = picture.list(userId).stream().filter(e -> e.id() == created[0]).findFirst().orElseThrow();
                return ResponseEntity.status(HttpStatus.CREATED).body(view(entry, kinds));
            }
        }
        throw new IllegalStateException("unreachable");
    }

    /** The student changed a work entry; it becomes theirs. Not found for anything but their own work entry. */
    @PutMapping("/{id}")
    public ResponseEntity<Void> change(@AuthenticationPrincipal Jwt token, @PathVariable long id, @RequestBody ChangeRequest request) {
        Direction direction = request == null ? null : Direction.of(request.direction());
        Strength strength = request == null ? null : Strength.of(request.strength());
        if (direction == null || strength == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say whether you want this work or would rather avoid it, and how strongly.");
        }
        return picture.change(ownerOf(token), id, direction, strength) ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /** The student removed an entry. Not found for anything but their own work entry or fact. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        return picture.remove(ownerOf(token), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    private WorkView view(Entry e, WorkKinds kinds) {
        String label = e.type() == Type.STRAND ? picture.strands().labelWithField(e.kind())
                : kinds.find(e.kind()).map(WorkKinds.Kind::label).orElse(e.kind());
        return new WorkView(e.id(), e.kind(), label, e.strength().stored(), e.source().stored(),
                e.origin() == null ? null : e.origin().stored(), e.words());
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
