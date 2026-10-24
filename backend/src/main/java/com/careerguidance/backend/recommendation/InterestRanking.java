package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.interest.CardAnswers;
import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * Which careers "Careers linked to your interests" lists, and in what order (Decisions 83(b) and 89(b), (c)): plain arithmetic over
 * plain values, with no recommender, no model and no network.
 *
 * <p><b>The pool</b> is the core's first {@code poolSize} careers: the student's six scores are compared with the six interest ratings of
 * each career's O*NET occupation by Pearson's correlation, as O*NET's own Career Returns does; a career whose correlation is negative
 * is left out (so is one with no shape to compare); the rest come in order of correlation, ties by career identifier.
 *
 * <p><b>The order</b> is, in turn: the answer to the task card of the career's unit group (Yes, then Not sure or not asked, then No);
 * ticked on a title card first; correlation; the place of the career in the ranking of the student's saved note (Decision 73), used
 * only when there is one; career identifier. A No moves a career down and never removes it. Decision 78's cap and the first
 * {@code topN} are then taken from that order. The correlation and the answers are used to order and then dropped: the
 * {@link Listed} this hands on has no field for either, and the view built from it has none.
 */
final class InterestRanking {

    /** A career in the core's pool, in the core's order. */
    record PoolCareer(String careerId, String unitGroup, double correlation) {

        /** The KeSCO sub-major group: the first two digits of the unit group. */
        String subMajor() {
            return unitGroup.substring(0, 2);
        }
    }

    /**
     * A career that is listed, and what decided that it is where it is, for the reason: the answer to its unit group's card (null when
     * it was not asked), whether the student ticked it, and whether the note decided between it and a career otherwise level with it.
     */
    record Listed(String careerId, Integer answer, boolean ticked, boolean noteDecided) {
    }

    /** A career the note did not place sorts after every one it did. */
    static final int UNPLACED = Integer.MAX_VALUE;

    private InterestRanking() {
    }

    /**
     * The core's pool.
     *
     * @param unitGroupOf the unit group (the first four characters of the KeSCO code) of each <em>active</em> career; a career not in
     *        this map is not active and is not in the pool
     */
    static List<PoolCareer> pool(int[] scores, Collection<Occupation> occupations, Map<String, String> unitGroupOf, int poolSize) {
        List<PoolCareer> pool = new ArrayList<>();
        for (Occupation occupation : occupations) {
            String unitGroup = unitGroupOf.get(occupation.careerId());
            if (unitGroup == null) {
                continue;
            }
            double correlation = InterestScoring.correlation(scores, occupation.ratings());
            if (!Double.isNaN(correlation) && correlation >= 0) {
                pool.add(new PoolCareer(occupation.careerId(), unitGroup, correlation));
            }
        }
        pool.sort(Comparator.comparingDouble((PoolCareer c) -> -c.correlation()).thenComparing(PoolCareer::careerId));
        return List.copyOf(pool.subList(0, Math.min(poolSize, pool.size())));
    }

    /** 0 for a Yes, 1 for a Not sure or a card not asked, 2 for a No. */
    private static int answerRank(Integer answer) {
        return answer == null || answer == 0 ? 1 : (answer > 0 ? 0 : 2);
    }

    /**
     * The pool in the order of Decision 89(c).
     *
     * @param notePlace the place of a career in the ranking of the student's saved note (1 is first), for the careers it placed; empty
     *        when there is no note or the recommender did not answer
     */
    static List<PoolCareer> order(List<PoolCareer> pool, CardAnswers answers, Map<String, Integer> notePlace) {
        List<PoolCareer> ordered = new ArrayList<>(pool);
        ordered.sort(Comparator
                .comparingInt((PoolCareer c) -> answerRank(answers.answerOf(c.unitGroup())))
                .thenComparingInt(c -> answers.ticked().contains(c.careerId()) ? 0 : 1)
                .thenComparingDouble(c -> -c.correlation())
                .thenComparingInt(c -> notePlace.getOrDefault(c.careerId(), UNPLACED))
                .thenComparing(PoolCareer::careerId));
        return ordered;
    }

    /** Decision 78's cap on an ordered list, cut to {@code n}; 0 or less means no cap. */
    static List<PoolCareer> capped(List<PoolCareer> ordered, int n, int maxPerUnitGroup) {
        if (maxPerUnitGroup <= 0) {
            return List.copyOf(ordered.subList(0, Math.min(n, ordered.size())));
        }
        Map<String, String> unitGroupOf = new HashMap<>();
        Map<String, PoolCareer> byId = new HashMap<>();
        List<Ranked> ranked = new ArrayList<>();
        for (PoolCareer career : ordered) {
            unitGroupOf.put(career.careerId(), career.unitGroup());
            byId.put(career.careerId(), career);
            ranked.add(new Ranked(career.careerId(), career.correlation()));
        }
        return Diversity.select(ranked, unitGroupOf, n, maxPerUnitGroup).stream().map(r -> byId.get(r.careerId())).toList();
    }

    /**
     * The careers to list, in order.
     *
     * @param unitGroupOf the unit group of each active career; a career not in this map is not active and is not listed
     * @param topN how many to list
     * @param maxPerUnitGroup the cap of Decision 78; 0 or less means none
     * @param poolSize the core's first this many careers are the pool ({@code recommender.diversity.pool})
     * @param answers the task cards and title cards the student answered ({@link CardAnswers#NONE} for none)
     * @param notePlace the places the student's saved note gave, or empty
     */
    static List<Listed> choose(int[] scores, Collection<Occupation> occupations, Map<String, String> unitGroupOf, int topN,
            int maxPerUnitGroup, int poolSize, CardAnswers answers, Map<String, Integer> notePlace) {
        List<PoolCareer> pool = pool(scores, occupations, unitGroupOf, poolSize);
        List<PoolCareer> ordered = order(pool, answers, notePlace);
        List<Listed> listed = new ArrayList<>();
        for (PoolCareer career : capped(ordered, topN, maxPerUnitGroup)) {
            listed.add(new Listed(career.careerId(), answers.answerOf(career.unitGroup()),
                    answers.ticked().contains(career.careerId()), noteDecided(career, pool, answers, notePlace)));
        }
        return List.copyOf(listed);
    }

    /**
     * Whether the note placed this career above a career otherwise level with it: one in the pool with the same answer to its unit
     * group's card, the same tick and exactly the same correlation (careers that share an occupation, which nothing else separates),
     * which the note placed lower or not at all.
     */
    private static boolean noteDecided(PoolCareer career, List<PoolCareer> pool, CardAnswers answers, Map<String, Integer> notePlace) {
        int place = notePlace.getOrDefault(career.careerId(), UNPLACED);
        if (place == UNPLACED) {
            return false;
        }
        for (PoolCareer other : pool) {
            if (!other.careerId().equals(career.careerId())
                    && answerRank(answers.answerOf(other.unitGroup())) == answerRank(answers.answerOf(career.unitGroup()))
                    && answers.ticked().contains(other.careerId()) == answers.ticked().contains(career.careerId())
                    && Double.compare(other.correlation(), career.correlation()) == 0
                    && place < notePlace.getOrDefault(other.careerId(), UNPLACED)) {
                return true;
            }
        }
        return false;
    }
}
