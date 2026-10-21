package com.careerguidance.backend.memory;

import java.time.Instant;
import java.util.List;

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

/**
 * The "What I remember about you" panel (item M3; Decision 80), student only. The notes are always the caller's own: the
 * student comes from the token's subject, never from the request, so no student can name another's note (NFR-05, DR-08).
 * The panel lists the notes, deletes one, clears them all, keeps a pending suggestion, and switches memory off, which deletes
 * them. A note in the student's own words is added only by their press of Remember under the chat's offer.
 */
@RestController
@RequestMapping("/api/memory")
@PreAuthorize("hasRole('STUDENT')")
public class MemoryController {

    /** One note as the panel shows it; {@code pending} marks a suggestion the student has not kept (Decision 80(d)). */
    public record NoteView(long id, String kind, String content, boolean pending, Instant updatedAt) {

        static NoteView of(Memory note) {
            return new NoteView(note.id(), note.kind().name(), note.content(), !note.confirmed(), note.updatedAt());
        }
    }

    /**
     * @param available false when the server runs with memory off, so the panel says so instead of offering a switch
     * @param enabled the student's own switch
     */
    public record MemoryView(boolean available, boolean enabled, List<NoteView> notes) {
    }

    public record RememberRequest(String content) {
    }

    public record SwitchRequest(Boolean enabled) {
    }

    private final MemoryStore memory;
    private final boolean available;

    public MemoryController(MemoryStore memory, AssistantProperties settings) {
        this.memory = memory;
        this.available = settings.memory().enabled();
    }

    @GetMapping
    public MemoryView view(@AuthenticationPrincipal Jwt token) {
        long userId = ownerOf(token);
        return new MemoryView(available, memory.switchedOn(userId), memory.list(userId).stream().map(NoteView::of).toList());
    }

    /** The student pressed Remember under the chat's offer. Refused when memory is off, the note is empty, or the list is full. */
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
        return memory.remember(userId, words).map(note -> ResponseEntity.status(HttpStatus.CREATED).body(NoteView.of(note)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "You already keep " + MemoryStore.MAX_STATED
                        + " notes in your own words. Delete one on your Profile screen first."));
    }

    @PostMapping("/{id}/keep")
    public ResponseEntity<Void> keep(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        return memory.keep(ownerOf(token), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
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

    /** Switching memory off deletes every note (Decision 80(a)); switching it on keeps nothing from before. */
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
