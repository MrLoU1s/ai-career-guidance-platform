package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * Which careers "Careers linked to your interests" lists (Decision 83(b)), on invented occupations so each rule is shown on its own:
 * the order is O*NET's correlation of shapes, a negative correlation is left out, ties break by career identifier, Decision 78's cap
 * applies, a career that is not active is never listed, and a flat student lists nothing.
 */
class InterestRankingTest {

    private static Occupation occupation(String id, double... ratings) {
        return new Occupation(id, "11-0000.00", "Title " + id, ratings, List.of(InterestType.REALISTIC));
    }

    private static List<String> ids(List<Ranked> chosen) {
        return chosen.stream().map(Ranked::careerId).toList();
    }

    /** Every career in its own unit group, so that the cap is out of the way unless a test puts careers together. */
    private static Map<String, String> separate(String... careers) {
        Map<String, String> groups = new java.util.LinkedHashMap<>();
        for (String career : careers) {
            groups.put(career, "G" + career);
        }
        return groups;
    }

    // a student whose interests rise from Realistic to Conventional
    private static final int[] RISING = {2, 4, 6, 8, 10, 12};

    @Test
    void careersAreInOrderOfHowCloselyTheirShapeFollowsTheStudents() {
        List<Occupation> occupations = List.of(
                occupation("C001", 1, 3, 2, 5, 4, 6),   // r = 15.5 / 17.5, the 0.886 worked by hand
                occupation("C002", 1, 2, 3, 4, 5, 6),   // the same shape: 1.0
                occupation("C003", 3, 1, 4, 2, 6, 5));  // a rough upward trend, lower than C001

        List<Ranked> chosen = InterestRanking.choose(RISING, occupations, separate("C001", "C002", "C003"), 5, 2);

        assertThat(ids(chosen)).containsExactly("C002", "C001", "C003");
    }

    @Test
    void aNegativeCorrelationIsLeftOutHoweverFewCareersRemain() {
        List<Occupation> occupations = List.of(occupation("C001", 6, 5, 4, 3, 2, 1), occupation("C002", 1, 2, 3, 4, 5, 6));

        assertThat(ids(InterestRanking.choose(RISING, occupations, separate("C001", "C002"), 5, 2))).containsExactly("C002");
    }

    @Test
    void careersWithTheSameOccupationAreTiedAndTakenByIdentifier() {
        List<Occupation> occupations = List.of(occupation("C020", 1, 2, 3, 4, 5, 6), occupation("C007", 1, 2, 3, 4, 5, 6),
                occupation("C013", 1, 2, 3, 4, 5, 6));

        assertThat(ids(InterestRanking.choose(RISING, occupations, separate("C020", "C007", "C013"), 5, 2)))
                .containsExactly("C007", "C013", "C020");
    }

    @Test
    void atMostTwoCareersOfOneUnitGroupAreListedAndTheListIsCutToTopN() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6), occupation("C004", 1, 3, 2, 5, 4, 6), occupation("C005", 3, 1, 4, 2, 6, 5));
        // the first three share a unit group: the third is skipped in favour of the careers behind it
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512", "C004", "2513", "C005", "2514");

        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 4, 2))).containsExactly("C001", "C002", "C004", "C005");
        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 2, 2))).containsExactly("C001", "C002");
        // with no cap the same list is the plain top four
        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 4, 0))).containsExactly("C001", "C002", "C003", "C004");
    }

    @Test
    void whenTheOnlyCareersLeftShareAUnitGroupTheListIsStillFilled() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6));
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512");

        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 3, 2))).containsExactly("C001", "C002", "C003");
    }

    @Test
    void aCareerThatIsNotActiveOrHasNoShapeIsNeverListed() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 3.5, 3.5, 3.5, 3.5, 3.5, 3.5));

        // C002 is retired (not in the active map); C003 rates all six types alike
        assertThat(ids(InterestRanking.choose(RISING, occupations, separate("C001", "C003"), 5, 2))).containsExactly("C001");
    }

    @Test
    void aFlatStudentGetsNoList() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6));

        assertThat(InterestRanking.choose(new int[] {9, 9, 9, 9, 9, 9}, occupations, separate("C001"), 5, 2)).isEmpty();
    }
}
