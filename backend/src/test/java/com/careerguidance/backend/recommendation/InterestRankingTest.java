package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.CardAnswers;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;

/**
 * Which careers "Careers linked to your interests" lists (Decisions 83(b) and 89(b), (c)), on invented occupations so each rule is shown
 * on its own: the order is O*NET's correlation of shapes, a negative correlation is left out, ties break by career identifier, only the
 * core's first {@code poolSize} careers are in play, the student's card answers come first (Yes, then Not sure or not asked, then No),
 * then a tick, then correlation, then the saved note's place, then the identifier; Decision 78's cap applies after the order; a career
 * that is not active is never listed, and a flat student lists nothing.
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
        return InterestRanking.choose(scores, occupations, groups, topN, cap, POOL, CardAnswers.NONE, Map.of());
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
        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 4, 2, 3, CardAnswers.NONE, Map.of())))
                .containsExactly("C001", "C002", "C003");
    }

    // ===== the order of Decision 89(c) =============================================================================

    /** Three careers of three unit groups, all with the same occupation's shape, so that only the keys under test tell them apart. */
    private static List<Occupation> level() {
        return List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6), occupation("C003", 1, 2, 3, 4, 5, 6));
    }

    private static List<String> order(CardAnswers answers, Map<String, Integer> notePlace) {
        return ids(InterestRanking.choose(RISING, level(), Map.of("C001", "1001", "C002", "1002", "C003", "1003"), 5, 2, POOL, answers,
                notePlace));
    }

    @Test
    void aYesComesFirstThenNotSureOrNotAskedThenNo() {
        // C001's card was answered No, C002's was not asked, C003's Yes
        CardAnswers answers = new CardAnswers(Map.of("1001", -1, "1003", 1), Set.of());

        assertThat(order(answers, Map.of())).containsExactly("C003", "C002", "C001");
        // a Not sure sorts with a card not asked, so the identifier decides between them
        assertThat(order(new CardAnswers(Map.of("1003", 0), Set.of()), Map.of())).containsExactly("C001", "C002", "C003");
    }

    @Test
    void aNoMovesACareerDownAndNeverRemovesIt() {
        CardAnswers answers = new CardAnswers(Map.of("1001", -1, "1002", -1, "1003", -1), Set.of());

        assertThat(order(answers, Map.of())).containsExactly("C001", "C002", "C003");
    }

    @Test
    void aTickPutsACareerFirstAmongThoseWithTheSameAnswer() {
        CardAnswers answers = new CardAnswers(Map.of("1001", 1, "1002", 1, "1003", 1), Set.of("C003"));

        assertThat(order(answers, Map.of())).containsExactly("C003", "C001", "C002");
    }

    @Test
    void theAnswerOutranksATickAndATickOutranksCorrelation() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6),   // the best shape
                occupation("C002", 1, 3, 2, 5, 4, 6), occupation("C003", 3, 1, 4, 2, 6, 5));
        Map<String, String> groups = Map.of("C001", "1001", "C002", "1002", "C003", "1003");

        // C003 has the weakest shape: a Yes lifts it above the rest; the tick lifts C002 above C001 within the unanswered
        CardAnswers answers = new CardAnswers(Map.of("1003", 1), Set.of("C002"));
        assertThat(ids(InterestRanking.choose(RISING, occupations, groups, 5, 2, POOL, answers, Map.of())))
                .containsExactly("C003", "C002", "C001");
    }

    @Test
    void theNotesPlaceSeparatesCareersThatAreOtherwiseLevelAndNothingElse() {
        // all three have the same shape; the note put C003 first and C002 second, and did not place C001
        Map<String, Integer> note = Map.of("C003", 1, "C002", 2);

        assertThat(order(CardAnswers.NONE, note)).containsExactly("C003", "C002", "C001");
        // an answer still outranks the note
        assertThat(order(new CardAnswers(Map.of("1001", 1), Set.of()), note)).containsExactly("C001", "C003", "C002");
    }

    @Test
    void theNoteDecidesOnlyAmongCareersThatAreLevelInAnswerTickAndCorrelation() {
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 3, 2, 5, 4, 6));
        Map<String, String> groups = Map.of("C001", "1001", "C002", "1002", "C003", "1003");
        Map<String, Integer> note = Map.of("C002", 1, "C003", 2);

        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, occupations, groups, 5, 2, POOL, CardAnswers.NONE, note);

        // C002 and C001 share a shape and the note placed C002 higher: the note decided. C003 has another shape: it did not.
        assertThat(ids(listed)).containsExactly("C002", "C001", "C003");
        assertThat(listed.get(0).noteDecided()).isTrue();
        assertThat(listed.get(1).noteDecided()).isFalse();
        assertThat(listed.get(2).noteDecided()).isFalse();
    }

    @Test
    void withoutANoteNothingIsDecidedByIt() {
        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, level(), Map.of("C001", "1001", "C002", "1002", "C003", "1003"),
                5, 2, POOL, CardAnswers.NONE, Map.of());

        assertThat(listed).noneMatch(InterestRanking.Listed::noteDecided);
    }

    @Test
    void theCapStillAppliesAfterTheOrder() {
        // three careers of one unit group, all answered Yes: the cap lets two in and the next unit group's career takes the third place
        List<Occupation> occupations = List.of(occupation("C001", 1, 2, 3, 4, 5, 6), occupation("C002", 1, 2, 3, 4, 5, 6),
                occupation("C003", 1, 2, 3, 4, 5, 6), occupation("C004", 1, 3, 2, 5, 4, 6));
        Map<String, String> groups = Map.of("C001", "2512", "C002", "2512", "C003", "2512", "C004", "2513");

        List<InterestRanking.Listed> listed = InterestRanking.choose(RISING, occupations, groups, 3, 2, POOL,
                new CardAnswers(Map.of("2512", 1), Set.of()), Map.of());

        assertThat(ids(listed)).containsExactly("C001", "C002", "C004");
        assertThat(listed.get(0).answer()).isEqualTo(1);
        assertThat(listed.get(2).answer()).isNull();
    }
}
