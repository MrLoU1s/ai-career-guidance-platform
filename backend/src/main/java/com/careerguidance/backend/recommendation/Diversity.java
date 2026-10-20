package com.careerguidance.backend.recommendation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * Decision 78: keeps a list from being filled by near-identical careers. The recommender's order is kept; a career is
 * skipped when {@code max} careers of its unit group are already in the list, and the list is cut to {@code topN}. If
 * the pool runs out before {@code topN} are chosen, the skipped careers fill the rest in the recommender's order, so a
 * student always gets {@code topN} when the pool had that many. No score, label or reason is added (FR-04).
 */
final class Diversity {

    private Diversity() {
    }

    static List<Ranked> select(List<Ranked> pool, Map<String, String> unitGroupOf, int topN, int max) {
        List<Ranked> chosen = new ArrayList<>();
        List<Ranked> skipped = new ArrayList<>();
        Map<String, Integer> held = new HashMap<>();
        for (Ranked r : pool) {
            if (chosen.size() == topN) {
                break;
            }
            String group = unitGroupOf.getOrDefault(r.careerId(), r.careerId());
            if (held.merge(group, 1, Integer::sum) > max) {
                skipped.add(r);
            } else {
                chosen.add(r);
            }
        }
        for (Ranked r : skipped) {
            if (chosen.size() == topN) {
                break;
            }
            chosen.add(r);
        }
        return List.copyOf(chosen);
    }
}
