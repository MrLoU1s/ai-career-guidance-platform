package com.careerguidance.backend.interest;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.memory.MemoryStore;

/**
 * What a student kept about the work they would enjoy (Decision 95(c); v2 plan 6.10): at most {@link #MAX} facets of a few words
 * each, from the say-back at the end of the interest check or from a card the assistant offered in a guided exploration, each kept
 * only on the student's own press. A facet is part of the student's profile, not of their memory: it stays when memory is off. It is
 * read into the student block and orders "Careers linked to your interests"; a copy goes to memory as an interest item when memory
 * is on (the caller does that). Every call acts for the one student the caller names from the token.
 */
public class InterestFacets {

    /** The most facets a student keeps; the table holds positions 1 to 6. */
    public static final int MAX = 6;

    /** The longest a facet may be, in characters. */
    public static final int MAX_CONTENT = 160;

    /** Where a facet was kept: the end of the interest check, or a card in a conversation. */
    public enum Source {
        CHECK("check"), CONVERSATION("conversation");

        private final String stored;

        Source(String stored) {
            this.stored = stored;
        }

        public String stored() {
            return stored;
        }
    }

    public record Facet(long id, int position, String content, String source, Instant createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public InterestFacets(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** A facet's words made safe to keep and to sit in a prompt, as a memory item's are, cut to {@link #MAX_CONTENT}. */
    public static String clean(String words) {
        return MemoryStore.clean(words, MAX_CONTENT);
    }

    /** The student's facets in the order they were kept. */
    public List<Facet> list(long userId) {
        return jdbc.query("SELECT facet_id, position, content, source, created_at FROM interest_facets WHERE user_id = ? "
                + "ORDER BY position", (rs, i) -> new Facet(rs.getLong("facet_id"), rs.getInt("position"), rs.getString("content"),
                        rs.getString("source"), rs.getTimestamp("created_at").toInstant()), userId);
    }

    /** The texts of the student's facets, in order. */
    public List<String> texts(long userId) {
        return list(userId).stream().map(Facet::content).toList();
    }

    /**
     * The facets an interest check ended with replace every facet the student had: the check is their latest, deliberate account of
     * what they enjoy. Run inside the caller's transaction.
     *
     * @return the facets kept, cleaned, without repeats, at most {@link #MAX}
     */
    public List<String> replace(long userId, List<String> words) {
        jdbc.update("DELETE FROM interest_facets WHERE user_id = ?", userId);
        List<String> kept = distinct(words, List.of(), MAX);
        insert(userId, kept, 1, Source.CHECK);
        return kept;
    }

    /**
     * Adds facets kept from a card in a conversation after those the student has, leaving out a repeat and anything past {@link #MAX}.
     *
     * @return the facets added
     */
    public List<String> add(long userId, List<String> words) {
        List<Facet> have = list(userId);
        List<String> added = distinct(words, have.stream().map(Facet::content).toList(), MAX - have.size());
        int next = have.stream().mapToInt(Facet::position).max().orElse(0) + 1;
        if (next + added.size() - 1 > MAX) {
            // positions are kept 1 to 6; a gap left by a deleted facet is closed first
            renumber(userId, have);
            next = have.size() + 1;
        }
        insert(userId, added, next, Source.CONVERSATION);
        return added;
    }

    /** Deletes one of the student's facets; false if it is not theirs. */
    public boolean delete(long userId, long facetId) {
        return jdbc.update("DELETE FROM interest_facets WHERE user_id = ? AND facet_id = ?", userId, facetId) > 0;
    }

    /** Deletes every facet the student has; how many. */
    public int deleteAll(long userId) {
        return jdbc.update("DELETE FROM interest_facets WHERE user_id = ?", userId);
    }

    private void renumber(long userId, List<Facet> have) {
        // two passes, so that no position is held twice in between
        for (Facet facet : have) {
            jdbc.update("UPDATE interest_facets SET position = ? WHERE facet_id = ? AND user_id = ?", facet.position() + MAX + 1,
                    facet.id(), userId);
        }
        for (int i = 0; i < have.size(); i++) {
            jdbc.update("UPDATE interest_facets SET position = ? WHERE facet_id = ? AND user_id = ?", i + 1, have.get(i).id(), userId);
        }
    }

    private void insert(long userId, List<String> contents, int from, Source source) {
        Timestamp now = Timestamp.from(clock.instant());
        for (int i = 0; i < contents.size(); i++) {
            jdbc.update("INSERT INTO interest_facets (user_id, position, content, source, created_at) VALUES (?, ?, ?, ?, ?)", userId,
                    from + i, contents.get(i), source.stored(), now);
        }
    }

    /** The cleaned, non-empty words that are not already among {@code have} or each other (ignoring case), at most {@code room}. */
    static List<String> distinct(List<String> words, List<String> have, int room) {
        Set<String> seen = new HashSet<>();
        have.forEach(text -> seen.add(text.toLowerCase(Locale.ROOT)));
        List<String> kept = new ArrayList<>();
        for (String word : words == null ? List.<String>of() : words) {
            String text = clean(word);
            if (kept.size() < Math.max(room, 0) && !text.isEmpty() && seen.add(text.toLowerCase(Locale.ROOT))) {
                kept.add(text);
            }
        }
        return kept;
    }
}
