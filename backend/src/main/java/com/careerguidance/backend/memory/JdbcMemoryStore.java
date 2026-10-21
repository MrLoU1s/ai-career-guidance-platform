package com.careerguidance.backend.memory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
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

/**
 * The notes in PostgreSQL's {@code student_memory} (V10). Every statement names the student, so a note can only be read,
 * kept or deleted by its owner; the account's deletion removes them all by cascade (FR-10). Nothing is logged about a note.
 */
@Component
public class JdbcMemoryStore implements MemoryStore {

    private static final String COLUMNS = "memory_id, kind, topic, content, confirmed, created_at, updated_at";

    /** A derived note, written only while the student's switch is on, its text the career's own title. */
    private static final String NOTE_CAREER = """
            INSERT INTO student_memory (user_id, kind, topic, content, confirmed, created_at, updated_at)
            SELECT u.user_id, 'DERIVED', ?, ? || c.title, TRUE, now(), now()
            FROM users u JOIN career_records c ON c.career_id = ?
            WHERE u.user_id = ? AND u.memory_enabled
            ON CONFLICT (user_id, topic) WHERE topic IS NOT NULL
            DO UPDATE SET content = excluded.content, updated_at = excluded.updated_at
            """;

    private static final String FORGET_OLD_CAREERS = """
            DELETE FROM student_memory WHERE user_id = ? AND topic LIKE ? AND memory_id NOT IN (
                SELECT memory_id FROM student_memory WHERE user_id = ? AND topic LIKE ?
                ORDER BY updated_at DESC, memory_id DESC LIMIT ?)
            """;

    private static final String LATEST_CAREER_NOTE = """
            SELECT m.topic, c.title FROM student_memory m
              JOIN career_records c ON c.career_id = substring(m.topic FROM position(':' IN m.topic) + 1)
            WHERE m.user_id = ? AND m.kind = 'DERIVED'
            ORDER BY m.updated_at DESC, m.memory_id DESC LIMIT 1
            """;

    private final JdbcTemplate jdbc;
    private final boolean serverEnabled;

    public JdbcMemoryStore(JdbcTemplate jdbc, AssistantProperties settings) {
        this.jdbc = jdbc;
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
        return jdbc.query("SELECT " + COLUMNS + " FROM student_memory WHERE user_id = ? ORDER BY updated_at DESC, memory_id DESC",
                JdbcMemoryStore::row, userId);
    }

    @Override
    public List<Memory> usable(long userId) {
        if (!enabled(userId)) {
            return List.of();
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM student_memory WHERE user_id = ? AND confirmed "
                + "ORDER BY updated_at DESC, memory_id DESC", JdbcMemoryStore::row, userId);
    }

    @Override
    public List<Memory> usableByIds(long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty() || !enabled(userId)) {
            return List.of();
        }
        Map<Long, Memory> found = jdbc.query("SELECT " + COLUMNS + " FROM student_memory WHERE user_id = ? AND confirmed "
                + "AND memory_id = ANY (?)", JdbcMemoryStore::row, userId, ids.toArray(Long[]::new)).stream()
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
    @Transactional
    public void noteCareer(long userId, Topic topic, String careerId) {
        if (!serverEnabled || careerId == null || careerId.isBlank()) {
            return;
        }
        jdbc.update(NOTE_CAREER, topic.of(careerId), topic.lead(), careerId, userId);
        if (topic == Topic.LOOKED_AT) {
            String pattern = topic.key() + ":%";
            jdbc.update(FORGET_OLD_CAREERS, userId, pattern, userId, pattern, MAX_CAREERS_LOOKED_AT);
        }
    }

    @Override
    @Transactional
    public Optional<Memory> remember(long userId, String words) {
        String text = MemoryStore.clean(words);
        if (text.isEmpty() || !enabled(userId)) {
            return Optional.empty();
        }
        List<Memory> stated = jdbc.query("SELECT " + COLUMNS + " FROM student_memory WHERE user_id = ? AND kind = 'STATED'",
                JdbcMemoryStore::row, userId);
        for (Memory note : stated) {
            if (note.content().equalsIgnoreCase(text)) {
                return Optional.of(note);
            }
        }
        if (stated.size() >= MAX_STATED) {
            return Optional.empty();
        }
        return Optional.of(insert(userId, Memory.Kind.STATED, text, true));
    }

    @Override
    @Transactional
    public int suggest(long userId, List<String> notes) {
        if (!enabled(userId)) {
            return 0;
        }
        Set<String> known = new HashSet<>();
        int pending = 0;
        for (Memory note : list(userId)) {
            known.add(note.content().toLowerCase(Locale.ROOT));
            if (!note.confirmed()) {
                pending++;
            }
        }
        int added = 0;
        for (String suggestion : notes) {
            String text = MemoryStore.clean(suggestion);
            if (text.isEmpty() || pending + added >= MAX_PENDING || !known.add(text.toLowerCase(Locale.ROOT))) {
                continue;
            }
            insert(userId, Memory.Kind.EXTRACTED, text, false);
            added++;
        }
        return added;
    }

    @Override
    public boolean keep(long userId, long memoryId) {
        return jdbc.update("UPDATE student_memory SET confirmed = TRUE, updated_at = now() "
                + "WHERE memory_id = ? AND user_id = ? AND kind = 'EXTRACTED' AND NOT confirmed", memoryId, userId) == 1;
    }

    @Override
    public boolean delete(long userId, long memoryId) {
        return jdbc.update("DELETE FROM student_memory WHERE memory_id = ? AND user_id = ?", memoryId, userId) == 1;
    }

    @Override
    public int clear(long userId) {
        return jdbc.update("DELETE FROM student_memory WHERE user_id = ?", userId);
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

    private Memory insert(long userId, Memory.Kind kind, String content, boolean confirmed) {
        Instant now = Instant.now();
        Long id = jdbc.queryForObject("INSERT INTO student_memory (user_id, kind, content, confirmed, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?) RETURNING memory_id", Long.class, userId, kind.name(), content, confirmed,
                Timestamp.from(now), Timestamp.from(now));
        return new Memory(id, kind, null, content, confirmed, now, now);
    }

    private static Memory row(ResultSet row, int index) throws SQLException {
        return new Memory(row.getLong("memory_id"), Memory.Kind.valueOf(row.getString("kind")), row.getString("topic"),
                row.getString("content"), row.getBoolean("confirmed"), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }
}
