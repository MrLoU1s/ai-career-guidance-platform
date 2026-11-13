package com.careerguidance.backend.picture;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestFacets.Direction;
import com.careerguidance.backend.interest.InterestFacets.Strength;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.memory.MemoryStore.CareerMark;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;

/**
 * One picture of the student (Decision 102, R-3; v2 plan 6.20, item 6B.3): for each kind of work, whether they want it or would rather
 * avoid it, how strongly, where that came from and the words it came from; with what they bring (facts), the careers a kept decision
 * rules in or out (N-3) and the limits a kept constraint states. Every entry is a field the scorer reads; no student sentence is matched
 * as raw words (N-4).
 *
 * <p><b>Where entries come from.</b> Only from what the student saved or kept with a press: the profile's programme (weakly),
 * interests and note; the lines kept from the interest check; the memory items they kept (goals, interests, strengths, stories,
 * decisions, constraints); the careers they marked Interested; and a saved interest check result (weakly, Decision 102(f)). Each is a
 * <em>source</em>, named by its kind and reference and fingerprinted by the words it holds. The model reads the text sources into fields
 * ({@link PictureReader}); the marks and the saved result are read by rule here, with no model.
 *
 * <p><b>Kept in step with the sources.</b> Every read of the picture ({@link #current}) first works out the student's sources as they
 * are now. An entry whose source has gone (a deleted item, memory switched off, a cleared mark) or whose words have changed is dropped
 * at once; a changed source is read again. An entry the student changed on the Profile screen becomes theirs (source {@code you}) and
 * stays whatever happens to where it came from. An entry the student removed does not come back unless its source's words change.
 *
 * <p>Every method acts for the one student the caller names from the token. Nothing here logs an entry or a student's words.
 */
public class StudentPicture {

    /** The longest an entry's words or a fact may be. */
    public static final int MAX_WORDS = 160;

    /** How many of the profile's interests one statement to the reader holds (Decision 141). */
    static final int INTERESTS_PER_STATEMENT = 3;

    /**
     * What an entry is. A {@code STRAND} entry (Decision 146) is a work entry about a strand within a field rather than a kind of
     * work: its {@code kind} holds the strand's identifier ({@link FieldStrands}), and it is read only by the scorer's strand term, which
     * reorders careers within that field.
     */
    public enum Type {
        WORK("work"), FACT("fact"), RULES_OUT("rules-out"), RULES_IN("rules-in"), CONSTRAINT("constraint"), STRAND("strand");

        private final String stored;

        Type(String stored) {
            this.stored = stored;
        }

        public String stored() {
            return stored;
        }

        static Type of(String value) {
            return Arrays.stream(values()).filter(t -> t.stored.equals(value)).findFirst().orElseThrow();
        }
    }

    /** Where an entry came from; {@code YOU} for one the student changed on the Profile screen. */
    public enum Source {
        PROGRAMME("programme", 0.5), INTERESTS("interests", 1.0), NOTE("note", 1.0), FACET("facet", 1.0), MEMORY("memory", 1.0),
        MARK("mark", 0.5), CHECK("check", 0.25), YOU("you", 1.0);

        private final String stored;
        private final double weight;

        Source(String stored, double weight) {
            this.stored = stored;
            this.weight = weight;
        }

        public String stored() {
            return stored;
        }

        /**
         * How much an entry from here counts (Decision 103): a saved Mini-IP result weakly (R-3, Decision 102(f)), a career marked
         * Interested by half, since a mark says the student likes the career and not which part of its work, and the programme by half
         * (Decision 141: it was a quarter, which let an interests list outvote three years of study).
         */
        public double weight() {
            return weight;
        }

        static Source of(String value) {
            return Arrays.stream(values()).filter(s -> s.stored.equals(value)).findFirst().orElse(null);
        }
    }

    /** One entry. {@code kind}, {@code direction} and {@code strength} are set for a work entry only; {@code value} for the others. */
    public record Entry(long id, Type type, String kind, Direction direction, Strength strength, String value, String words,
            Source source, Source origin, String sourceRef, Instant createdAt) {

        /** How much a work or strand entry counts, signed: positive for work wanted, negative for work to avoid (Decision 103). */
        public double weight() {
            if (type != Type.WORK && type != Type.STRAND) {
                return 0;
            }
            double w = (strength == Strength.STRONG ? 1.0 : 0.5) * source.weight();
            return direction == Direction.AGAINST ? -w : w;
        }
    }

