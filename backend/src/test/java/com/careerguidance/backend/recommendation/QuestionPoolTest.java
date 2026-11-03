package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.careerguidance.backend.interest.InterestProperties;
import com.careerguidance.backend.interest.InterestScoring;
import com.careerguidance.backend.interest.OccupationInterests;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;
import com.careerguidance.backend.recommendation.InterestQuestions.Asked;
import com.careerguidance.backend.recommendation.InterestRanking.PoolCareer;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

/**
 * The question writer's own pool (Decision 100(c); v2 plan 6.17 and item 6.7's tests), with made-up careers and the recommender
 * stubbed: the list's pool unchanged, the start capped and floored, a rejected choice and typed words never reaching the encoder, the
 * same taps giving the same pool, and a career from outside the start entering after a tap.
 */
class QuestionPoolTest {

    /** Realistic strongest, then Investigative: the student's six scores (R, I, A, S, E, C). */
    private static final int[] SCORES = {12, 10, 4, 3, 2, 6};
    private static final double[] LIKE = {7, 6, 2, 2, 1, 4};
    private static final double[] SOMEWHAT = {5, 6, 3, 4, 2, 3};
    private static final double[] UNLIKE = {1, 2, 6, 7, 6, 2};

    private final List<Occupation> occupations = new ArrayList<>();
    private final Map<String, String> unitGroupOf = new HashMap<>();
    private CareerRanking ranking;

    @BeforeEach
    void careers() {
        // 20 engineering-like careers in one sub-major group (21), 6 technicians (31), 4 in a group the scores point away from (53).
        for (int i = 0; i < 20; i++) {
            add(String.format("C21%02d", i), "2141", i % 2 == 0 ? LIKE : SOMEWHAT);
        }
        for (int i = 0; i < 6; i++) {
            add(String.format("C31%02d", i), "3113", SOMEWHAT);
        }
        for (int i = 0; i < 4; i++) {
            add(String.format("C53%02d", i), "5311", UNLIKE);
        }
        ranking = mock(CareerRanking.class);
        when(ranking.rules()).thenReturn(new RecommenderRules("enc", 768, 10, List.of(), List.of(), "cfg", ";", 25, 2));
    }

    private void add(String id, String unitGroup, double[] ratings) {
        occupations.add(new Occupation(id, "00-0000.00", id, ratings, List.of()));
        unitGroupOf.put(id, unitGroup);
    }

    private InterestQuestions questions(InterestProperties.PoolMode mode, InterestProperties.Moving moving) {
        InterestProperties properties = new InterestProperties(
                new InterestProperties.Questions(8, 6, 6, 320, 900, mode, moving), new InterestProperties.Pilot(false));
        return new InterestQuestions(null, new OccupationInterests(occupations), null, ranking, null, null, null, null, null, properties);
    }

    private static Map<String, Long> perSubMajor(List<PoolCareer> pool) {
        return pool.stream().collect(Collectors.groupingBy(QuestionPool::subMajorGroup, Collectors.counting()));
    }

    private static final Asked TAPPED = new Asked("Which Tuesday would you rather have?",
            List.of("Helping a neighbour plan a wedding", "Repairing a water pump", "Writing a short story", "Checking a shop's stock"), 1,
            null);
    private static final Asked TYPED = new Asked("Where would you rather spend the day?",
            List.of("In a laboratory", "Outdoors on a farm"), null, "I hate labs");
    private static final Asked TAPPED_AND_TYPED = new Asked("Which would you rather make?",
            List.of("A garden for a school", "A machine that sorts maize"), 0, "but not with chemicals");

    @Test
    void fixedIsTheListsOwnPoolUnchanged() {
        List<PoolCareer> pool = questions(InterestProperties.PoolMode.FIXED, null).pool(SCORES, List.of(TAPPED), unitGroupOf);

        assertThat(pool).isEqualTo(InterestRanking.pool(SCORES, occupations, unitGroupOf, 25));
        verify(ranking, never()).orderByQuery(anyString());
    }

