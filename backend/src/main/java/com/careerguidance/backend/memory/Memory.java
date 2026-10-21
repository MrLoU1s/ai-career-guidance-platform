package com.careerguidance.backend.memory;

import java.time.Instant;

/**
 * One note the assistant keeps about a student across conversations (item M3; Decision 80). A note is personal data: it is
 * the student's own, shown on their Profile screen, deletable there, and removed with the account (FR-10).
 *
 * @param id the note's identifier
 * @param kind how the note came to be
 * @param topic for a {@link Kind#DERIVED} note, what it is about (for example {@code focus:C014}); null otherwise
 * @param content the note's text: the platform's own words for a derived note, the student's for a stated one, the model's
 *        for an extracted one
 * @param confirmed false only for an extracted note the student has not kept yet; a pending note is never used
 */
public record Memory(long id, Kind kind, String topic, String content, boolean confirmed, Instant createdAt,
        Instant updatedAt) {

    public enum Kind {
        /** Written by the platform when something happens: a career in focus, a CV reviewed, an interview practised. */
        DERIVED,
        /** The student's own words, kept after they pressed Remember. */
        STATED,
        /** Proposed by the model from a finished conversation (item M2); pending until the student keeps it. */
        EXTRACTED
    }

    /** True for a note the assistant may use: anything but a pending suggestion. */
    public boolean usable() {
        return confirmed;
    }
}
