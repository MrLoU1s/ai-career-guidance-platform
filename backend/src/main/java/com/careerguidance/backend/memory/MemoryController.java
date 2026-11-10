package com.careerguidance.backend.memory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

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

import com.careerguidance.backend.assistant.AssistantProperties;
import com.careerguidance.backend.picture.PictureReader;
import com.careerguidance.backend.picture.StudentPicture;

/**
 * The "What I remember about you" panel (v2 plan 6.9; Decision 93), student only. The items are always the caller's own: the
 * student comes from the token's subject, never from the request, so no student can name another's item (NFR-05, DR-08). The
 * panel lists the items by kind, edits one, deletes one, deletes them all, keeps a pending suggestion, and switches memory off,
 * which deletes them. An item in the student's own words is added only by their press of Remember under the chat's offer.
 */
@RestController
@RequestMapping("/api/memory")
@PreAuthorize("hasRole('STUDENT')")
public class MemoryController {

    /**
     * One item as the panel shows it. {@code pending} marks a suggestion the student has not kept (Decision 80(d)); for a pending
     * update or retirement, {@code replacing} is the text of the student's own kept item it would change.
     */
    public record NoteView(long id, String kind, String content, String source, String status, boolean pending,
            String proposal, String replacing, Instant updatedAt) {

        static NoteView of(Memory item, Map<Long, Memory> byId) {
            Memory target = item.replaces() == null ? null : byId.get(item.replaces());
            return new NoteView(item.id(), item.kind().name(), item.content(), item.source().name(), item.status().name(),
                    item.pending(), item.proposal() == null ? null : item.proposal().name(),
                    target == null ? null : target.content(), item.updatedAt());
        }
    }

    /**
     * @param available false when the server runs with memory off, so the panel says so instead of offering a switch
     * @param enabled the student's own switch
     */
    public record MemoryView(boolean available, boolean enabled, List<NoteView> notes) {
    }

    /**
     * @param kind one of {@link Memory.Kind}'s names; a note when absent
     * @param rulesOut for a decision, the careers its keep card said it rules out (Decision 102(c), N-3), by identifier; may be absent
     * @param rulesIn for a decision, the careers its keep card said it settles on; may be absent
     */
    public record RememberRequest(String content, String kind, List<String> rulesOut, List<String> rulesIn) {

        public RememberRequest(String content, String kind) {
            this(content, kind, null, null);
        }
    }

    public record EditRequest(String content) {
    }

    public record SwitchRequest(Boolean enabled) {
    }

    private final MemoryStore memory;
    private final boolean available;
    private final StudentPicture picture;
    private final ApplicationEventPublisher events;

    public MemoryController(MemoryStore memory, AssistantProperties settings, StudentPicture picture, ApplicationEventPublisher events) {
        this.memory = memory;
        this.available = settings.memory().enabled();
        this.picture = picture;
        this.events = events;
    }

    @GetMapping
    public MemoryView view(@AuthenticationPrincipal Jwt token) {
        long userId = ownerOf(token);
        List<Memory> items = memory.list(userId);
        Map<Long, Memory> byId = items.stream().collect(Collectors.toMap(Memory::id, Function.identity()));
        return new MemoryView(available, memory.switchedOn(userId), items.stream().map(item -> NoteView.of(item, byId)).toList());
    }

    /** The student pressed Remember under the chat's offer. Refused when memory is off, the item is empty, or the list is full. */
    @PostMapping
    public ResponseEntity<NoteView> remember(@AuthenticationPrincipal Jwt token, @RequestBody RememberRequest request) {
        long userId = ownerOf(token);
        if (!memory.enabled(userId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Memory is switched off, so nothing can be remembered.");
        }
        String words = request == null ? null : request.content();
        if (MemoryStore.clean(words).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "There is nothing to remember.");
        }
        Memory.Kind kind = request.kind() == null ? Memory.Kind.NOTE : Memory.Kind.parse(request.kind())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not a kind of note."));
        return memory.remember(userId, kind, words).map(item -> {
            if (item.kind() == Memory.Kind.DECISION) {
                // N-3: the careers the card showed this decision ruling out or in are kept as fields with it
                picture.keepCardRulings(userId, item, request.rulesOut(), request.rulesIn());
            }
            events.publishEvent(new PictureReader.Changed(userId));
            return ResponseEntity.status(HttpStatus.CREATED).body(NoteView.of(item, Map.of()));
        }).orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "You already keep " + MemoryStore.MAX_STATED
                        + " notes in your own words. Delete one on your Profile screen first."));
    }

    @PostMapping("/{id}/keep")
    public ResponseEntity<Void> keep(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        long userId = ownerOf(token);
        if (!memory.keep(userId, id)) {
            return ResponseEntity.notFound().build();
        }
        events.publishEvent(new PictureReader.Changed(userId));
        return ResponseEntity.noContent().build();
    }

    /** The student changed an item's words in the panel. Not found for anything but their own pending or kept item. */
    @PutMapping("/{id}")
    public ResponseEntity<Void> edit(@AuthenticationPrincipal Jwt token, @PathVariable long id, @RequestBody EditRequest request) {
        String words = request == null ? null : request.content();
        if (MemoryStore.clean(words).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A note cannot be empty. Delete it instead.");
        }
        long userId = ownerOf(token);
        if (!memory.edit(userId, id, words)) {
            return ResponseEntity.notFound().build();
        }
        events.publishEvent(new PictureReader.Changed(userId));
        return ResponseEntity.noContent().build();
    }

    /** The student marks one of their own kept items as no longer current: it stays listed for their record and is never used. */
    @PostMapping("/{id}/retire")
    public ResponseEntity<Void> retire(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        long userId = ownerOf(token);
        if (!memory.markNoLongerCurrent(userId, id)) {
            return ResponseEntity.notFound().build();
        }
        events.publishEvent(new PictureReader.Changed(userId));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        return memory.delete(ownerOf(token), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> clear(@AuthenticationPrincipal Jwt token) {
        memory.clear(ownerOf(token));
        return ResponseEntity.noContent().build();
    }

    /** Switching memory off deletes every item (Decision 80(a)); switching it on keeps nothing from before. */
    @PutMapping("/switch")
    public MemoryView setSwitch(@AuthenticationPrincipal Jwt token, @RequestBody SwitchRequest request) {
        if (request == null || request.enabled() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say whether memory is on or off.");
        }
        memory.setEnabled(ownerOf(token), request.enabled());
        return view(token);
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
