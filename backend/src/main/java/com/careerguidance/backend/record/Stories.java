package com.careerguidance.backend.record;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.memory.MemoryStore;

/**
 * The stories the student kept, and where each stands (Sprint 8E.4; second-redesign-plan.md): to file, in their record, or for
 * interviews only. A story is a kept memory item of kind STORY (Decision 99(f)); its state and the day it last changed are two columns
 * of that row (V29). "To file" offers the stories still to file for 30 days from the day they last changed; after that a story stays
 * under "All" and is no longer offered to file. Every method acts for the one student the caller names from the token, on that student's
 * own rows only: another student's story is not found. With memory off nothing is listed (the stories are memory).
 */
public class Stories {

    /** A story still to file is offered in "To file" for this long after it last changed. */
    public static final Duration TO_FILE_FOR = Duration.ofDays(30);

    /** The three states, as stored. */
    public enum State {
        TO_FILE("to-file"), IN_RECORD("in-record"), INTERVIEWS("interviews");

        private final String stored;

        State(String stored) {
            this.stored = stored;
        }

        public String stored() {
            return stored;
        }

        /** The state a request named, or empty for anything else. */
        public static Optional<State> of(String value) {
            return Arrays.stream(values()).filter(s -> s.stored.equals(value)).findFirst();
        }
    }

    /**
     * Where a story came from: the practice or the conversation whose number its evidence names, with what the page needs to say it
     * (a practice's career and job description; the start of a conversation); {@code other} for a story with no such source or whose
     * source has since been deleted.
     */
    public record Origin(String type, Long id, String title, Instant at) {
    }

    /** One story: its words, its state, the day the state last changed, and where it came from. */
    public record Story(long id, String text, String state, Instant changedAt, Origin origin) {
    }

    /** The stories to show: those still to file (and recent enough), and every one. Newest first in both. */
    /**
     * @param memoryOn false when the student's memory is switched off: stories are kept items of memory (Decision 93), so there are
     *        none to show, and the page says why and where memory is switched on (Decision 138, rule 5)
     */
    public record Shelf(List<Story> toFile, List<Story> all, boolean memoryOn) {

        public Shelf(List<Story> toFile, List<Story> all) {
            this(toFile, all, true);
        }
    }

    private final JdbcTemplate jdbc;
    private final MemoryStore memory;
    private final Clock clock;

    public Stories(JdbcTemplate jdbc, MemoryStore memory, Clock clock) {
        this.jdbc = jdbc;
        this.memory = memory;
        this.clock = clock;
    }

    /** The caller's kept stories, to file and all. */
    public Shelf shelf(long userId) {
        if (!memory.enabled(userId)) {
            return new Shelf(List.of(), List.of(), false);
        }
        List<Object[]> rows = new ArrayList<>();
        jdbc.query("SELECT fact_id, content, evidence, COALESCE(story_state, 'to-file') AS state, "
                + "COALESCE(story_state_at, created_at) AS changed FROM student_facts WHERE user_id = ? AND kind = 'STORY' "
                + "AND status = 'KEPT' ORDER BY COALESCE(story_state_at, created_at) DESC, fact_id DESC", rs -> {
                    rows.add(new Object[] {rs.getLong("fact_id"), rs.getString("content"), rs.getString("evidence"),
                            rs.getString("state"), rs.getTimestamp("changed").toInstant()});
                }, userId);
        Map<String, Origin> origins = origins(userId, rows.stream().map(r -> (String) r[2]).toList());
        List<Story> all = rows.stream().map(r -> new Story((Long) r[0], (String) r[1], (String) r[3], (Instant) r[4],
                origins.getOrDefault((String) r[2], new Origin("other", null, null, null)))).toList();
        Instant since = clock.instant().minus(TO_FILE_FOR);
        List<Story> toFile = all.stream().filter(s -> State.TO_FILE.stored().equals(s.state()) && !s.changedAt().isBefore(since)).toList();
        return new Shelf(toFile, all);
    }

    /** Changes the state of one of the caller's stories. False if it is not theirs (or not a kept story). */
    public boolean setState(long userId, long storyId, State state) {
        return jdbc.update("UPDATE student_facts SET story_state = ?, story_state_at = ? WHERE user_id = ? AND fact_id = ? "
                + "AND kind = 'STORY' AND status = 'KEPT'", state.stored(), Timestamp.from(clock.instant()), userId, storyId) > 0;
    }

    /** Changes every story still in "To file" (those the page shows) to {@code state}; returns how many changed. */
    public int setAllToFile(long userId, State state) {
        List<Long> ids = shelf(userId).toFile().stream().map(Story::id).toList();
        if (ids.isEmpty()) {
            return 0;
        }
        Timestamp now = Timestamp.from(clock.instant());
        int changed = 0;
        for (long id : ids) {
            changed += jdbc.update("UPDATE student_facts SET story_state = ?, story_state_at = ? WHERE user_id = ? AND fact_id = ? "
                    + "AND kind = 'STORY' AND status = 'KEPT'", state.stored(), now, userId, id);
        }
        return changed;
    }

    /** Deletes one of the caller's stories. False if it is not theirs. */
    public boolean delete(long userId, long storyId) {
        return jdbc.update("DELETE FROM student_facts WHERE user_id = ? AND fact_id = ? AND kind = 'STORY'", userId, storyId) > 0;
    }

    // ---- where a story came from -----------------------------------------------------------------------------------------------

    /** The origins of the evidence strings given, looked up only among the caller's own sessions and conversations. */
    private Map<String, Origin> origins(long userId, List<String> evidences) {
        Map<String, Origin> out = new HashMap<>();
        List<Long> sessions = new ArrayList<>();
        List<Long> conversations = new ArrayList<>();
        for (String evidence : evidences) {
            if (evidence == null) {
                continue;
            }
            Long session = idAfter(evidence, "interview-session:");
            Long conversation = idAfter(evidence, "conversation:");
            if (session != null) {
                sessions.add(session);
            } else if (conversation != null) {
                conversations.add(conversation);
            }
        }
        if (!sessions.isEmpty()) {
            jdbc.query(con -> {
                var statement = con.prepareStatement("SELECT s.interview_session_id, c.title, s.job_title, s.created_at FROM interview_sessions s "
                        + "JOIN career_records c ON c.career_id = s.career_id WHERE s.user_id = ? AND s.interview_session_id = ANY (?)");
                statement.setLong(1, userId);
                statement.setArray(2, con.createArrayOf("bigint", sessions.toArray(Long[]::new)));
                return statement;
            }, rs -> {
                String job = rs.getString("job_title");
                String title = rs.getString("title") + (job == null || job.isBlank() ? "" : " · " + job);
                out.put("interview-session:" + rs.getLong(1), new Origin("practice", rs.getLong(1), title, rs.getTimestamp("created_at").toInstant()));
            });
        }
        if (!conversations.isEmpty()) {
            jdbc.query(con -> {
                var statement = con.prepareStatement("SELECT conversation_id, started_at FROM conversations WHERE user_id = ? "
                        + "AND conversation_id = ANY (?)");
                statement.setLong(1, userId);
                statement.setArray(2, con.createArrayOf("bigint", conversations.toArray(Long[]::new)));
                return statement;
            }, rs -> {
                out.put("conversation:" + rs.getLong(1), new Origin("conversation", rs.getLong(1), null, rs.getTimestamp("started_at").toInstant()));
            });
        }
        return out;
    }

    private static Long idAfter(String evidence, String prefix) {
        if (!evidence.startsWith(prefix)) {
            return null;
        }
        try {
            return Long.parseLong(evidence.substring(prefix.length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
