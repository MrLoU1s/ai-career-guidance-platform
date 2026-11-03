package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;
import com.careerguidance.backend.recommendation.InterestRanking.PoolCareer;

/**
 * The careers the interest check's question writer is given (Decision 100(c); v2 plan 6.17), apart from the pool of "Careers linked
 * to your interests", which stays {@link InterestRanking#pool} byte for byte. Plain arithmetic, no model, no network: the order of
 * closeness to the tapped choices is worked out by the caller (the recommender, on this server) and handed in.
 *
 * <p><b>The Part 1 order</b> is every active career by Pearson's correlation of its O*NET interest ratings with the student's six
 * scores, highest first, ties by career identifier; a career with no shape to compare comes last.
 *
 * <p><b>The starting pool</b> (before any tapped answer) takes that order with at most {@code perGroup} careers of one KeSCO sub-major
 * group (the code's first two digits), and only careers whose correlation reaches {@code floor}. When fewer than {@code minimum} do,
 * the pool is filled to {@code minimum} from the careers below the floor, still in order and still capped.
 *
 * <p><b>The moved pool</b> (after one or more tapped answers) is rebuilt from every active career by reciprocal rank fusion of the
 * Part 1 order with the order of closeness to the choices tapped so far: {@code 1/(k + Part 1 place) + 1/(k + closeness place)}, with
 * {@code k} = {@value InterestRanking#FUSION_K}, ties to the higher correlation and then the identifier; then the same cap, and no
 * floor, since a career an answer brings in need not have a high correlation. Part 1 is one fixed input of two, so one tap cannot send
 * the pool off course. The same scores and the same taps give the same pool.
 */
final class QuestionPool {

    private QuestionPool() {
    }

    /** Every active career in the Part 1 order. */
    static List<PoolCareer> part1Order(int[] scores, Collection<Occupation> occupations, Map<String, String> unitGroupOf) {
        List<PoolCareer> all = new ArrayList<>();
        for (Occupation occupation : occupations) {
            String unitGroup = unitGroupOf.get(occupation.careerId());
            if (unitGroup != null) {
                all.add(new PoolCareer(occupation.careerId(), unitGroup, InterestScoring.correlation(scores, occupation.ratings())));
            }
        }
        all.sort(Comparator.comparingDouble((PoolCareer c) -> Double.isNaN(c.correlation()) ? Double.POSITIVE_INFINITY : -c.correlation())
                .thenComparing(PoolCareer::careerId));
        return all;
    }

    /** The starting pool. */
    static List<PoolCareer> start(List<PoolCareer> part1, int size, int perGroup, double floor, int minimum) {
        List<PoolCareer> pool = new ArrayList<>();
        Map<String, Integer> perSubMajor = new HashMap<>();
        for (PoolCareer career : part1) {
            if (pool.size() == size) {
                break;
            }
            if (!Double.isNaN(career.correlation()) && career.correlation() >= floor && take(career, perSubMajor, perGroup)) {
                pool.add(career);
            }
        }
        for (PoolCareer career : part1) {
            if (pool.size() >= Math.min(minimum, size)) {
                break;
            }
            if (!pool.contains(career) && !Double.isNaN(career.correlation()) && take(career, perSubMajor, perGroup)) {
                pool.add(career);
            }
        }
        return List.copyOf(pool);
    }

    /**
     * The moved pool.
     *
     * @param closeness every active career by closeness to the choices tapped so far, nearest first; a career it does not name comes last
     */
    static List<PoolCareer> moved(List<PoolCareer> part1, List<String> closeness, int size, int perGroup) {
        Map<String, Integer> nearPlace = new HashMap<>();
        for (String id : closeness) {
            nearPlace.putIfAbsent(id, nearPlace.size() + 1);
        }
        Map<String, Double> fused = new HashMap<>();
        for (int i = 0; i < part1.size(); i++) {
            PoolCareer career = part1.get(i);
            int near = nearPlace.getOrDefault(career.careerId(), part1.size() + 1);
            fused.put(career.careerId(), 1.0 / (InterestRanking.FUSION_K + i + 1) + 1.0 / (InterestRanking.FUSION_K + near));
        }
        List<PoolCareer> ordered = new ArrayList<>(part1);
        ordered.sort(Comparator.comparingDouble((PoolCareer c) -> -fused.get(c.careerId()))
                .thenComparingDouble(c -> Double.isNaN(c.correlation()) ? Double.POSITIVE_INFINITY : -c.correlation())
                .thenComparing(PoolCareer::careerId));
        List<PoolCareer> pool = new ArrayList<>();
        Map<String, Integer> perSubMajor = new HashMap<>();
        for (PoolCareer career : ordered) {
            if (pool.size() == size) {
                break;
            }
            if (take(career, perSubMajor, perGroup)) {
                pool.add(career);
            }
        }
        return List.copyOf(pool);
    }

    /** The KeSCO sub-major group: the first two digits of the unit group. */
    static String subMajorGroup(PoolCareer career) {
        return career.unitGroup().substring(0, Math.min(2, career.unitGroup().length()));
    }

    private static boolean take(PoolCareer career, Map<String, Integer> perSubMajor, int perGroup) {
        String group = subMajorGroup(career);
        int count = perSubMajor.getOrDefault(group, 0);
        if (perGroup > 0 && count >= perGroup) {
            return false;
        }
        perSubMajor.put(group, count + 1);
        return true;
    }
}
