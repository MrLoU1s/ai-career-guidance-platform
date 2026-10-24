package com.careerguidance.backend.interest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A student's answers to the task cards and their ticks on the title cards (Decision 89(d)), kept beside the interest result they
 * belong to and replaced with it on every save. Every call acts for one student, named by the caller from the token's subject, and
 * for no other. Nothing here is logged, and nothing built from this table is given to the language model.
 */
public class InterestCards {

    /** @param answer 1 Yes, 0 Not sure, -1 No */
    public record TaskAnswer(String cardId, int answer) {
    }

    /** The careers ticked on the title card of one unit group; none ticked is a title card that was shown and left alone. */
    public record TitleTicks(String unitGroup, List<String> careers) {
    }

    private final JdbcTemplate jdbc;
    private final TaskCards cards;

    public InterestCards(JdbcTemplate jdbc, TaskCards cards) {
        this.jdbc = jdbc;
        this.cards = cards;
    }

    /**
     * Keeps these answers in place of any earlier ones. The caller runs it in the transaction that saves the scores, so that a
     * failure leaves the earlier result and its cards together. The task cards take positions 1 to 8 in the order they were shown and
     * the title cards the positions after them; a title card with nothing ticked leaves no row.
     */
    public void replace(long userId, List<TaskAnswer> tasks, List<TitleTicks> titles) {
        jdbc.update("DELETE FROM interest_cards WHERE user_id = ?", userId);
        List<Object[]> rows = new ArrayList<>();
        int position = 1;
        for (TaskAnswer task : tasks) {
            rows.add(new Object[] {userId, position++, "task", task.cardId(), task.answer()});
        }
        for (TitleTicks title : titles) {
            for (String career : title.careers()) {
                rows.add(new Object[] {userId, position, "title", career, 1});
            }
            position++;
        }
        if (!rows.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO interest_cards (user_id, position, kind, ref, answer) VALUES (?, ?, ?, ?, ?)", rows);
        }
    }

    /** The task cards this student answered, in the order they were shown. */
    public List<TaskAnswer> tasks(long userId) {
        return jdbc.query("SELECT ref, answer FROM interest_cards WHERE user_id = ? AND kind = 'task' ORDER BY position",
                (rs, i) -> new TaskAnswer(rs.getString("ref"), rs.getInt("answer")), userId);
    }

    /** The careers this student ticked on title cards. */
    public Set<String> ticks(long userId) {
        return new HashSet<>(jdbc.queryForList("SELECT ref FROM interest_cards WHERE user_id = ? AND kind = 'title'", String.class, userId));
    }

    /**
     * The answers as the ordering reads them, by unit group. An answer to a card that a later dataset no longer has is left out: its
     * unit group is not known.
     */
    public CardAnswers answers(long userId) {
        Map<String, Integer> byUnitGroup = new HashMap<>();
        for (TaskAnswer task : tasks(userId)) {
            TaskCards.Card card = cards.byId(task.cardId());
            if (card != null) {
                byUnitGroup.put(card.unitGroup(), task.answer());
            }
        }
        return new CardAnswers(byUnitGroup, ticks(userId));
    }

    /** The unit group (the first four digits of the KeSCO code) of an active career, or empty if there is no such career. */
    public Optional<String> unitGroupOfActive(String careerId) {
        return jdbc.queryForList("SELECT substr(kesco_code, 1, 4) FROM career_records WHERE career_id = ? AND status = 'active'",
                String.class, careerId).stream().findFirst();
    }
}
