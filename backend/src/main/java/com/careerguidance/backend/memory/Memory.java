package com.careerguidance.backend.memory;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * One item the assistant knows about a student (v2 plan 6.9; Decision 93), a row of {@code student_facts}. An item is personal
 * data: it is the student's own, shown in the panel on their Profile screen, editable and deletable there, and removed with the
 * account (FR-10).
 *
 * @param id the item's identifier
 * @param kind what the item is about
 * @param content the item's text: the student's words for a stated item, the platform's for an event, the model's for an inferred
 *        one until the student edits it
 * @param source how the item came to be
 * @param evidence where it came from ({@code conversation:12}), or null
 * @param topic for an event, what it is about (for example {@code focus:C014}); null otherwise
 * @param status pending until kept, for an inferred item; kept; or retired, no longer current
 * @param proposal for a pending item, what keeping it does; null otherwise
 * @param replaces for a pending update or retirement, the kept item it changes; null otherwise
 */
public record Memory(long id, Kind kind, String content, Source source, String evidence, String topic, Status status,
        Proposal proposal, Long replaces, Instant createdAt, Instant updatedAt) {

    /** The eight kinds of the plan, and a note the student asked to be remembered without one. */
    public enum Kind {
        GOAL("Goal"),
        INTEREST("Interest"),
        STRENGTH("Strength"),
        CONSTRAINT("Constraint"),
        CONCERN("Concern"),
        DECISION("Decision"),
        PROGRESS("Progress"),
        STORY("Story"),
        NOTE("Note");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        /** The kind's name in a prompt. */
        public String label() {
            return label;
        }

        /** The kind a model or a request named, ignoring case; empty for anything else. */
        public static Optional<Kind> parse(String name) {
            if (name == null) {
                return Optional.empty();
            }
            try {
                return Optional.of(valueOf(name.strip().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }
    }

    public enum Source {
        /** The student's own words, kept on their click, or an item they edited. */
        STATED,
        /** Proposed by the model from a conversation; pending until the student keeps it. */
        INFERRED,
        /** Written by the platform when something happened. */
        EVENT
    }

    public enum Status {
        PENDING,
        KEPT,
        RETIRED
    }

    /** What keeping a pending item does. */
    public enum Proposal {
        ADD,
        UPDATE,
        RETIRE
    }

    /** True for an item the assistant may use: kept, and neither pending nor retired. */
    public boolean usable() {
        return status == Status.KEPT;
    }

    public boolean pending() {
        return status == Status.PENDING;
    }
}
