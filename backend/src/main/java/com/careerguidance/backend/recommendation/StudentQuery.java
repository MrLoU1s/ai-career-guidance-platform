package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * The text the fused ranking matches careers against (Decision 94 option 3; v2 plan 6.12): everything the student confirmed, and only
 * that. The profile's four groups and the note they wrote (Decision 73), the memory items they kept of the kinds the rule file names
 * (a goal, an interest, a strength, a story; never a pending or retired item), and the interest facets they kept (the profile's copy,
 * so a student with memory off still counts; since Decision 102(a), only the facets labelled "for", which the caller passes). The copy of a
 * facet that memory keeps (evidence {@code interest-check} or {@code interest-facet}) is not read again: the facet itself counts, with
 * its direction, and an "avoid" facet's copy would otherwise lift what it avoids. A constraint, a concern and a decision are never text: the encoder represents topic and
 * not negation, so "not in a hospital" would pull hospital careers up (Decision 46's probe). They are rules instead.
 *
 * <p>What the student said about the work they want comes first and the programme last, so a long profile cannot crowd out the facets
 * and goals when the query reaches its length cap; parts are taken whole until the next would pass it. The text goes only to the
 * recommender, which embeds it and keeps nothing (DR-08).
 */
final class StudentQuery {

    /** The evidence of a memory item that is a copy of an interest facet (Decision 95(c), (f)). */
    private static final Set<String> FACET_COPIES = Set.of(MemoryStore.INTEREST_CHECK, MemoryStore.INTEREST_FACET);

    private StudentQuery() {
    }

    /** What the query is made of: the student's confirmed data, already read for this student. */
    record Confirmed(String programme, List<String> courses, List<String> skills, List<String> interests, String note,
            List<Memory> kept, List<String> facets) {
    }

    static String text(Confirmed data, Set<Memory.Kind> kinds, int maxChars) {
        List<String> parts = new ArrayList<>();
        add(parts, "Work I would enjoy", data.facets());
        add(parts, "My goals", itemsOf(data.kept(), Memory.Kind.GOAL, kinds));
        add(parts, "My interests", concat(itemsOf(data.kept(), Memory.Kind.INTEREST, kinds), data.interests()));
        if (data.note() != null && !data.note().isBlank()) {
            parts.add("In my own words: " + end(data.note().strip()));
        }
        add(parts, "My strengths", concat(itemsOf(data.kept(), Memory.Kind.STRENGTH, kinds), data.skills()));
        add(parts, "My experience", itemsOf(data.kept(), Memory.Kind.STORY, kinds));
        add(parts, "Courses", data.courses());
        if (data.programme() != null && !data.programme().isBlank()) {
            parts.add("Programme: " + end(data.programme().strip()));
        }
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (text.length() + part.length() + 1 > maxChars) {
                break;
            }
            text.append(text.isEmpty() ? "" : " ").append(part);
        }
        return text.toString();
    }

    private static List<String> itemsOf(List<Memory> kept, Memory.Kind kind, Set<Memory.Kind> kinds) {
        if (!kinds.contains(kind)) {
            return List.of();
        }
        // Only a kept item counts; the store's usable() already returns only those, and this says so again.
        return kept.stream().filter(m -> m.kind() == kind && m.usable() && m.topic() == null
                && (m.evidence() == null || !FACET_COPIES.contains(m.evidence())))
                .map(Memory::content).toList();
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b == null ? List.of() : b);
        return all;
    }

    private static void add(List<String> parts, String label, List<String> values) {
        List<String> clean = values == null ? List.of()
                : values.stream().filter(v -> v != null && !v.isBlank()).map(v -> v.strip().replaceAll("[.;]+$", "")).toList();
        if (!clean.isEmpty()) {
            parts.add(label + ": " + String.join("; ", clean) + ".");
        }
    }

    private static String end(String text) {
        return text.endsWith(".") ? text : text + ".";
    }
}
