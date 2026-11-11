package com.careerguidance.backend.record;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The stories the student kept and where each stands (Sprint 8E.4), student only: to file, in their record, or for interviews only. A
 * story is the caller's own, from the token's subject: another student's is a 404 (NFR-05, DR-08), and an administrator has no part in
 * it. Nothing is added here: a story comes from a practice or a conversation and is kept with a press (Decision 99(f)); this changes
 * where it stands, or deletes it. No count of how often a story is used and nothing about sharing it is kept or shown.
 */
@RestController
@RequestMapping("/api/stories")
@PreAuthorize("hasRole('STUDENT')")
public class StoriesController {

    /** A new state for one story, or for every story in "To file" ({@code from} is then {@code to-file}). */
    public record StateRequest(String state, String from) {
    }

    private final Stories stories;

    public StoriesController(Stories stories) {
        this.stories = stories;
    }

    /** The caller's stories: those still to file, and all of them. */
    @GetMapping
    public Stories.Shelf shelf(@AuthenticationPrincipal Jwt token) {
        return stories.shelf(ownerOf(token));
    }

    /** One story's new state. Not found for anything but the caller's own story. */
    @PutMapping("/{id}/state")
    public ResponseEntity<Void> setState(@AuthenticationPrincipal Jwt token, @PathVariable long id, @RequestBody StateRequest request) {
        Stories.State state = stateOf(request);
        return stories.setState(ownerOf(token), id, state) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /** Every story in "To file" to one new state, in one request ("Keep all for interviews only"); says how many changed. */
    @PutMapping("/state")
    public Map<String, Integer> setAll(@AuthenticationPrincipal Jwt token, @RequestBody StateRequest request) {
        Stories.State state = stateOf(request);
        if (request.from() == null || !Stories.State.TO_FILE.stored().equals(request.from())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only the stories still to file can be changed together.");
        }
        if (state == Stories.State.TO_FILE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose where these stories go.");
        }
        return Map.of("changed", stories.setAllToFile(ownerOf(token), state));
    }

    /** Deletes one story. Not found for anything but the caller's own. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt token, @PathVariable long id) {
        return stories.delete(ownerOf(token), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    private static Stories.State stateOf(StateRequest request) {
        return Stories.State.of(request == null ? null : request.state()).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose to file it, put it in your record or keep it for interviews only."));
    }

    private static long ownerOf(Jwt token) {
        return Long.parseLong(token.getSubject());
    }
}
