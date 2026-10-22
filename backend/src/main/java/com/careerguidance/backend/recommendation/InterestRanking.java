package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * Which careers "Careers linked to your interests" lists, and in what order (Decision 83(b)): plain arithmetic over plain values,
 * with no recommender, no model and no network. The student's six scores are compared with the six interest ratings of each
 * career's O*NET occupation by Pearson's correlation, as O*NET's own Career Returns does. A career whose correlation is negative is
 * left out (so is one with no shape to compare); the rest come in order of correlation, ties by career identifier, and Decision 78's
 * cap keeps at most {@code maxPerUnitGroup} careers of one unit group. The correlation is used to order and then dropped: the
 * {@link Ranked} it hands on carries it as "similarity" only because that is the record's name, and the view built from it has no
 * field for it.
 */
final class InterestRanking {

    private InterestRanking() {
    }

    /**
     * @param occupations the careers' occupations, any order
     * @param unitGroupOf the unit group (the first four characters of the KeSCO code) of each <em>active</em> career; a career not in
     *        this map is not active and is not listed
     * @param topN how many to list
     * @param maxPerUnitGroup the cap of Decision 78; 0 or less means none
     */
    static List<Ranked> choose(int[] scores, Collection<Occupation> occupations, Map<String, String> unitGroupOf, int topN,
            int maxPerUnitGroup) {
        List<Ranked> pool = new ArrayList<>();
        for (Occupation occupation : occupations) {
            if (!unitGroupOf.containsKey(occupation.careerId())) {
                continue;
            }
            double correlation = InterestScoring.correlation(scores, occupation.ratings());
            if (!Double.isNaN(correlation) && correlation >= 0) {
                pool.add(new Ranked(occupation.careerId(), correlation));
            }
        }
        pool.sort(Comparator.comparingDouble((Ranked r) -> -r.similarity()).thenComparing(Ranked::careerId));
        return maxPerUnitGroup <= 0 ? List.copyOf(pool.subList(0, Math.min(topN, pool.size())))
                : Diversity.select(pool, unitGroupOf, topN, maxPerUnitGroup);
    }
}
