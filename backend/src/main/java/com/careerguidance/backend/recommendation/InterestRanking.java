package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * Which careers "Careers linked to your interests" lists, and in what order (Decisions 83(b) and 95(d)): plain arithmetic over plain
 * values, with no model and no network.
 *
 * <p><b>The pool</b> is the core's first {@code poolSize} careers: the student's six scores are compared with the six interest ratings of
 * each career's O*NET occupation by Pearson's correlation, as O*NET's own Career Returns does; a career whose correlation is negative
 * is left out (so is one with no shape to compare); the rest come in order of correlation, ties by career identifier.
 *
 * <p><b>The order</b> within the pool: with no kept facet, the pool's own. With facets, two orders of the pool are merged by reciprocal
 * rank fusion (Cormack, Clarke and Buettcher, 2009), which needs no weights: the correlation order, and the order by closeness to the
 * facets, where each career takes its best place under any one facet (each facet ranked on its own, so one facet the student kept
 * can lift the careers it describes). A career's score is {@code 1/(k + its correlation place) + 1/(k + its facet place)}, with
 * {@code k} = {@value #FUSION_K}, the usual constant; ties go to the higher correlation, then to the career identifier. Decision 78's
 * cap and the first {@code topN} are then taken from that order.
 *
 * <p><b>Facets against</b> (Decision 102(a), R-1): a facet the student kept about work they would rather avoid is never one of the
 * orders above and never a reason. Each one subtracts {@code weight/(k + the career's place under it)}, so the careers closest to it
 * move down; the weight is 1 for a strong facet and 0.5 for a mild one. An unlabelled facet is in neither. The places and the fused score are used to order and then dropped:
 * the {@link Listed} this hands on has no field for either, and the view built from it has none.
 */
final class InterestRanking {

    /** Reciprocal rank fusion's constant: large enough that the first few places of either order do not swamp the other. */
    static final int FUSION_K = 60;

    /** A career in the core's pool, in the core's order. */
    record PoolCareer(String careerId, String unitGroup, double correlation) {
    }

    /** One kept facet and every active career in order of closeness to it, nearest first. */
    record FacetOrder(String facet, List<String> careerIds) {
    }

    /** One facet the student kept about work they would rather avoid: every active career by closeness to it, and its weight. */
    record AgainstOrder(List<String> careerIds, double weight) {
    }

    /**
     * A career that is listed, and the facet that lifted it, for the reason: the kept facet under which it is among the first
     * {@code topN} of the pool, or null when none is.
     */
    record Listed(String careerId, String facet) {
    }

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

    /** Where each career of the pool stands under one facet, 1 for the nearest; a career the order does not name comes last. */
    static Map<String, Integer> placesUnder(FacetOrder facet, List<PoolCareer> pool) {
        Map<String, Integer> inPool = new HashMap<>();
        pool.forEach(career -> inPool.put(career.careerId(), 0));
        Map<String, Integer> places = new HashMap<>();
        int place = 0;
        for (String id : facet.careerIds()) {
            if (inPool.containsKey(id) && !places.containsKey(id)) {
                places.put(id, ++place);
            }
        }
        for (PoolCareer career : pool) {
            places.putIfAbsent(career.careerId(), pool.size() + 1);
        }
        return places;
    }

    /** Each career's best place under any facet, and the facet that gave it (the first kept, on a tie). */
    private record Best(int place, String facet) {
    }

    private static Map<String, Best> best(List<PoolCareer> pool, List<FacetOrder> facets) {
        Map<String, Best> best = new HashMap<>();
        for (FacetOrder facet : facets) {
            Map<String, Integer> places = placesUnder(facet, pool);
            for (PoolCareer career : pool) {
                int place = places.get(career.careerId());
                Best before = best.get(career.careerId());
                if (before == null || place < before.place()) {
                    best.put(career.careerId(), new Best(place, facet.facet()));
                }
            }
        }
        return best;
    }

    /** The pool in the order of Decision 95(d): its own with no facet, fused with the facets' order otherwise. */
    static List<PoolCareer> order(List<PoolCareer> pool, List<FacetOrder> facets) {
        return order(pool, facets, List.of());
    }

    /** As above, with each facet against pushing the careers close to it down (Decision 102(a)). */
    static List<PoolCareer> order(List<PoolCareer> pool, List<FacetOrder> facets, List<AgainstOrder> against) {
        if (facets.isEmpty() && against.isEmpty()) {
            return List.copyOf(pool);
        }
        Map<String, Best> best = facets.isEmpty() ? Map.of() : best(pool, facets);
        Map<String, Double> fused = new HashMap<>();
        for (int i = 0; i < pool.size(); i++) {
            String id = pool.get(i).careerId();
            double score = 1.0 / (FUSION_K + i + 1) + (facets.isEmpty() ? 0 : 1.0 / (FUSION_K + best.get(id).place()));
            fused.put(id, score);
        }
        for (AgainstOrder avoid : against) {
            Map<String, Integer> places = placesUnder(new FacetOrder("", avoid.careerIds()), pool);
            places.forEach((id, place) -> fused.merge(id, -avoid.weight() / (FUSION_K + place), Double::sum));
        }
        List<PoolCareer> ordered = new ArrayList<>(pool);
        ordered.sort(Comparator.comparingDouble((PoolCareer c) -> -fused.get(c.careerId()))
                .thenComparingDouble(c -> -c.correlation())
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
     * @param facets the student's kept facets with each one's order of the careers; empty for none, or when the recommender did not answer
     */
    static List<Listed> choose(int[] scores, Collection<Occupation> occupations, Map<String, String> unitGroupOf, int topN,
            int maxPerUnitGroup, int poolSize, List<FacetOrder> facets) {
        return choose(scores, occupations, unitGroupOf, topN, maxPerUnitGroup, poolSize, facets, List.of());
    }

    /**
     * As above, with the facets the student kept about work they would rather avoid (Decision 102(a)); only {@code facets}, the ones
     * for, can be a career's reason.
     */
    static List<Listed> choose(int[] scores, Collection<Occupation> occupations, Map<String, String> unitGroupOf, int topN,
            int maxPerUnitGroup, int poolSize, List<FacetOrder> facets, List<AgainstOrder> against) {
        List<PoolCareer> pool = pool(scores, occupations, unitGroupOf, poolSize);
        Map<String, Best> best = facets.isEmpty() ? Map.of() : best(pool, facets);
        List<Listed> listed = new ArrayList<>();
        for (PoolCareer career : capped(order(pool, facets, against), topN, maxPerUnitGroup)) {
            Best lifted = best.get(career.careerId());
            listed.add(new Listed(career.careerId(), lifted != null && lifted.place() <= topN ? lifted.facet() : null));
        }
        return List.copyOf(listed);
    }
}
