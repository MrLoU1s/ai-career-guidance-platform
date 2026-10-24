package com.careerguidance.backend.interest;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The second part of the interest check's settings (Decision 89, "Settings"). The pool the cards are chosen from is not here: it is the
 * rule file's {@code recommender.diversity.pool}, so the cards and the list always look at the same careers.
 *
 * @param cards how many cards the student can be shown
 * @param pilot whether the end of the check offers the anonymous Strathmore pilot box (Decision 89(d)); off unless the researcher turns it on
 */
@ConfigurationProperties("app.interest")
public record InterestProperties(Cards cards, Pilot pilot) {

    /**
     * @param maxTaskCards at most this many task cards (8)
     * @param maxTitleCards at most this many title cards (2)
     * @param firstCards the first cards come from this many different KeSCO sub-major groups (3)
     * @param minBeforeStop the cards do not stop for "the first five are settled" before this many are asked (6)
     */
    public record Cards(int maxTaskCards, int maxTitleCards, int firstCards, int minBeforeStop) {

        public Cards {
            if (maxTaskCards < 1 || maxTaskCards > 8 || maxTitleCards < 0 || maxTitleCards > 2 || firstCards < 0
                    || firstCards > maxTaskCards || minBeforeStop < 0) {
                // the table holds positions 1 to 10 (V12), so the limits cannot be set above Decision 89's
                throw new IllegalStateException("app.interest.cards: at most 8 task cards and 2 title cards, and first-cards within them");
            }
        }
    }

    public record Pilot(boolean enabled) {
    }

    public InterestProperties {
        cards = cards == null ? new Cards(8, 2, 3, 6) : cards;
        pilot = pilot == null ? new Pilot(false) : pilot;
    }
}
