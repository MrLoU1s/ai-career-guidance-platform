package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;

/**
 * Which careers "Careers linked to your interests" lists (Decisions 83(b) and 95(d)), on invented occupations so each rule is shown
 * on its own: the order is O*NET's correlation of shapes, a negative correlation is left out, ties break by career identifier, only the
 * core's first {@code poolSize} careers are in play; kept facets re-order the pool by reciprocal rank fusion, each career taking its
 * best place under any one facet; Decision 78's cap applies after the order; a career that is not active is never listed, and a flat
 * student lists nothing.
 */
class InterestRankingTest {

    private static final int POOL = 25;

    private static Occupation occupation(String id, double... ratings) {
        return new Occupation(id, "11-0000.00", "Title " + id, ratings, List.of(InterestType.REALISTIC));
    }

    private static List<String> ids(List<InterestRanking.Listed> chosen) {
        return chosen.stream().map(InterestRanking.Listed::careerId).toList();
    }

    private static List<InterestRanking.Listed> choose(int[] scores, List<Occupation> occupations, Map<String, String> groups, int topN,
            int cap) {
        return InterestRanking.choose(scores, occupations, groups, topN, cap, POOL, List.of());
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

    // ===== the core's order (Decision 83(b)) =====================================================================

    @Test
    void careersAreInOrderOfHowCloselyTheirShapeFollowsTheStudents() {
        List<Occupation> occupations = List.of(
                occupation("C001", 1, 3, 2, 5, 4, 6),   // r = 15.5 / 17.5, the 0.886 worked by hand
                occupation("C002", 1, 2, 3, 4, 5, 6),   // the same shape: 1.0
                occupation("C003", 3, 1, 4, 2, 6, 5));  // a rough upward trend, lower than C001

        assertThat(ids(choose(RISING, occupations, separate("C001", "C002", "C003"), 5, 2))).containsExactly("C002", "C001", "C003");
    }

    @Test
    void aNegativeCorrelationIsLeftOutHoweverFewCareersRemain() {
        List<Occupation> occupations = List.of(occupation("C001", 6, 5, 4, 3, 2, 1), occupation("C002", 1, 2, 3, 4, 5, 6));

        assertThat(ids(choose(RISING, occupations, separate("C001", "C002"), 5, 2))).containsExactly("C002");
    }

    @Test
    void careersWithTheSameOccupationAreTiedAndTakenByIdentifier() {
        List<Occupation> occupations = List.of(occupation("C020", 1, 2, 3, 4, 5, 6), occupation("C007", 1, 2, 3, 4, 5, 6),
                occupation("C013", 1, 2, 3, 4, 5, 6));

        assertThat(ids(choose(RISING, occupations, separate("C020", "C007", "C013"), 5, 2))).containsExactly("C007", "C013", "C020");
    }

    @Test
    void atMostTwoCareersOfOneUnitGroupAreListedAndTheListIsCutToTopN() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6), occupation("C004", 1, 3, 2, 5, 4, 6), occupation("C005", 3, 1, 4, 2, 6, 5));
        // the first three share a unit group: the third is skipped in favour of the careers behind it
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512", "C004", "2513", "C005", "2514");

        assertThat(ids(choose(RISING, occupations, groups, 4, 2))).containsExactly("C001", "C002", "C004", "C005");
        assertThat(ids(choose(RISING, occupations, groups, 2, 2))).containsExactly("C001", "C002");
        // with no cap the same list is the plain top four
        assertThat(ids(choose(RISING, occupations, groups, 4, 0))).containsExactly("C001", "C002", "C003", "C004");
    }

    @Test
    void whenTheOnlyCareersLeftShareAUnitGroupTheListIsStillFilled() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6));
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512");

        assertThat(ids(choose(RISING, occupations, groups, 3, 2))).containsExactly("C001", "C002", "C003");
    }

    @Test
    void aCareerThatIsNotActiveOrHasNoShapeIsNeverListed() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 3.5, 3.5, 3.5, 3.5, 3.5, 3.5));

        // C002 is retired (not in the active map); C003 rates all six types alike
        assertThat(ids(choose(RISING, occupations, separate("C001", "C003"), 5, 2))).containsExactly("C001");
    }

    @Test
    void aFlatStudentGetsNoList() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6));

        assertThat(choose(new int[] {9, 9, 9, 9, 9, 9}, occupations, separate("C001"), 5, 2)).isEmpty();
    }

    // ===== the pool (Decision 89(b)1) ==============================================================================

    @Test
    void onlyTheCoresFirstPoolSizeCareersAreInPlayEvenWhenTheCapWouldReachDeeper() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6), occupation("C004", 1, 3, 2, 5, 4, 6), occupation("C005", 3, 1, 4, 2, 6, 5));
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512", "C004", "2513", "C005", "2514");

        // a pool of three holds the three careers of one unit group: the cap skips the third and the list is not filled from behind
        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 4, 2, 3, List.of())))
                .containsExactly("C001", "C002", "C003");
    }

    // ===== the order with kept facets (Decision 95(d)) =============================================================

    /** Six careers of six unit groups whose shapes fall away from the student's in order, so the core's order is C001 to C006. */
    private static List<Occupation> falling() {
        return List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 6, 5), occupation("C003", 1, 2, 3, 5, 4, 6),
                occupation("C004", 1, 3, 2, 5, 4, 6), occupation("C005", 2, 1, 4, 3, 6, 5), occupation("C006", 3, 1, 4, 2, 6, 5));
    }

    private static Map<String, String> sixGroups() {
        return separate("C001", "C002", "C003", "C004", "C005", "C006");
    }

    private static InterestRanking.FacetOrder facet(String text, String... order) {
        return new InterestRanking.FacetOrder(text, List.of(order));
    }

    @Test
    void withNoFacetTheListIsTheCoresOwnOrder() {
        assertThat(ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL, List.of())))
                .containsExactly("C001", "C002", "C003", "C004", "C005", "C006");
    }

    @Test
    void aFacetLiftsTheCareersClosestToItAndTheCorrelationStillCounts() {
        // the facet puts C006 first and C005 second; fused with the core's order (C001 to C006), C006 rises from sixth to third and
        // C005 from fifth to fourth, and C001 and C002, high in both, stay first
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL,
                List.of(facet("Wants outdoor work", "C006", "C005", "C001", "C002", "C003", "C004")));

        assertThat(ids(listed)).containsExactly("C001", "C002", "C006", "C005", "C003", "C004");
    }

    @Test
    void theFusedScoreIsTheSumOfTheReciprocalsOfBothPlaces() {
        // C004 is fourth by correlation and first by the facet: 1/64 + 1/61 beats C001's 1/61 + 1/65 (C001 fifth under the facet)
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL,
                List.of(facet("Likes fixing machines", "C004", "C006", "C003", "C002", "C001", "C005")));

        assertThat(ids(listed).get(0)).isEqualTo("C004");
        assertThat(1.0 / (InterestRanking.FUSION_K + 4) + 1.0 / (InterestRanking.FUSION_K + 1))
                .isGreaterThan(1.0 / (InterestRanking.FUSION_K + 1) + 1.0 / (InterestRanking.FUSION_K + 5));
    }

    @Test
    void eachCareerTakesItsBestPlaceUnderAnyOneFacetAndTheReasonNamesThatFacet() {
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL, List.of(
                facet("Likes fixing machines", "C004", "C001", "C002", "C003", "C005", "C006"),
                facet("Wants outdoor work", "C006", "C001", "C002", "C003", "C004", "C005")));

        Map<String, String> lifted = new java.util.HashMap<>();
        listed.forEach(career -> lifted.put(career.careerId(), career.facet()));
        assertThat(lifted.get("C004")).isEqualTo("Likes fixing machines");
        assertThat(lifted.get("C006")).isEqualTo("Wants outdoor work");
        // C001 is second under both: the first facet kept names it
        assertThat(lifted.get("C001")).isEqualTo("Likes fixing machines");
    }

    @Test
    void aCareerBelowTheFirstFiveUnderEveryFacetIsListedWithNoFacet() {
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, falling(), sixGroups(), 5, 2, POOL,
                List.of(facet("Wants outdoor work", "C006", "C005", "C004", "C003", "C002", "C001")));

        // C001 is sixth under the facet, below a list of five, so the facet did not lift it; it is listed for its correlation
        assertThat(listed.stream().filter(career -> career.careerId().equals("C001")).findFirst().orElseThrow().facet()).isNull();
    }

    @Test
    void aCareerAFacetsOrderDoesNotNameComesLastUnderItAndFacetsNeverAddACareerOutsideThePool() {
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, 3,
                List.of(facet("Wants outdoor work", "C009", "C006", "C003")));

        // the pool is the first three by correlation; C006 and C009 are not in it, so they never appear
        assertThat(ids(listed)).containsExactlyInAnyOrder("C001", "C002", "C003");
        assertThat(ids(listed).get(0)).isEqualTo("C003");
    }

    @Test
    void theOrderIsTheSameEveryTimeForTheSameData() {
        List<InterestRanking.FacetOrder> facets = List.of(facet("Wants outdoor work", "C006", "C005", "C001", "C002", "C003", "C004"));

        assertThat(ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL, facets)))
                .isEqualTo(ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL, facets)));
    }

    @Test
    void theCapStillAppliesAfterTheOrder() {
        // three careers of one unit group, all lifted by the facet: the cap lets two in and the next unit group's career takes the
        // third place
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6), occupation("C004", 1, 3, 2, 5, 4, 6));
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512", "C004", "2513");

        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, occupations, groups, 3, 2, POOL,
                List.of(facet("Likes writing code", "C001", "C002", "C003", "C004")));

        assertThat(ids(listed)).containsExactly("C001", "C002", "C004");
    }

    // ===== facets against (Decision 102(a), R-1) ================================================================

    private static InterestRanking.AgainstOrder against(double weight, String... order) {
        return new InterestRanking.AgainstOrder(List.of(order), weight);
    }

    @Test
    void anAgainstFacetPushesTheCareersClosestToItDownAndIsNeverAReason() {
        // without it the core's own order; C001, the closest to what the student would rather avoid, leaves the top
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, falling(), sixGroups(), 6, 2, POOL, List.of(),
                List.of(against(1.0, "C001", "C006", "C005", "C004", "C003", "C002")));

        assertThat(ids(listed).get(0)).isNotEqualTo("C001");
        assertThat(ids(listed).indexOf("C001")).isGreaterThan(0);
        assertThat(listed).allSatisfy(career -> assertThat(career.facet()).isNull());
    }

    @Test
    void anAgainstFacetNeverLiftsACareerAboveOneFartherFromIt() {
        // R-9's rule, over every pair: whatever the facets for, adding a facet against never moves a career closer to it above a
        // career farther from it that was above it before
        List<String> avoid = List.of("C004", "C001", "C006", "C002", "C005", "C003");
        List<InterestRanking.FacetOrder> forFacets = List.of(facet("Wants outdoor work", "C006", "C005", "C001", "C002", "C003",
                "C004"));
        for (double weight : new double[] {0.5, 1.0}) {
            for (List<InterestRanking.FacetOrder> facets : List.of(List.<InterestRanking.FacetOrder>of(), forFacets)) {
                List<String> before = ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 0, POOL, facets));
                List<String> after = ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 0, POOL, facets,
                        List.of(new InterestRanking.AgainstOrder(avoid, weight))));
                for (String closer : avoid) {
                    for (String farther : avoid.subList(avoid.indexOf(closer) + 1, avoid.size())) {
                        if (before.indexOf(closer) > before.indexOf(farther)) {
                            assertThat(after.indexOf(closer)).as("%s above %s", closer, farther)
                                    .isGreaterThan(after.indexOf(farther));
                        }
                    }
                }
            }
        }
    }

    @Test
    void aMildAgainstFacetPushesLessThanAStrongOne() {
        List<InterestRanking.FacetOrder> forFacets = List.of(facet("Likes analysing faults", "C001", "C002", "C003", "C004", "C005",
                "C006"));
        List<String> strong = ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 0, POOL, forFacets,
                List.of(against(1.0, "C001", "C002", "C003", "C004", "C005", "C006"))));
        List<String> mild = ids(InterestRanking.choose(RISING, falling(), sixGroups(), 6, 0, POOL, forFacets,
                List.of(against(0.5, "C001", "C002", "C003", "C004", "C005", "C006"))));

        assertThat(mild.indexOf("C001")).isLessThanOrEqualTo(strong.indexOf("C001"));
    }
}
