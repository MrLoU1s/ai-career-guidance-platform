package com.careerguidance.backend.memory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.assistant.AssistantProperties;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The items in PostgreSQL's {@code student_facts} (V16; v2 plan 6.9). Every statement names the student, so an item can only be
 * read, kept, changed or deleted by its owner; the account's deletion removes them all, embeddings included, by cascade (FR-10).
 * Nothing is logged about an item. After a write that changes an item's text, the background embedder is asked to run
 * ({@link MemoryEmbeddings}).
 */
@Component
public class JdbcMemoryStore implements MemoryStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String COLUMNS = "fact_id, kind, content, source, evidence, topic, status, proposal, replaces, "
            + "created_at, updated_at";

    /** An event, written only while the student's switch is on, its text the career's own title. */
    private static final String NOTE_CAREER = """
            INSERT INTO student_facts (user_id, kind, content, source, evidence, topic, status, created_at, updated_at)
            SELECT u.user_id, 'PROGRESS', ? || c.title, 'EVENT', ?, ?, 'KEPT', now(), now()
            FROM users u JOIN career_records c ON c.career_id = ?
            WHERE u.user_id = ? AND u.memory_enabled
            ON CONFLICT (user_id, topic) WHERE topic IS NOT NULL
            DO UPDATE SET content = excluded.content, evidence = COALESCE(excluded.evidence, student_facts.evidence),
                updated_at = excluded.updated_at,
                embedding = CASE WHEN student_facts.content = excluded.content THEN student_facts.embedding END
            """;

    private static final String NOTE_PROGRESS = """
            INSERT INTO student_facts (user_id, kind, content, source, evidence, topic, status, created_at, updated_at)
            SELECT u.user_id, 'PROGRESS', ?, 'EVENT', ?, ?, 'KEPT', now(), now()
            FROM users u JOIN career_records c ON c.career_id = ?
            WHERE u.user_id = ? AND u.memory_enabled
            ON CONFLICT (user_id, topic) WHERE topic IS NOT NULL
            DO UPDATE SET content = excluded.content, evidence = COALESCE(excluded.evidence, student_facts.evidence),
                updated_at = excluded.updated_at,
                embedding = CASE WHEN student_facts.content = excluded.content THEN student_facts.embedding END
            """;

    private static final String FORGET_OLD_CAREERS = """
            DELETE FROM student_facts WHERE user_id = ? AND topic LIKE ? AND fact_id NOT IN (
                SELECT fact_id FROM student_facts WHERE user_id = ? AND topic LIKE ?
                ORDER BY updated_at DESC, fact_id DESC LIMIT ?)
            """;

    private static final String LATEST_CAREER_NOTE = """
            SELECT f.topic, c.title FROM student_facts f
              JOIN career_records c ON c.career_id = substring(f.topic FROM position(':' IN f.topic) + 1)
            WHERE f.user_id = ? AND f.source = 'EVENT' AND f.kind = 'PROGRESS' AND f.status = 'KEPT'
            ORDER BY f.updated_at DESC, f.fact_id DESC LIMIT 1
            """;

    private final JdbcTemplate jdbc;
    private final MemoryEmbeddings embeddings;
    private final boolean serverEnabled;

    public JdbcMemoryStore(JdbcTemplate jdbc, MemoryEmbeddings embeddings, AssistantProperties settings) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
        this.serverEnabled = settings.memory().enabled();
    }

    @Override
    public boolean enabled(long userId) {
        return serverEnabled && switchedOn(userId);
    }

    @Override
    public boolean switchedOn(long userId) {
        List<Boolean> on = jdbc.queryForList("SELECT memory_enabled FROM users WHERE user_id = ?", Boolean.class, userId);
        return !on.isEmpty() && Boolean.TRUE.equals(on.get(0));
    }

    @Override
    @Transactional
    public void setEnabled(long userId, boolean on) {
        jdbc.update("UPDATE users SET memory_enabled = ? WHERE user_id = ?", on, userId);
        if (!on) {
            clear(userId);
        }
    }

    @Override
    public List<Memory> list(long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM student_facts WHERE user_id = ? ORDER BY updated_at DESC, fact_id DESC",
                JdbcMemoryStore::row, userId);
    }

    @Override
    public Optional<Memory> find(long userId, long itemId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM student_facts WHERE fact_id = ? AND user_id = ?", JdbcMemoryStore::row,
                itemId, userId).stream().findFirst();
    }

    @Override
    public List<Memory> usable(long userId) {
        if (!enabled(userId)) {
            return List.of();
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM student_facts WHERE user_id = ? AND status = 'KEPT' "
                + "ORDER BY updated_at DESC, fact_id DESC", JdbcMemoryStore::row, userId);
    }

    @Override
    public List<Memory> usableByIds(long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty() || !enabled(userId)) {
            return List.of();
        }
        Map<Long, Memory> found = jdbc.query("SELECT " + COLUMNS + " FROM student_facts WHERE user_id = ? AND status = 'KEPT' "
                + "AND fact_id = ANY (?)", JdbcMemoryStore::row, userId, ids.toArray(Long[]::new)).stream()
                .collect(Collectors.toMap(Memory::id, Function.identity()));
        List<Memory> ordered = new ArrayList<>();
        for (Long id : ids) {
            if (found.containsKey(id)) {
                ordered.add(found.get(id));
            }
        }
        return ordered;
    }

    @Override
    public List<Memory> nearest(long userId, float[] vector, int limit, Collection<Long> excluded) {
        if (vector == null || limit <= 0 || !enabled(userId)) {
            return List.of();
        }
        Long[] skip = excluded == null ? new Long[0] : excluded.toArray(Long[]::new);
        return jdbc.query("SELECT " + COLUMNS + " FROM student_facts WHERE user_id = ? AND status = 'KEPT' "
                + "AND embedding IS NOT NULL AND NOT (fact_id = ANY (?)) ORDER BY embedding <=> CAST(? AS vector), fact_id DESC "
                + "LIMIT ?", JdbcMemoryStore::row, userId, skip, KnowledgeBaseImporter.vectorLiteral(vector), limit);
    }

    @Override
    @Transactional
    public void noteCareer(long userId, Topic topic, String careerId, String evidence) {
        if (!serverEnabled || careerId == null || careerId.isBlank()) {
            return;
        }
        if (jdbc.update(NOTE_CAREER, topic.lead(), evidence, topic.of(careerId), careerId, userId) == 0) {
            return;
        }
        if (topic == Topic.LOOKED_AT) {
            String pattern = topic.key() + ":%";
            jdbc.update(FORGET_OLD_CAREERS, userId, pattern, userId, pattern, MAX_CAREERS_LOOKED_AT);
        }
        embeddings.soon();
    }

    @Override
    public void noteProgress(long userId, Topic topic, String careerId, String content, String evidence) {
        String text = MemoryStore.clean(content);
        if (!serverEnabled || careerId == null || careerId.isBlank() || text.isEmpty()) {
            return;
        }
        if (jdbc.update(NOTE_PROGRESS, text, evidence, topic.of(careerId), careerId, userId) > 0) {
            embeddings.soon();
        }
    }

    @Override
    @Transactional
    public Optional<Memory> remember(long userId, Memory.Kind kind, String words) {
        String text = MemoryStore.clean(words);
        if (text.isEmpty() || !enabled(userId)) {
            return Optional.empty();
        }
        Memory.Kind as = kind == null ? Memory.Kind.NOTE : kind;
        List<Memory> stated = jdbc.query("SELECT " + COLUMNS + " FROM student_facts WHERE user_id = ? AND source = 'STATED' "
                + "AND status = 'KEPT'", JdbcMemoryStore::row, userId);
        for (Memory item : stated) {
            if (item.content().equalsIgnoreCase(text)) {
                return Optional.of(item);
            }
        }
        if (stated.size() >= MAX_STATED || count(userId) >= MAX_ITEMS) {
            return Optional.empty();
        }
        Memory kept = insert(userId, as, text, Memory.Source.STATED, null, Memory.Status.KEPT, null, null);
        embeddings.soon();
        return Optional.of(kept);
    }

    @Override
    @Transactional
    public int suggest(long userId, List<Suggestion> suggestions, String evidence) {
        if (!enabled(userId) || suggestions == null || suggestions.isEmpty()) {
            return 0;
        }
        List<Memory> all = list(userId);
        Set<String> known = new HashSet<>();
        Set<Long> targeted = new HashSet<>();
        Map<Long, Memory> keptById = new java.util.HashMap<>();
        int pending = 0;
        for (Memory item : all) {
            known.add(item.content().toLowerCase(Locale.ROOT));
            if (item.pending()) {
                pending++;
                if (item.replaces() != null) {
                    targeted.add(item.replaces());
                }
            } else if (item.usable() && item.source() != Memory.Source.EVENT) {
                keptById.put(item.id(), item);
            }
        }
        int total = all.size();
        int added = 0;
        for (Suggestion suggestion : suggestions) {
            if (suggestion == null || suggestion.proposal() == null || pending + added >= MAX_PENDING || total + added >= MAX_ITEMS) {
                continue;
            }
            String text = MemoryStore.clean(suggestion.content());
            if (text.isEmpty() || !known.add(text.toLowerCase(Locale.ROOT))) {
                continue;
            }
            Memory.Kind kind = suggestion.kind();
            Long target = null;
            if (suggestion.proposal() != Memory.Proposal.ADD) {
                // an update or a retirement may name only the student's own kept item, and only one proposal at a time
                Memory changed = suggestion.target() == null ? null : keptById.get(suggestion.target());
                if (changed == null || !targeted.add(changed.id())) {
                    continue;
                }
                target = changed.id();
                kind = changed.kind();
            }
            if (kind == null) {
                continue;
            }
            insert(userId, kind, text, Memory.Source.INFERRED, evidence, Memory.Status.PENDING, suggestion.proposal(), target);
            added++;
        }
        if (added > 0) {
            embeddings.soon();
        }
        return added;
    }

    @Override
    @Transactional
    public int keepInterests(long userId, List<KeptInterest> facets, String evidence, boolean replacing) {
        if (!enabled(userId) || facets == null) {
            return 0;
        }
        Set<String> wanted = new HashSet<>();
        for (KeptInterest facet : facets) {
            if (facet != null) {
                wanted.add(MemoryStore.clean(facet.content()).toLowerCase(Locale.ROOT));
            }
        }
        List<Memory> all = list(userId);
        Set<String> kept = new HashSet<>();
        for (Memory item : all) {
            if (!item.usable()) {
                continue;
            }
            if (replacing && item.kind() == Memory.Kind.INTEREST && evidence.equals(item.evidence())
                    && !wanted.contains(item.content().toLowerCase(Locale.ROOT))) {
                retire(userId, item.id());
            } else {
                kept.add(item.content().toLowerCase(Locale.ROOT));
            }
        }
        int total = all.size();
        int added = 0;
        for (KeptInterest facet : facets) {
            String text = facet == null ? "" : MemoryStore.clean(facet.content());
            if (text.isEmpty() || total + added >= MAX_ITEMS || !kept.add(text.toLowerCase(Locale.ROOT))) {
                continue;
            }
            insert(userId, Memory.Kind.INTEREST, text, facet.edited() ? Memory.Source.STATED : Memory.Source.INFERRED, evidence,
                    Memory.Status.KEPT, null, null);
            added++;
        }
        if (added > 0) {
            embeddings.soon();
        }
        return added;
    }

    @Override
    @Transactional
    public boolean markNoLongerCurrent(long userId, long itemId) {
        boolean kept = find(userId, itemId).filter((item) -> item.status() == Memory.Status.KEPT).isPresent();
        if (kept) {
            retire(userId, itemId);
        }
        return kept;
    }

    @Override
    @Transactional
    public boolean keep(long userId, long itemId) {
        Memory item = find(userId, itemId).filter(Memory::pending).orElse(null);
        if (item == null) {
            return false;
        }
        switch (item.proposal()) {
            case ADD -> jdbc.update("UPDATE student_facts SET status = 'KEPT', proposal = NULL, updated_at = now() "
                    + "WHERE fact_id = ? AND user_id = ?", itemId, userId);
            case UPDATE -> {
                // kept first, so retiring the old item does not take this proposal with the others about it
                jdbc.update("UPDATE student_facts SET status = 'KEPT', proposal = NULL, replaces = NULL, updated_at = now() "
                        + "WHERE fact_id = ? AND user_id = ?", itemId, userId);
                retire(userId, item.replaces());
            }
            case RETIRE -> {
                jdbc.update("DELETE FROM student_facts WHERE fact_id = ? AND user_id = ?", itemId, userId);
                retire(userId, item.replaces());
            }
        }
        return true;
    }

    /** A kept item becomes no longer current; any other pending proposal about it goes. The greeting may name it, so it goes. */
    private void retire(long userId, Long itemId) {
        if (itemId == null) {
            return;
        }
        jdbc.update("UPDATE student_facts SET status = 'RETIRED', updated_at = now() WHERE fact_id = ? AND user_id = ? "
                + "AND status = 'KEPT'", itemId, userId);
        jdbc.update("DELETE FROM student_facts WHERE user_id = ? AND replaces = ? AND status = 'PENDING'", userId, itemId);
        forgetWelcome(userId);
    }

    @Override
    @Transactional
    public boolean edit(long userId, long itemId, String words) {
        String text = MemoryStore.clean(words);
        Memory item = find(userId, itemId).orElse(null);
        if (text.isEmpty() || item == null || item.status() == Memory.Status.RETIRED) {
            return false;
        }
        if (text.equals(item.content())) {
            return true;
        }
        if (item.pending()) {
            jdbc.update("UPDATE student_facts SET content = ?, embedding = NULL, updated_at = now() WHERE fact_id = ? "
                    + "AND user_id = ?", text, itemId, userId);
        } else {
            // the student's words now: an event's topic goes, so the next event does not write over them
            jdbc.update("UPDATE student_facts SET content = ?, source = 'STATED', topic = NULL, embedding = NULL, "
                    + "updated_at = now() WHERE fact_id = ? AND user_id = ?", text, itemId, userId);
            forgetWelcome(userId);
        }
        embeddings.soon();
        return true;
    }

    @Override
    @Transactional
    public boolean delete(long userId, long itemId) {
        boolean deleted = jdbc.update("DELETE FROM student_facts WHERE fact_id = ? AND user_id = ?", itemId, userId) == 1;
        if (deleted) {
            forgetWelcome(userId);
        }
        return deleted;
    }

    @Override
    @Transactional
    public boolean markCareer(long userId, String careerId, CareerMark mark) {
        if (!enabled(userId) || careerId == null || careerId.isBlank()) {
            return false;
        }
        List<String> titles = jdbc.queryForList("SELECT title FROM career_records WHERE career_id = ? AND status = 'active'",
                String.class, careerId);
        if (titles.isEmpty()) {
            return false;
        }
        // Repeated clicks arrive as concurrent requests (ledger V-31): two deletes saw nothing and both inserts hit the
        // topic's unique index. The student's own row serialises their marks; the insert below still tolerates a repeat.
        jdbc.queryForList("SELECT user_id FROM users WHERE user_id = ? FOR UPDATE", Long.class, userId);
        jdbc.update("DELETE FROM student_facts WHERE user_id = ? AND topic IN (?, ?)", userId,
                CareerMark.INTERESTED.of(careerId), CareerMark.NOT_FOR_ME.of(careerId));
        if (mark == null) {
            forgetWelcome(userId);
            return true;
        }
        if (count(userId) >= MAX_ITEMS) {
            return false;
        }
        Instant now = Instant.now();
        jdbc.update("INSERT INTO student_facts (user_id, kind, content, source, evidence, topic, status, created_at, updated_at) "
                + "VALUES (?, 'DECISION', ?, 'EVENT', 'recommendations', ?, 'KEPT', ?, ?) "
                + "ON CONFLICT (user_id, topic) WHERE topic IS NOT NULL DO UPDATE SET content = EXCLUDED.content, "
                + "updated_at = EXCLUDED.updated_at", userId,
                MemoryStore.clean(mark.lead() + titles.get(0)), mark.of(careerId), Timestamp.from(now), Timestamp.from(now));
        forgetWelcome(userId);
        embeddings.soon();
        return true;
    }

    @Override
    @Transactional
    public boolean markDirection(long userId, String title, CareerMark mark) {
        String clean = MemoryStore.clean(title, 60);
        if (!enabled(userId) || DirectionTitle.key(clean).isEmpty()) {
            return false;
        }
        // as markCareer: the student's own row serialises their marks, and a mark replaces the other mark on the same direction
        jdbc.queryForList("SELECT user_id FROM users WHERE user_id = ? FOR UPDATE", Long.class, userId);
        jdbc.update("DELETE FROM student_facts WHERE user_id = ? AND topic IN (?, ?)", userId,
                CareerMark.INTERESTED.ofDirection(clean), CareerMark.NOT_FOR_ME.ofDirection(clean));
        if (mark == null) {
            forgetWelcome(userId);
            return true;
        }
        if (count(userId) >= MAX_ITEMS) {
            return false;
        }
        Instant now = Instant.now();
        jdbc.update("INSERT INTO student_facts (user_id, kind, content, source, evidence, topic, status, created_at, updated_at) "
                + "VALUES (?, 'DECISION', ?, 'EVENT', 'recommendations', ?, 'KEPT', ?, ?) "
                + "ON CONFLICT (user_id, topic) WHERE topic IS NOT NULL DO UPDATE SET content = EXCLUDED.content, "
                + "updated_at = EXCLUDED.updated_at", userId, MemoryStore.clean(mark.lead() + clean), mark.ofDirection(clean),
                Timestamp.from(now), Timestamp.from(now));
        forgetWelcome(userId);
        embeddings.soon();
        return true;
    }

    @Override
    @Transactional
    public int clear(long userId) {
        int deleted = jdbc.update("DELETE FROM student_facts WHERE user_id = ?", userId);
        forgetWelcome(userId);
        jdbc.update("UPDATE conversations SET recap = NULL WHERE user_id = ? AND recap IS NOT NULL", userId);
        return deleted;
    }

    @Override
    public Optional<CareerNote> latestCareerNote(long userId) {
        if (!enabled(userId)) {
            return Optional.empty();
        }
        List<String[]> found = jdbc.query(LATEST_CAREER_NOTE,
                (row, i) -> new String[] {row.getString("topic"), row.getString("title")}, userId);
        return found.stream().findFirst()
                .flatMap(note -> Topic.from(note[0]).map(topic -> new CareerNote(topic, note[1])));
    }

    @Override
    public Optional<Welcome> welcome(long userId) {
        if (!enabled(userId)) {
            return Optional.empty();
        }
        return jdbc.query("SELECT greeting, follow_ups::text AS follow_ups FROM student_welcome WHERE user_id = ?",
                (row, i) -> new Welcome(row.getString("greeting"), followUps(row.getString("follow_ups"))), userId).stream()
                .findFirst();
    }

    @Override
    @Transactional
    public void writeWelcome(long userId, long conversationId, Welcome welcome) {
        if (welcome == null || welcome.greeting() == null || welcome.greeting().isBlank() || !enabled(userId)) {
            return;
        }
        jdbc.update("""
                INSERT INTO student_welcome (user_id, greeting, follow_ups, conversation_id, written_at)
                SELECT ?, ?, CAST(? AS jsonb), c.conversation_id, now() FROM conversations c
                WHERE c.conversation_id = ? AND c.user_id = ?
                ON CONFLICT (user_id) DO UPDATE SET greeting = excluded.greeting, follow_ups = excluded.follow_ups,
                    conversation_id = excluded.conversation_id, written_at = excluded.written_at
                """, userId, welcome.greeting(), JSON.writeValueAsString(welcome.followUps() == null ? List.of() : welcome.followUps()),
                conversationId, userId);
    }

    @Override
    public Optional<Recap> latestRecap(long userId, long excluded) {
        if (!enabled(userId)) {
            return Optional.empty();
        }
        return jdbc.query("SELECT conversation_id, recap, started_at FROM conversations WHERE user_id = ? AND conversation_id <> ? "
                + "AND recap IS NOT NULL ORDER BY digested_through DESC NULLS LAST, conversation_id DESC LIMIT 1",
                JdbcMemoryStore::recapRow, userId, excluded).stream().findFirst();
    }

    @Override
    public Optional<Recap> recap(long userId, long conversationId) {
        if (!enabled(userId)) {
            return Optional.empty();
        }
        return jdbc.query("SELECT conversation_id, recap, started_at FROM conversations WHERE user_id = ? AND conversation_id = ? "
                + "AND recap IS NOT NULL", JdbcMemoryStore::recapRow, userId, conversationId).stream().findFirst();
    }

    @Override
    public void saveDigest(long userId, long conversationId, String recap, long through) {
        if (!enabled(userId)) {
            return;
        }
        jdbc.update("UPDATE conversations SET recap = COALESCE(?, recap), digested_through = ? WHERE conversation_id = ? "
                + "AND user_id = ?", recap, through, conversationId, userId);
    }

    private static Recap recapRow(ResultSet row, int index) throws SQLException {
        return new Recap(row.getLong("conversation_id"), row.getString("recap"), row.getTimestamp("started_at").toInstant());
    }

    private void forgetWelcome(long userId) {
        jdbc.update("DELETE FROM student_welcome WHERE user_id = ?", userId);
    }

    private int count(long userId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE user_id = ?", Integer.class, userId);
        return n == null ? 0 : n;
    }

    private Memory insert(long userId, Memory.Kind kind, String content, Memory.Source source, String evidence,
            Memory.Status status, Memory.Proposal proposal, Long replaces) {
        Instant now = Instant.now();
        Long id = jdbc.queryForObject("INSERT INTO student_facts (user_id, kind, content, source, evidence, status, proposal, "
                + "replaces, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING fact_id", Long.class, userId,
                kind.name(), content, source.name(), evidence, status.name(), proposal == null ? null : proposal.name(), replaces,
                Timestamp.from(now), Timestamp.from(now));
        return new Memory(id, kind, content, source, evidence, null, status, proposal, replaces, now, now);
    }

    private static List<String> followUps(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static Memory row(ResultSet row, int index) throws SQLException {
        String proposal = row.getString("proposal");
        Long replaces = row.getObject("replaces", Long.class);
        return new Memory(row.getLong("fact_id"), Memory.Kind.valueOf(row.getString("kind")), row.getString("content"),
                Memory.Source.valueOf(row.getString("source")), row.getString("evidence"), row.getString("topic"),
                Memory.Status.valueOf(row.getString("status")), proposal == null ? null : Memory.Proposal.valueOf(proposal),
                replaces, row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }
}