    /**
     * A text source the model has not read in its present words. {@code facet} is the kept line's label (its direction and strength,
     * R-1) for a facet, null otherwise; {@code memoryKind} the kind of a kept memory item, null otherwise.
     */
    public record Statement(Source source, String ref, String digest, String text, InterestFacets.Label facet, Memory.Kind memoryKind) {
    }

    /** The picture now: its entries, its version (a fingerprint of them, Decision 102(c), N-9), and the text sources not yet read. */
    public record Picture(List<Entry> entries, String version, List<Statement> unread) {

        public List<Entry> work() {
            return entries.stream().filter(e -> e.type() == Type.WORK).toList();
        }

        /** The strand entries (Decision 146): what the student wants or would rather avoid within a field. */
        public List<Entry> strands() {
            return entries.stream().filter(e -> e.type() == Type.STRAND).toList();
        }

        public List<Entry> of(Type type) {
            return entries.stream().filter(e -> e.type() == type).toList();
        }

        public boolean wantsSomething() {
            return work().stream().anyMatch(e -> e.weight() > 0);
        }
    }

    /** A reading of one text source by the model, already checked: the entries to write for it. */
    public record Reading(List<Entry> entries) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final StudentProfileRepository profiles;
    private final InterestFacets facets;
    private final MemoryStore memory;
    private final InterestResults results;
    private final CareerPictures careers;

