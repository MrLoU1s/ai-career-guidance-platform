package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.careerguidance.backend.interest.CardAnswers;
import com.careerguidance.backend.recommendation.InterestRanking.PoolCareer;

/**
 * Which card the interest check shows next (Decision 89(b)): a pure rule over the core's pool and the answers so far, with no model call
 * and nothing stored. It is stateless; the client sends what it has been asked and answered, and this says what comes next.
 *
 * <ol>
 *   <li>The <b>pool</b> is the core's first {@code recommender.diversity.pool} careers, in the core's order.</li>
 *   <li>The <b>first {@code first} cards</b> are the unit groups of the highest-placed career of each of the first KeSCO sub-major groups
 *       (the first two digits) met in the pool's order; fewer if the pool holds fewer.</li>
 *   <li>Each <b>next card</b> is the unit group, not yet asked, of the highest-placed career in the current order's first five; if every
 *       one of those is asked, of places 6 to 10. The current order is that of Decision 89(c), without the student's note: this is
 *       computed from the scores and the answers alone.</li>
 *   <li>The task cards <b>stop</b> when at least {@code minBeforeStop} have been asked and every unit group in the current first five has
 *       been answered Yes or Not sure; or when no unit group in the first ten is unasked; or at {@code maxTask} task cards; or when the
 *       student presses Finish now (also before the first card).</li>
 *   <li>A <b>title card</b> then follows for each unit group answered Yes that has more careers in the pool than Decision 78's cap lets
 *       into a list, in the order of the current first five, at most {@code maxTitle}: it lists those careers in the pool's order and the
 *       student ticks any or none.</li>
 * </ol>
 *
 * A unit group with no card in the dataset is never asked, and counts as settled. A flat profile gets no cards: the caller does not
 * ask this.
 */
final class InterestSelection {

    enum Kind { TASK, TITLE, DONE }

    /**
     * @param unitGroup for a task card the unit group whose card to show, for a title card the unit group it is about
     * @param careers for a title card the pool's careers of that unit group, in the pool's order
     */
    record Step(Kind kind, String unitGroup, List<String> careers) {

        static final Step DONE = new Step(Kind.DONE, null, List.of());
    }

    /** The settings of {@code app.interest.cards}. */
    record Limits(int maxTask, int maxTitle, int first, int minBeforeStop) {
    }

    private InterestSelection() {
    }

    /**
     * @param pool the core's pool, in the core's order
     * @param answers the answers to the task cards so far and the careers ticked so far
     * @param asked the unit groups of the task cards asked so far, in the order they were shown
     * @param titled the unit groups of the title cards shown so far
     * @param cardGroups the unit groups that have a card
     * @param finish the student pressed Finish now: no more task cards
     * @param topN the length of a list, which is the "first five"
     * @param cap Decision 78's cap per unit group; 0 or less means none
     */
    static Step next(List<PoolCareer> pool, CardAnswers answers, List<String> asked, List<String> titled, Set<String> cardGroups,
            boolean finish, Limits limits, int topN, int cap) {
        if (pool.isEmpty()) {
            return Step.DONE;
        }
        List<PoolCareer> ordered = InterestRanking.order(pool, answers, Map.of());
        if (!finish && asked.size() < limits.maxTask()) {
            String group = nextTask(pool, ordered, answers, asked, cardGroups, limits, topN, cap);
            if (group != null) {
                return new Step(Kind.TASK, group, List.of());
            }
        }
        if (titled.size() < limits.maxTitle() && cap > 0) {
            for (PoolCareer career : InterestRanking.capped(ordered, topN, cap)) {
                String group = career.unitGroup();
                Integer answer = answers.answerOf(group);
                List<String> careers = pool.stream().filter(c -> c.unitGroup().equals(group)).map(PoolCareer::careerId).toList();
                if (answer != null && answer == 1 && !titled.contains(group) && careers.size() > cap) {
                    return new Step(Kind.TITLE, group, careers);
                }
            }
        }
        return Step.DONE;
    }

    /** The unit group of the next task card, or null when the task cards stop. */
    private static String nextTask(List<PoolCareer> pool, List<PoolCareer> ordered, CardAnswers answers, List<String> asked,
            Set<String> cardGroups, Limits limits, int topN, int cap) {
        List<PoolCareer> ten = InterestRanking.capped(ordered, Math.max(10, topN), cap);
        Set<String> askedSet = new HashSet<>(asked);
        boolean allTenAsked = ten.stream().allMatch(c -> askedSet.contains(c.unitGroup()) || !cardGroups.contains(c.unitGroup()));
        if (allTenAsked) {
            return null;
        }
        if (asked.size() >= limits.minBeforeStop()
                && ten.subList(0, Math.min(topN, ten.size())).stream().allMatch(c -> settled(c.unitGroup(), answers, cardGroups))) {
            return null;
        }
        if (asked.size() < limits.first()) {
            // the highest-placed career of each of the first sub-major groups met in the pool's order
            List<String> firsts = new ArrayList<>();
            Set<String> subMajors = new HashSet<>();
            for (PoolCareer career : pool) {
                if (firsts.size() < limits.first() && cardGroups.contains(career.unitGroup()) && subMajors.add(career.subMajor())) {
                    firsts.add(career.unitGroup());
                }
            }
            for (String group : firsts) {
                if (!askedSet.contains(group)) {
                    return group;
                }
            }
        }
        // the first five of the current order, then places 6 to 10
        for (PoolCareer career : ten) {
            if (cardGroups.contains(career.unitGroup()) && !askedSet.contains(career.unitGroup())) {
                return career.unitGroup();
            }
        }
        return null;
    }

    /** Whether the unit group has been answered Yes or Not sure (a unit group with no card counts as settled). */
    private static boolean settled(String unitGroup, CardAnswers answers, Set<String> cardGroups) {
        if (!cardGroups.contains(unitGroup)) {
            return true;
        }
        Integer answer = answers.answerOf(unitGroup);
        return answer != null && answer >= 0;
    }
}
