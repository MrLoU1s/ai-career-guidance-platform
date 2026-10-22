package com.careerguidance.backend.interest;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The stored result of the interest check (Decision 83(c)): one row for a student, the latest only, holding six scores, the
 * instrument and its scale, and when it was taken, and never the answer to any item. Every call acts for one student, named by the
 * caller from the token's subject, and for no other. Nothing here is logged, and nothing built from this table is given to the
 * language model.
 */
public class InterestResults {

    /** @param scores the six sums, 0 to 20, in the order of {@link InterestType#values()} */
    public record Result(int[] scores, String instrument, String scale, Instant takenAt) {

        public Result {
            scores = scores.clone();
        }

        @Override
        public int[] scores() {
            return scores.clone();
        }
    }

    private static final String COLUMNS = "score_r, score_i, score_a, score_s, score_e, score_c, instrument, scale, taken_at";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public InterestResults(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<Result> find(long userId) {
        List<Result> found = jdbc.query("SELECT " + COLUMNS + " FROM interest_results WHERE user_id = ?", (rs, i) -> {
            int[] scores = new int[InterestType.values().length];
            for (int t = 0; t < scores.length; t++) {
                scores[t] = rs.getInt(t + 1);
            }
            return new Result(scores, rs.getString("instrument"), rs.getString("scale"), rs.getTimestamp("taken_at").toInstant());
        }, userId);
        return found.stream().findFirst();
    }

    /** Keeps this result in place of any earlier one. A flat profile is refused by the caller and by the table. */
    public Result save(long userId, int[] scores, String instrument, String scale) {
        Instant now = clock.instant();
        jdbc.update("INSERT INTO interest_results (user_id, " + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (user_id) DO UPDATE SET score_r = EXCLUDED.score_r, score_i = EXCLUDED.score_i, "
                + "score_a = EXCLUDED.score_a, score_s = EXCLUDED.score_s, score_e = EXCLUDED.score_e, "
                + "score_c = EXCLUDED.score_c, instrument = EXCLUDED.instrument, scale = EXCLUDED.scale, "
                + "taken_at = EXCLUDED.taken_at", userId, scores[0], scores[1], scores[2], scores[3], scores[4], scores[5],
                instrument, scale, Timestamp.from(now));
        return new Result(scores, instrument, scale, now);
    }

    /** Whether the student had a result to delete. */
    public boolean delete(long userId) {
        return jdbc.update("DELETE FROM interest_results WHERE user_id = ?", userId) > 0;
    }
}
