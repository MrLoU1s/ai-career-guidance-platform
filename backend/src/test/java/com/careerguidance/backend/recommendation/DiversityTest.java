package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/** Decision 78: at most two careers of one unit group in a list; the recommender's order otherwise; five if the pool has five. */
class DiversityTest {

    private static List<Ranked> pool(String... ids) {
        return java.util.Arrays.stream(ids).map(id -> new Ranked(id, 0.5)).toList();
    }

    private static List<String> ids(List<Ranked> ranked) {
        return ranked.stream().map(Ranked::careerId).toList();
    }

    @Test
    void aThirdCareerOfOneUnitGroupGivesWayToTheNextOneOfAnother() {
        Map<String, String> group = Map.of("C1", "2543", "C2", "2543", "C3", "2543", "C4", "2543", "C5", "2512", "C6", "2130", "C7", "2411");

        List<Ranked> chosen = Diversity.select(pool("C1", "C2", "C3", "C4", "C5", "C6", "C7"), group, 5, 2);

        assertThat(ids(chosen)).containsExactly("C1", "C2", "C5", "C6", "C7");
    }

    @Test
    void theRecommendersOrderIsKeptAndNothingIsAddedToTheCareers() {
        Map<String, String> group = Map.of("A", "1111", "B", "2222", "C", "3333");

        List<Ranked> chosen = Diversity.select(pool("B", "A", "C"), group, 5, 2);

        assertThat(chosen).containsExactlyElementsOf(pool("B", "A", "C"));
    }

    @Test
    void whenThePoolCannotFillTheListWithoutBreakingTheCapTheSkippedFillTheRestInOrder() {
        Map<String, String> group = Map.of("C1", "2543", "C2", "2543", "C3", "2543", "C4", "2543", "C5", "2512");

        List<Ranked> chosen = Diversity.select(pool("C1", "C2", "C3", "C4", "C5"), group, 5, 2);

        assertThat(ids(chosen)).containsExactly("C1", "C2", "C5", "C3", "C4");
    }

    @Test
    void aCareerWithNoKnownUnitGroupIsItsOwnGroup() {
        List<Ranked> chosen = Diversity.select(pool("X", "Y", "Z"), Map.of(), 2, 1);

        assertThat(ids(chosen)).containsExactly("X", "Y");
    }
}
