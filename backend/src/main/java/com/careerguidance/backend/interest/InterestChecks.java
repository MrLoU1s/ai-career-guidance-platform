package com.careerguidance.backend.interest;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * That a student took the adaptive interest check (Decision 102, R-5; table {@code interest_checks}, V24): when, from which version of
 * the question bank, and its summary in O*NET's six kinds of interest (up to two, the strongest first), and never an answer. With
 * {@link InterestResults} it also gives one summary whichever check the student took ({@link #summary}): the adaptive check's if they
 * took it, otherwise a saved Mini-IP result's, read as weak evidence until they retake (Decision 102(f), R-6). Every call acts for the
 * one student the caller names from the token.
 */
public class InterestChecks {

    /** One student's check: when it was taken, the bank's version, and the kinds of interest it leaned towards. */
    public record Check(Instant takenAt, String bankVersion, List<InterestType> leaning) {
    }

    /**
     * A student's interest check result, whichever check it came from: when it was taken, the kinds of interest it leans towards
     * (strongest first, none for a flat one), and for a saved Mini-IP result its six scores ({@code miniIp} true; the adaptive check
     * keeps no number).
     */
    public record Summary(Instant takenAt, List<InterestType> leaning, boolean miniIp, int[] scores) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final InterestResults results;

    public InterestChecks(JdbcTemplate jdbc, Clock clock, InterestResults results) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.results = results;
    }

    public Optional<Check> find(long userId) {
        return jdbc.query("SELECT taken_at, bank_version, leaning FROM interest_checks WHERE user_id = ?",
                (rs, i) -> new Check(rs.getTimestamp("taken_at").toInstant(), rs.getString("bank_version"),
                        types(rs.getString("leaning"))), userId).stream().findFirst();
    }

    /** The adaptive check's result if the student took it, otherwise their saved Mini-IP result's, otherwise empty. */
    public Optional<Summary> summary(long userId) {
        Optional<Check> check = find(userId);
        if (check.isPresent()) {
            return Optional.of(new Summary(check.get().takenAt(), check.get().leaning(), false, null));
        }
        return results.find(userId).map(r -> new Summary(r.takenAt(),
                InterestScoring.flat(r.scores()) ? List.of() : InterestScoring.leaning(r.scores()), true, r.scores()));
    }

    /**
     * Keeps the check in place of any earlier one and drops a saved Mini-IP result, which it replaces (R-6). Run inside the caller's
     * transaction.
     */
    public Check save(long userId, String bankVersion, List<InterestType> leaning) {
        Instant now = clock.instant();
        StringBuilder letters = new StringBuilder();
        leaning.stream().limit(2).forEach(t -> letters.append(t.code()));
        jdbc.update("INSERT INTO interest_checks (user_id, bank_version, leaning, taken_at) VALUES (?, ?, ?, ?) ON CONFLICT (user_id) "
                + "DO UPDATE SET bank_version = EXCLUDED.bank_version, leaning = EXCLUDED.leaning, taken_at = EXCLUDED.taken_at", userId,
                bankVersion, letters.toString(), Timestamp.from(now));
        results.delete(userId);
        return new Check(now, bankVersion, types(letters.toString()));
    }

    /** Deletes the student's check and any saved Mini-IP result; whether there was either. */
    public boolean delete(long userId) {
        boolean check = jdbc.update("DELETE FROM interest_checks WHERE user_id = ?", userId) > 0;
        return results.delete(userId) || check;
    }

    private static List<InterestType> types(String letters) {
        List<InterestType> out = new ArrayList<>();
        for (char c : (letters == null ? "" : letters).toCharArray()) {
            out.add(InterestType.ofCode(c));
        }
        return List.copyOf(out);
    }
}