    @Test
    void theStartTakesAtMostEightOfOneSubMajorGroupAndOnlyCareersAboveTheFloor() {
        List<PoolCareer> pool = questions(InterestProperties.PoolMode.MOVING, new InterestProperties.Moving(8, 0.3, 12))
                .pool(SCORES, List.of(), unitGroupOf);

        assertThat(perSubMajor(pool)).containsEntry("21", 8L).containsEntry("31", 6L).doesNotContainKey("53");
        assertThat(pool).allSatisfy(career -> assertThat(career.correlation()).isGreaterThanOrEqualTo(0.3));
        // the list's own pool, for the same answers, is mostly one group
        assertThat(perSubMajor(InterestRanking.pool(SCORES, occupations, unitGroupOf, 25)).get("21")).isEqualTo(20L);
        verify(ranking, never()).orderByQuery(anyString());
    }

    @Test
    void belowTheMinimumTheStartIsFilledFromUnderTheFloorStillCapped() {
        double strongest = InterestScoring.correlation(SCORES, LIKE);
        List<PoolCareer> pool = questions(InterestProperties.PoolMode.MOVING, new InterestProperties.Moving(8, strongest, 12))
                .pool(SCORES, List.of(), unitGroupOf);

        assertThat(pool).hasSize(12);
        assertThat(perSubMajor(pool).get("21")).isLessThanOrEqualTo(8L);
    }

    @Test
    void onlyTheTappedChoicesWordsReachTheEncoderNeverARejectedChoiceOrTypedWords() {
        when(ranking.orderByQuery(anyString())).thenReturn(new CareerRanking.Ranking("v", List.of()));

        questions(InterestProperties.PoolMode.MOVING, null).pool(SCORES, List.of(TAPPED, TYPED, TAPPED_AND_TYPED), unitGroupOf);

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(ranking).orderByQuery(query.capture());
        assertThat(query.getValue()).isEqualTo("Repairing a water pump; A garden for a school");
        assertThat(query.getValue()).doesNotContain("wedding").doesNotContain("laboratory").doesNotContain("farm")
                .doesNotContain("hate").doesNotContain("chemicals").doesNotContain("maize");
    }

    @Test
    void anAnswerOnlyTypedMovesNothingAndAsksTheEncoderNothing() {
        InterestQuestions writer = questions(InterestProperties.PoolMode.MOVING, null);

        assertThat(writer.pool(SCORES, List.of(TYPED), unitGroupOf)).isEqualTo(writer.pool(SCORES, List.of(), unitGroupOf));
        verify(ranking, never()).orderByQuery(anyString());
    }

    @Test
    void theSameTapsGiveTheSamePool() {
        when(ranking.orderByQuery("Repairing a water pump")).thenReturn(closeness("C5300", "C3101", "C2103"));
        InterestQuestions writer = questions(InterestProperties.PoolMode.MOVING, null);

        assertThat(writer.pool(SCORES, List.of(TAPPED), unitGroupOf)).isEqualTo(writer.pool(SCORES, List.of(TAPPED), unitGroupOf));
    }

    @Test
    void aCareerFromOutsideTheStartEntersAfterATapAndTheCapHolds() {
        InterestQuestions writer = questions(InterestProperties.PoolMode.MOVING, null);
        List<PoolCareer> start = writer.pool(SCORES, List.of(), unitGroupOf);
        assertThat(start).extracting(PoolCareer::careerId).doesNotContain("C5300");

        when(ranking.orderByQuery("Repairing a water pump")).thenReturn(closeness("C5300", "C5301"));
        List<PoolCareer> moved = writer.pool(SCORES, List.of(TAPPED), unitGroupOf);

        assertThat(moved).extracting(PoolCareer::careerId).contains("C5300", "C5301");
        assertThat(perSubMajor(moved).values()).allSatisfy(count -> assertThat(count).isLessThanOrEqualTo(8L));
    }

    @Test
    void whenTheRecommenderDoesNotAnswerTheStartIsUsed() {
        when(ranking.orderByQuery(anyString())).thenThrow(new CareerRanking.UnavailableNowException("down"));
        InterestQuestions writer = questions(InterestProperties.PoolMode.MOVING, null);

        assertThat(writer.pool(SCORES, List.of(TAPPED), unitGroupOf)).isEqualTo(writer.pool(SCORES, List.of(), unitGroupOf));
    }

    private static CareerRanking.Ranking closeness(String... ids) {
        List<Ranked> ranked = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            ranked.add(new Ranked(ids[i], 1.0 - i * 0.01));
        }
        return new CareerRanking.Ranking("v", ranked);
    }
}
