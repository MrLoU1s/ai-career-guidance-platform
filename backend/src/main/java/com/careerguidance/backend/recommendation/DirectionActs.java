package com.careerguidance.backend.recommendation;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.GapLog;
import com.careerguidance.backend.memory.DirectionTitle;

/**
 * What a student does with a career outside the catalogue (Decision 150): coaches a CV for it, practises an interview for it, aims a CV
 * version at it or types its title under "Something else". Two uses, both read from or written for the student's own acts:
 *
 * <ul>
 * <li>{@link #actedOn}: the directions the student acted on, newest first, read from their own runs, sessions and CV versions, so the
 * next directions and the assistant build on them instead of repeating them;
 * <li>{@link #record}: one added to the gap log's {@code DIRECTION} kind for the title (design record X3), the catalogue's growth list.
 * The row holds the day, the kind, the normalised title and the careers dataset's version, and a count: never the student.
 * </ul>
 */
public class DirectionActs {

    private final JdbcTemplate jdbc;
    private final GapLog gaps;

    public DirectionActs(JdbcTemplate jdbc, GapLog gaps) {
        this.jdbc = jdbc;
        this.gaps = gaps;
    }

    /**
     * Adds one to today's count of acts on this direction. The title is normalised, so "Data-ethics Specialist" and "data ethics
     * specialist" are one topic; a title that normalises to nothing is not counted. Called after the act is stored, in the act's own
     * transaction when it has one, and never fails the act: a count that cannot be written is only a missed count.
     */
    public void record(String title) {
        String key = key(title);
        if (key.isEmpty()) {
            return;
        }
        try {
            gaps.add(GapLog.Kind.DIRECTION, key, catalogueVersion());
        } catch (RuntimeException e) {
            // the student's act stands; the growth list loses one count
        }
    }

    /** The directions the caller acted on, by the title they were written under, newest act first, each once, at most {@code limit}. */
    public List<String> actedOn(long userId, int limit) {
        return jdbc.queryForList("""
                SELECT title FROM (
                  SELECT title, max(at) AS at FROM (
                    SELECT target_title AS title, created_at AS at FROM coaching_runs
                      WHERE user_id = ? AND target_kind = 'direction' AND target_title IS NOT NULL
                    UNION ALL
                    SELECT target_title, created_at FROM interview_sessions
                      WHERE user_id = ? AND target_kind = 'direction' AND target_title IS NOT NULL
                    UNION ALL
                    SELECT p.title, v.updated_at FROM cv_versions v
                      JOIN direction_profiles p ON v.target = 'direction:' || p.direction_profile_id
                      WHERE v.user_id = ?
                  ) acts GROUP BY title
                ) latest ORDER BY at DESC, title LIMIT ?""", String.class, userId, userId, userId, limit);
    }

    private String catalogueVersion() {
        List<String> versions = jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class);
        return versions.size() == 1 ? versions.get(0) : null;
    }

    /** The title's key: lower case, accents dropped, every run of other characters one space (the same as a direction profile's). */
    public static String key(String title) {
        return DirectionTitle.key(title);
    }
}
