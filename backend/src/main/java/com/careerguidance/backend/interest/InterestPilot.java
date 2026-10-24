package com.careerguidance.backend.interest;

import java.sql.Connection;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.json.JsonMapper;

/**
 * The anonymous rows of the Strathmore pilot (Decision 89(d), (i)). A row holds a random key, the Monday of the week it was collected,
 * the instrument, the 30 item answers and the task-card answers by card identifier, and nothing else: no user, no exact time and no
 * career tick. The week, not the time, so that a row cannot be matched to an {@code interest_results.taken_at}. It is written only
 * when the server setting is on and the student ticked the box; a row is linked to nobody, so it cannot be withdrawn, which the box
 * says. Nothing here logs a row, and no screen shows one: the researcher reads them with the aggregate export in {@code scripts/}.
 */
public class InterestPilot {

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final JsonMapper json;
    private final boolean enabled;

    public InterestPilot(JdbcTemplate jdbc, Clock clock, JsonMapper json, boolean enabled) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.json = json;
        this.enabled = enabled;
    }

    /** Whether the end of the check offers the box at all (the server's setting). */
    public boolean enabled() {
        return enabled;
    }

    /** The Monday of the week of {@code day}, in UTC: the only date a row carries. */
    static LocalDate weekOf(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /**
     * Adds one row, if the setting is on. The caller has checked that the student ticked the box. The task-card answers are
     * written in card-identifier order, so a row does not keep the order the student answered in.
     */
    public void add(String instrument, int[] itemAnswers, Map<String, Integer> cardAnswers) {
        if (!enabled) {
            return;
        }
        LocalDate week = weekOf(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
        Short[] items = new Short[itemAnswers.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = (short) itemAnswers[i];
        }
        String cards = json.writeValueAsString(new TreeMap<>(cardAnswers));
        jdbc.execute((Connection connection) -> {
            try (var statement = connection.prepareStatement("INSERT INTO interest_pilot_responses (response_id, collected_week, "
                    + "instrument, item_answers, card_answers) VALUES (?, ?, ?, ?, ?::jsonb)")) {
                statement.setObject(1, UUID.randomUUID());
                statement.setObject(2, week);
                statement.setString(3, instrument);
                statement.setArray(4, connection.createArrayOf("smallint", items));
                statement.setString(5, cards);
                statement.executeUpdate();
            }
            return null;
        });
    }
}