    public StudentPicture(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, StudentProfileRepository profiles,
            InterestFacets facets, MemoryStore memory, InterestResults results, CareerPictures careers) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
        this.profiles = profiles;
        this.facets = facets;
        this.memory = memory;
        this.results = results;
        this.careers = careers;
    }

    public WorkKinds kinds() {
        return careers.kinds();
    }

    /** The fields and strands (Decision 146). */
    public FieldStrands strands() {
        return careers.strands();
    }

    // ---- the sources ---------------------------------------------------------------------------------------------------------------

    /** One source as it is now: what it is, its fingerprint, and for a text source what the model reads. */
    private record Current(Source source, String ref, String digest, Statement statement, List<Entry> byRule) {
    }

    /** The memory kinds the model reads (a decision and a constraint are read for their rulings and limits). */
    static final Set<Memory.Kind> READ_KINDS = Set.of(Memory.Kind.GOAL, Memory.Kind.INTEREST, Memory.Kind.STRENGTH, Memory.Kind.STORY,
            Memory.Kind.DECISION, Memory.Kind.CONSTRAINT, Memory.Kind.NOTE);

    /** A kept line's copy in memory (Decision 95(c), (f)) is not read again: the line itself counts, once (Decision 102 addendum (d)). */
    private static final Set<String> FACET_COPIES = Set.of(MemoryStore.INTEREST_CHECK, MemoryStore.INTEREST_FACET);

    private List<Current> sources(long userId) {
        List<Current> out = new ArrayList<>();
        StudentProfile profile = profiles.findByUserId(userId).orElse(null);
        if (profile != null) {
            String programme = profile.getCourseHistory().programme();
            if (programme != null && !programme.isBlank()) {
                // "programme-v2" (Decision 141): a new reference, so every programme already read mildly is read again, firmly
                out.add(text(Source.PROGRAMME, "programme-v2", programme.strip(), null, null));
            }
            // Decision 141: the interests are read a few at a time, so a long list's minority themes are named too (the reader names
            // at most four kinds for one statement); the scorer then lets the list speak once per kind
            List<String> interests = profile.getInterests();
            for (int i = 0; i < interests.size(); i += INTERESTS_PER_STATEMENT) {
                int group = i / INTERESTS_PER_STATEMENT + 1;
                out.add(text(Source.INTERESTS, "interests-" + group,
                        String.join("; ", interests.subList(i, Math.min(i + INTERESTS_PER_STATEMENT, interests.size()))), null, null));
            }
            if (profile.getAspiration() != null && !profile.getAspiration().isBlank()) {
                out.add(text(Source.NOTE, "note", profile.getAspiration().strip(), null, null));
            }
        }
        for (InterestFacets.Facet facet : facets.list(userId)) {
            // Decision 102, R-5 (6C.4): a line kept from the adaptive check's say-back names its kind of work, so it is written by
            // rule, with no model; any other line is read for its kinds once it carries its direction and strength (R-1), and until
            // then it is neutral
            if (facet.label() != null && facet.kind() != null && kinds().indexOf(facet.kind()) >= 0) {
                List<Entry> entries = List.of(work(facet.kind(), facet.label().direction(), facet.label().strength(),
                        MemoryStore.clean(facet.content(), MAX_WORDS), Source.FACET, Long.toString(facet.id())));
                out.add(new Current(Source.FACET, Long.toString(facet.id()), digest("facet-kind\n" + facet.kind() + "\n"
                        + facet.label().direction().stored() + facet.label().strength().stored() + "\n" + facet.content()), null,
                        entries));
            } else if (facet.label() != null && facet.strand() != null && strands().find(facet.strand()).isPresent()) {
                // Decision 146: a line kept from the second layer names its strand within a field; written by rule, like a kind
                List<Entry> entries = List.of(new Entry(0, Type.STRAND, facet.strand(), facet.label().direction(),
                        facet.label().strength(), null, MemoryStore.clean(facet.content(), MAX_WORDS), Source.FACET, null,
                        Long.toString(facet.id()), null));
                out.add(new Current(Source.FACET, Long.toString(facet.id()), digest("facet-strand\n" + facet.strand() + "\n"
                        + facet.label().direction().stored() + facet.label().strength().stored() + "\n" + facet.content()), null,
                        entries));
            } else if (facet.label() != null) {
                out.add(text(Source.FACET, Long.toString(facet.id()), facet.content(), facet.label(), null));
            }
        }
        for (Memory item : memory.usable(userId)) {
            var mark = CareerMark.from(item.topic());
            if (mark.isPresent()) {
                if (mark.get() == CareerMark.INTERESTED) {
                    String careerId = CareerMark.careerOf(item.topic());
                    List<Entry> entries = markEntries(careerId);
                    if (!entries.isEmpty()) {
                        out.add(new Current(Source.MARK, careerId, digest("mark\n" + careerId + "\n" + version(entries)), null, entries));
                    }
                }
            } else if (item.topic() == null && READ_KINDS.contains(item.kind()) && (item.evidence() == null || !FACET_COPIES.contains(item.evidence()))) {
                out.add(text(Source.MEMORY, Long.toString(item.id()), item.content(), null, item.kind()));
            }
        }
        results.find(userId).ifPresent(result -> {
            if (!InterestScoring.flat(result.scores())) {
                List<Entry> entries = checkEntries(result.scores());
                out.add(new Current(Source.CHECK, "mini-ip", digest("check\n" + Arrays.toString(result.scores()) + "\n"
                        + result.takenAt()), null, entries));
            }
        });
        return out;
    }

    private static Current text(Source source, String ref, String words, InterestFacets.Label label, Memory.Kind kind) {
        String d = digest(source.stored() + "\n" + (kind == null ? "" : kind.name()) + "\n"
                + (label == null ? "" : label.direction().stored() + label.strength().stored()) + "\n" + words);
        return new Current(source, ref, d, new Statement(source, ref, d, words, label, kind), null);
    }

    /** The digest a kept memory item has as a source; a keep card's rulings are stored under it (N-3). */
    public static String memoryDigest(Memory.Kind kind, String content) {
        return digest(Source.MEMORY.stored() + "\n" + kind.name() + "\n\n" + content);
    }

    /** A career marked Interested: its three strongest kinds of work, wanted mildly (Decision 102(g): marks feed the picture). */
    private List<Entry> markEntries(String careerId) {
        double[] picture = careers.of(careerId);
        if (picture == null) {
            return List.of();
        }
        Integer[] order = new Integer[picture.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble((Integer i) -> -picture[i]).thenComparingInt(i -> i));
        String title = jdbc.queryForList("SELECT title FROM career_records WHERE career_id = ?", String.class, careerId).stream()
                .findFirst().orElse(careerId);
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < 3 && i < order.length; i++) {
            entries.add(work(kinds().kinds().get(order[i]).id(), Direction.FOR, Strength.MILD, "You marked " + title + " Interested",
                    Source.MARK, careerId));
        }
        return entries;
    }

    /** A saved Mini-IP result, read as weak evidence (Decision 102(f)): the kinds that go with the two strongest interests, wanted mildly. */
    private List<Entry> checkEntries(int[] scores) {
        Map<String, String> seen = new LinkedHashMap<>();
        for (InterestType type : InterestScoring.strongest(scores)) {
            for (String kind : kinds().interestTypes().getOrDefault(String.valueOf(type.code()), List.of())) {
                seen.putIfAbsent(kind, type.label());
            }
        }
        List<Entry> entries = new ArrayList<>();
        seen.forEach((kind, label) -> entries.add(work(kind, Direction.FOR, Strength.MILD,
                "Your interest check leaned towards " + label, Source.CHECK, "mini-ip")));
        return entries;
    }

    private static Entry work(String kind, Direction direction, Strength strength, String words, Source source, String ref) {
        return new Entry(0, Type.WORK, kind, direction, strength, null, words, source, null, ref, null);
    }

    // ---- reading the picture ---------------------------------------------------------------------------------------------------

    /**
     * The student's picture now. Entries whose source has gone or changed are dropped first, and the marks and the saved result are
     * written by rule; the text sources not yet read are listed for the model.
     */
    public Picture current(long userId) {
        List<Current> now = sources(userId);
        return tx.execute(status -> {
            Map<String, String> current = new HashMap<>();
            now.forEach(c -> current.put(key(c.source(), c.ref()), c.digest()));
            Map<String, String> read = new HashMap<>();
            jdbc.query("SELECT source, source_ref, digest FROM picture_sources WHERE user_id = ?",
                    rs -> {
                        read.put(key(Source.of(rs.getString("source")), rs.getString("source_ref")), rs.getString("digest"));
                    }, userId);
            // forget what has gone or changed, and its entries; an entry the student changed is theirs and stays
            for (Map.Entry<String, String> was : read.entrySet()) {
                if (!was.getValue().equals(current.get(was.getKey()))) {
                    String[] k = was.getKey().split("\u0000", 2);
                    jdbc.update("DELETE FROM picture_sources WHERE user_id = ? AND source = ? AND source_ref = ?", userId, k[0], k[1]);
                }
            }
            List<Object[]> stale = new ArrayList<>();
            jdbc.query("SELECT entry_id, source, source_ref, source_digest FROM student_picture WHERE user_id = ? AND source <> 'you'",
                    rs -> {
                        String k = key(Source.of(rs.getString("source")), rs.getString("source_ref"));
                        if (!rs.getString("source_digest").equals(current.get(k))) {
                            stale.add(new Object[] {rs.getLong("entry_id"), userId});
                        }
                    }, userId);
            if (!stale.isEmpty()) {
                jdbc.batchUpdate("DELETE FROM student_picture WHERE entry_id = ? AND user_id = ?", stale);
            }
            // the sources read by rule are written now; the text sources wait for the model
            List<Statement> unread = new ArrayList<>();
            for (Current c : now) {
                if (c.digest().equals(read.get(key(c.source(), c.ref())))) {
                    continue;
                }
                if (c.byRule() != null) {
                    insert(userId, c.byRule(), c.source(), c.ref(), c.digest());
                    markRead(userId, c.source(), c.ref(), c.digest());
                } else {
                    unread.add(c.statement());
                }
            }
            List<Entry> entries = list(userId);
            return new Picture(entries, version(entries), List.copyOf(unread));
        });
    }

    /** The student's entries as stored, oldest first. */
    public List<Entry> list(long userId) {
        return jdbc.query("SELECT entry_id, entry_type, kind, direction, strength, value, words, source, origin, source_ref, created_at "
                + "FROM student_picture WHERE user_id = ? ORDER BY entry_id", (rs, i) -> new Entry(rs.getLong("entry_id"),
                        Type.of(rs.getString("entry_type")), rs.getString("kind"), Direction.of(rs.getString("direction")),
                        Strength.of(rs.getString("strength")), rs.getString("value"), rs.getString("words"),
                        Source.of(rs.getString("source")), Source.of(rs.getString("origin")), rs.getString("source_ref"),
                        rs.getTimestamp("created_at").toInstant()), userId);
    }

    /** The picture's version: a fingerprint of what the scorer and the explanations read from it (N-9). */
    public static String version(List<Entry> entries) {
        List<String> lines = new ArrayList<>();
        for (Entry e : entries) {
            lines.add(String.join("|", e.type().stored(), String.valueOf(e.kind()), e.direction() == null ? "" : e.direction().stored(),
                    e.strength() == null ? "" : e.strength().stored(), String.valueOf(e.value()), e.source().stored()));
        }
        lines.sort(null);
        return digest(String.join("\n", lines)).substring(0, 16);
    }

    // ---- writing --------------------------------------------------------------------------------------------------------------

    /**
     * Writes what the model read from one text source, if the source still holds the words it read: the source's earlier entries (not
     * the student's own, and not a keep card's rulings) give way to these, and the source is recorded as read. False when the source has
     * changed or gone since, so the reading is dropped.
     */
    public boolean write(long userId, Statement statement, Reading reading) {
        Current now = sources(userId).stream()
                .filter(c -> c.source() == statement.source() && c.ref().equals(statement.ref())).findFirst().orElse(null);
        if (now == null || !now.digest().equals(statement.digest())) {
            return false;
        }
        tx.executeWithoutResult(status -> {
            boolean cardRulings = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM student_picture WHERE user_id = ? "
                    + "AND source = ? AND source_ref = ? AND source_digest = ? AND from_card)", Boolean.class, userId,
                    statement.source().stored(), statement.ref(), statement.digest()));
            jdbc.update("DELETE FROM student_picture WHERE user_id = ? AND source = ? AND source_ref = ? AND NOT from_card", userId,
                    statement.source().stored(), statement.ref());
            List<Entry> keep = reading.entries().stream()
                    .filter(e -> !cardRulings || (e.type() != Type.RULES_OUT && e.type() != Type.RULES_IN)).toList();
            insert(userId, keep, statement.source(), statement.ref(), statement.digest());
            markRead(userId, statement.source(), statement.ref(), statement.digest());
        });
        return true;
    }

    /**
     * The careers a keep card said a decision rules out or in (Decision 102(c), N-3), stored when the student pressed Remember, under
     * the item's digest so an edit of its words drops them. Only active careers are kept.
     */
    public void keepCardRulings(long userId, Memory item, List<String> rulesOut, List<String> rulesIn) {
        Set<String> active = new HashSet<>(jdbc.queryForList("SELECT career_id FROM career_records WHERE status = 'active'", String.class));
        String d = memoryDigest(item.kind(), item.content());
        List<Entry> entries = new ArrayList<>();
        for (String id : new LinkedHashSet<>(rulesOut == null ? List.<String>of() : rulesOut)) {
            if (active.contains(id)) {
                entries.add(new Entry(0, Type.RULES_OUT, null, null, null, id, item.content(), Source.MEMORY, null, null, null));
            }
        }
        for (String id : new LinkedHashSet<>(rulesIn == null ? List.<String>of() : rulesIn)) {
            if (active.contains(id) && (rulesOut == null || !rulesOut.contains(id))) {
                entries.add(new Entry(0, Type.RULES_IN, null, null, null, id, item.content(), Source.MEMORY, null, null, null));
            }
        }
        if (entries.isEmpty()) {
            return;
        }
        Timestamp now = Timestamp.from(clock.instant());
        for (Entry e : entries) {
            jdbc.update("INSERT INTO student_picture (user_id, entry_type, value, words, source, source_ref, source_digest, from_card, "
                    + "created_at) VALUES (?, ?, ?, ?, 'memory', ?, ?, true, ?)", userId, e.type().stored(), e.value(),
                    MemoryStore.clean(e.words(), MAX_WORDS), Long.toString(item.id()), d, now);
        }
    }

    /**
     * The student changed a work entry on the Profile screen (item 6B.3): its direction or strength. It becomes theirs, so it stays
     * whatever happens to where it came from. False if it is not one of their work entries.
     */
    public boolean change(long userId, long entryId, Direction direction, Strength strength) {
        return jdbc.update("UPDATE student_picture SET direction = ?, strength = ?, origin = CASE WHEN source = 'you' THEN origin "
                + "ELSE source END, source = 'you', source_digest = NULL WHERE user_id = ? AND entry_id = ? "
                + "AND entry_type IN ('work', 'strand')", direction.stored(), strength.stored(), userId, entryId) > 0;
    }

    /** What came of the student adding a kind of work (Sprint 8E.3). */
    public enum Added {
        ADDED, UNKNOWN_KIND, ALREADY_HAVE
    }

    /**
     * The student adds a kind of work from the list of kinds (Sprint 8E.3), wanted or to avoid, strongly: it is theirs, so its source is
     * {@code you} and it stays whatever happens to anything else. Nothing is typed, so the kind must be one of {@link WorkKinds}; a kind
     * the student already has, in either direction, is refused rather than changed (the entry's own controls change it). The id of the
     * new entry is returned in {@code created}.
     */
    public Added add(long userId, String kind, Direction direction, long[] created) {
        if (kind == null || kinds().indexOf(kind) < 0) {
            return Added.UNKNOWN_KIND;
        }
        // one statement, so that two presses together cannot both add it
        List<Long> id = jdbc.query("INSERT INTO student_picture (user_id, entry_type, kind, direction, strength, source, created_at) "
                + "SELECT ?, 'work', ?, ?, 'strong', 'you', ? WHERE NOT EXISTS (SELECT 1 FROM student_picture "
                + "WHERE user_id = ? AND entry_type = 'work' AND kind = ?) RETURNING entry_id", (rs, i) -> rs.getLong(1), userId, kind,
                direction.stored(), Timestamp.from(clock.instant()), userId, kind);
        if (id.isEmpty()) {
            return Added.ALREADY_HAVE;
        }
        if (created != null && created.length > 0) {
            created[0] = id.get(0);
        }
        return Added.ADDED;
    }

    /** The kinds of work the student has no entry for, in the order of the list of kinds: what the sheet that adds one offers. */
    public List<WorkKinds.Kind> notYetHad(Picture picture) {
        Set<String> had = new HashSet<>();
        picture.work().forEach(e -> had.add(e.kind()));
        return kinds().kinds().stream().filter(k -> !had.contains(k.id())).toList();
    }

    /** The student removed an entry. It does not come back unless the words it came from change. False if it is not theirs. */
    public boolean remove(long userId, long entryId) {
        return jdbc.update("DELETE FROM student_picture WHERE user_id = ? AND entry_id = ? AND entry_type IN ('work', 'strand', 'fact')",
                userId, entryId) > 0;
    }

    private void insert(long userId, List<Entry> entries, Source source, String ref, String sourceDigest) {
        Timestamp now = Timestamp.from(clock.instant());
        for (Entry e : entries) {
            jdbc.update("INSERT INTO student_picture (user_id, entry_type, kind, direction, strength, value, words, source, source_ref, "
                    + "source_digest, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", userId, e.type().stored(), e.kind(),
                    e.direction() == null ? null : e.direction().stored(), e.strength() == null ? null : e.strength().stored(),
                    e.value() == null ? null : MemoryStore.clean(e.value(), MemoryStore.MAX_CONTENT),
                    e.words() == null ? null : MemoryStore.clean(e.words(), MAX_WORDS), source.stored(), ref, sourceDigest, now);
        }
    }

    private void markRead(long userId, Source source, String ref, String sourceDigest) {
        jdbc.update("INSERT INTO picture_sources (user_id, source, source_ref, digest, read_at) VALUES (?, ?, ?, ?, ?) "
                + "ON CONFLICT (user_id, source, source_ref) DO UPDATE SET digest = EXCLUDED.digest, read_at = EXCLUDED.read_at",
                userId, source.stored(), ref, sourceDigest, Timestamp.from(clock.instant()));
    }

    // ---- helpers --------------------------------------------------------------------------------------------------------------

    /** The student's set-aside careers from their picture: those a kept decision rules out (N-3). */
    public Set<String> ruledOut(Picture picture) {
        Set<String> out = new LinkedHashSet<>();
        picture.of(Type.RULES_OUT).forEach(e -> out.add(e.value()));
        return out;
    }

    /** The constraint ids a kept constraint item's words were read as, by item, for the route notes (N-3). */
    public Map<String, List<String>> constraintsByItem(Picture picture) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Entry e : picture.of(Type.CONSTRAINT)) {
            out.computeIfAbsent(e.words() == null ? "" : e.words(), w -> new ArrayList<>()).add(e.value());
        }
        return out;
    }

    /** The student's own words a fact or a ruling came from, cleaned; for a prompt or a screen. */
    public static Optional<String> clean(String words) {
        String text = MemoryStore.clean(words, MAX_WORDS);
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    private static String key(Source source, String ref) {
        return (source == null ? "" : source.stored()) + "\u0000" + ref;
    }

    static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 40);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
