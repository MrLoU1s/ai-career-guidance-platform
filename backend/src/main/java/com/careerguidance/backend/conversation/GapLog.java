package com.careerguidance.backend.conversation;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The gap log (design record item X3): a count, for each day, kind, topic and knowledge-base version, of the questions the knowledge base
 * did not cover and the answers a student marked "Not helpful". It holds no user and no student text, so it is not personal data and
 * a row cannot be matched to a conversation; it tells Muiyuro what to add to the knowledge base next. Nothing here logs anything.
 */
@Component
public class GapLog {

    public enum Kind { NOT_COVERED, UNHELPFUL }

    /** The topic of a gap that has no category to name. */
    public static final String NONE = "none";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public GapLog(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Adds one to the day's count, in the caller's transaction if there is one. */
    public void add(Kind kind, String topic, String kbVersion) {
        change(kind, topic, kbVersion, 1);
    }

    /** Takes one off again (a student changed a "Not helpful" back); never below zero. */
    public void remove(Kind kind, String topic, String kbVersion) {
        change(kind, topic, kbVersion, -1);
    }

    private void change(Kind kind, String topic, String kbVersion, int by) {
        LocalDate day = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, count) VALUES (?, ?, ?, ?, GREATEST(?, 0)) "
                + "ON CONFLICT (day, kind, topic, kb_version) DO UPDATE SET count = GREATEST(gap_log.count + ?, 0)",
                Date.valueOf(day), kind.name(), topic == null || topic.isBlank() ? NONE : abbreviated(topic),
                kbVersion == null ? "unknown" : kbVersion, by, by);
    }

    private static String abbreviated(String topic) {
        return topic.length() <= 60 ? topic : topic.substring(0, 60);
    }
}
