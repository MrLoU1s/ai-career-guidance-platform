package com.careerguidance.backend.interest;

import java.util.Map;
import java.util.Set;

/**
 * What a student has said about the task cards and the title cards, by unit group and by career, as the ordering of "Careers linked to
 * your interests" reads it (Decision 89(c)).
 *
 * @param byUnitGroup the answer to each task card answered, by the card's unit group: 1 Yes, 0 Not sure, -1 No; a unit group with no
 *        entry was not asked
 * @param ticked the careers ticked on a title card
 */
public record CardAnswers(Map<String, Integer> byUnitGroup, Set<String> ticked) {

    public static final CardAnswers NONE = new CardAnswers(Map.of(), Set.of());

    public CardAnswers {
        byUnitGroup = Map.copyOf(byUnitGroup);
        ticked = Set.copyOf(ticked);
    }

    /** The answer to the card of this unit group, or null when it was not asked. */
    public Integer answerOf(String unitGroup) {
        return byUnitGroup.get(unitGroup);
    }

    /** Whether any task card was answered, which is when the list is said to be ordered by the tasks. */
    public boolean any() {
        return !byUnitGroup.isEmpty();
    }
}
