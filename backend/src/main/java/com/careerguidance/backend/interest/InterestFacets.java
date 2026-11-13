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
 * What a student kept about the work they would enjoy or would rather avoid (Decision 95(c); v2 plan 6.10): at most {@link #MAX}
 * facets of a few words each, from the say-back at the end of the interest check or from a card the assistant offered in a guided
 * exploration, each kept only on the student's own press. A facet is part of the student's profile, not of their memory: it stays when
 * memory is off. It is read into the student block and orders "Careers linked to your interests"; a copy goes to memory as an
 * interest item when memory is on (the caller does that). Every call acts for the one student the caller names from the token.
 *
 * <p>Decision 102(a), R-1: each facet carries a {@link Label}, its direction and strength, recorded by the model as fields (never by a
 * word list, and never by changing the words). It is null until the facet is labelled, and an unlabelled facet is neutral: the
 * rankings neither lift nor push down a career for it, and never quote it as a reason.
 */
public class InterestFacets {

    /** The most facets a student keeps; the table holds positions 1 to 16 (V33, Decision 141(d); the say-back offers up to 8). */
    public static final int MAX = 16;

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

    /** Whether a facet says what the student would enjoy ({@code for}) or would rather avoid ({@code against}). */
    public enum Direction {
        FOR("for"), AGAINST("against");

        private final String stored;

        Direction(String stored) {
            this.stored = stored;
        }

        public String stored() {
            return stored;
        }

        /** The direction a stored or sent value names, or null for anything else. */
        public static Direction of(String value) {
            for (Direction direction : values()) {
                if (direction.stored.equals(value)) {
                    return direction;
                }
            }
            return null;
        }
    }

    /** How strongly the answers show it: {@code strong} or {@code mild}. */
    public enum Strength {
        STRONG("strong"), MILD("mild");

        private final String stored;

        Strength(String stored) {
            this.stored = stored;
        }

        public String stored() {
            return stored;
        }

        public static Strength of(String value) {
            for (Strength strength : values()) {
                if (strength.stored.equals(value)) {
                    return strength;
                }
            }
            return null;
        }
    }

    /** A facet's direction and strength, both or neither. */
    public record Label(Direction direction, Strength strength) {

        public Label {
            if (direction == null || strength == null) {
                throw new IllegalArgumentException("a label has a direction and a strength");
            }
        }

        /** The label two sent values name, or null when either is missing or not one of the values. */
        public static Label of(String direction, String strength) {
            Direction d = Direction.of(direction);
            Strength s = Strength.of(strength);
            return d == null || s == null ? null : new Label(d, s);
        }

        public boolean against() {
            return direction == Direction.AGAINST;
        }

        /** How much an against facet pushes careers down: a strong one fully, a mild one by half (Decision 102 addendum). */
        public double weight() {
            return strength == Strength.STRONG ? 1.0 : 0.5;
        }
    }

    /**
     * A stored facet; {@code label} is null until it is labelled. {@code kind} is the kind of work a line kept from the adaptive
     * check's say-back is about (V24), set by the check's code; null for any other line, which the model reads.
     */
    public record Facet(long id, int position, String content, String source, Instant createdAt, Label label, String kind, String strand) {

        public Facet(long id, int position, String content, String source, Instant createdAt, Label label) {
            this(id, position, content, source, createdAt, label, null, null);
        }

        public Facet(long id, int position, String content, String source, Instant createdAt, Label label, String kind) {
            this(id, position, content, source, createdAt, label, kind, null);
        }

        public boolean isFor() {
            return label != null && label.direction() == Direction.FOR;
        }

        public boolean isAgainst() {
            return label != null && label.against();
        }
    }

    /**
     * A facet to keep: its words, its label when the model or the check's code gave one (null otherwise), and the kind of work it is
     * about when the adaptive check's code made it (null otherwise; a kind always comes with a label).
     */
    public record Kept(String text, Label label, String kind, String strand) {

        public Kept(String text, Label label) {
            this(text, label, null, null);
        }

        /** A line about a kind of work. */
        public Kept(String text, Label label, String kind) {
            this(text, label, kind, null);
        }

        /** A line about a strand within a field (Decision 146; V34): {@code strand} is a strand's identifier, {@code kind} null. */
        public static Kept ofStrand(String text, Label label, String strand) {
            return new Kept(text, label, null, strand);
        }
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
        return jdbc.query("SELECT facet_id, position, content, source, created_at, direction, strength, kind, strand FROM interest_facets "
                + "WHERE user_id = ? ORDER BY position", (rs, i) -> new Facet(rs.getLong("facet_id"), rs.getInt("position"),
                        rs.getString("content"), rs.getString("source"), rs.getTimestamp("created_at").toInstant(),
                        Label.of(rs.getString("direction"), rs.getString("strength")), rs.getString("kind"), rs.getString("strand")),
                userId);
    }

    /** The texts of the student's facets, in order, whatever their label (for a repeat check, or a prompt that labels nothing). */
    public List<String> texts(long userId) {
        return list(userId).stream().map(Facet::content).toList();
    }

    /** The texts of the facets that say what the student would enjoy, in order; an unlabelled or against facet is not among them. */
    public List<String> forTexts(long userId) {
        return list(userId).stream().filter(Facet::isFor).map(Facet::content).toList();
    }

    /**
     * The student's facets as a prompt shows them (Decision 102(a)): the words, with "(would rather avoid)" after a facet labelled
     * against, so a model reading a list headed by the work they enjoy is not told an avoided kind of work is enjoyed.
     */
    public List<String> forPrompt(long userId) {
        return list(userId).stream().map(facet -> facet.isAgainst()
                ? clean(facet.content()).replaceAll("[.;\\s]+$", "") + " (would rather avoid)" : facet.content()).toList();
    }

    /** The student's facets that are not labelled yet. */
    public List<Facet> unlabelled(long userId) {
        return list(userId).stream().filter(facet -> facet.label() == null).toList();
    }

    /**
     * Labels one of the student's facets, only if it has no label yet, so a label is written once and an edit made meanwhile
     * (which deletes and re-adds) is not labelled from the old words; false if it is not theirs or already labelled.
     */
    public boolean label(long userId, long facetId, Label label) {
        return jdbc.update("UPDATE interest_facets SET direction = ?, strength = ? WHERE user_id = ? AND facet_id = ? "
                + "AND direction IS NULL", label.direction().stored(), label.strength().stored(), userId, facetId) > 0;
    }

    /** Students with a facet still unlabelled who have agreed to consent version {@code consentVersion} or later, at most {@code limit}. */
    public List<Long> studentsWithUnlabelled(int consentVersion, int limit) {
        return jdbc.queryForList("SELECT DISTINCT f.user_id FROM interest_facets f JOIN users u ON u.user_id = f.user_id "
                + "WHERE f.direction IS NULL AND u.consent_version >= ? AND u.deletion_due_at IS NULL ORDER BY f.user_id LIMIT ?", Long.class, consentVersion, limit);
    }

    /**
     * The facets an interest check ended with replace every facet the student had: the check is their latest, deliberate account of
     * what they enjoy. Run inside the caller's transaction.
     *
     * @return the facets kept, cleaned, without repeats, at most {@link #MAX}
     */
    public List<String> replace(long userId, List<String> words) {
        return replaceKept(userId, words == null ? List.of() : words.stream().map(word -> new Kept(word, null)).toList());
    }

    /** As {@link #replace}, keeping each facet's label where it has one. */
    public List<String> replaceKept(long userId, List<Kept> kept) {
        jdbc.update("DELETE FROM interest_facets WHERE user_id = ?", userId);
        List<Kept> distinct = distinct(kept, List.of(), MAX);
        insert(userId, distinct, 1, Source.CHECK);
        return distinct.stream().map(Kept::text).toList();
    }

    /**
     * Adds facets kept from a card in a conversation after those the student has, leaving out a repeat and anything past {@link #MAX}.
     * They are added unlabelled; the labelling job labels them.
     *
     * @return the facets added
     */
    public List<String> add(long userId, List<String> words) {
        List<Facet> have = list(userId);
        List<Kept> added = distinct(words == null ? List.of() : words.stream().map(word -> new Kept(word, null)).toList(),
                have.stream().map(Facet::content).toList(), MAX - have.size());
        int next = have.stream().mapToInt(Facet::position).max().orElse(0) + 1;
        if (next + added.size() - 1 > MAX) {
            // positions are kept 1 to MAX; a gap left by a deleted facet is closed first
            renumber(userId, have);
            next = have.size() + 1;
        }
        insert(userId, added, next, Source.CONVERSATION);
        return added.stream().map(Kept::text).toList();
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
        // in position order, each moves down to the next free place: the place is always free (every earlier facet already moved to
        // a lower one, every later one is higher), so no position is held twice and none leaves the table's 1 to MAX
        for (int i = 0; i < have.size(); i++) {
            jdbc.update("UPDATE interest_facets SET position = ? WHERE facet_id = ? AND user_id = ?", i + 1, have.get(i).id(), userId);
        }
    }

    private void insert(long userId, List<Kept> kept, int from, Source source) {
        Timestamp now = Timestamp.from(clock.instant());
        for (int i = 0; i < kept.size(); i++) {
            Label label = kept.get(i).label();
            jdbc.update("INSERT INTO interest_facets (user_id, position, content, source, created_at, direction, strength, kind, strand) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", userId, from + i, kept.get(i).text(), source.stored(), now,
                    label == null ? null : label.direction().stored(), label == null ? null : label.strength().stored(),
                    label == null ? null : kept.get(i).kind(), label == null ? null : kept.get(i).strand());
        }
    }

    /** The cleaned, non-empty facets that are not already among {@code have} or each other (ignoring case), at most {@code room}. */
    static List<Kept> distinct(List<Kept> kept, List<String> have, int room) {
        Set<String> seen = new HashSet<>();
        have.forEach(text -> seen.add(text.toLowerCase(Locale.ROOT)));
        List<Kept> out = new ArrayList<>();
        for (Kept one : kept == null ? List.<Kept>of() : kept) {
            String text = one == null ? "" : clean(one.text());
            if (out.size() < Math.max(room, 0) && !text.isEmpty() && seen.add(text.toLowerCase(Locale.ROOT))) {
                out.add(new Kept(text, one.label(), one.kind(), one.strand()));
            }
        }
        return out;
    }
}
