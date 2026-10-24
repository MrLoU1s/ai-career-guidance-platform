package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.CardAnswers;
import com.careerguidance.backend.recommendation.InterestRanking.PoolCareer;
import com.careerguidance.backend.recommendation.InterestSelection.Kind;
import com.careerguidance.backend.recommendation.InterestSelection.Limits;
import com.careerguidance.backend.recommendation.InterestSelection.Step;

/**
 * Which card comes next (Decision 89(b)), on invented pools so each part of the rule is shown on its own: the first three cards come
 * from three different KeSCO sub-major groups; each next card is the first unasked unit group of the current first five, then of
 * places 6 to 10; the cards stop at six asked with the first five settled, with nothing unasked in the first ten, at eight, or on
 * Finish now (also before the first card); a title card follows for a unit group answered Yes that has more careers in the pool than
 * the cap lets into a list, in the order of the current first five, at most two.
 */
class InterestSelectionTest {

    private static final Limits LIMITS = new Limits(8, 2, 3, 6);
    private static final int TOP_N = 5;
    private static final int CAP = 2;

    private static PoolCareer career(String id, String unitGroup, double correlation) {
        return new PoolCareer(id, unitGroup, correlation);
    }

    /** Twelve careers in ten unit groups of five sub-major groups (25, 26, 22, 31, 41), each unit group with one or two careers. */
    private static List<PoolCareer> pool() {
        return List.of(career("C01", "2511", .99), career("C02", "2511", .98), career("C03", "2512", .97), career("C04", "2611", .96),
                career("C05", "2611", .95), career("C06", "2211", .94), career("C07", "2212", .93), career("C08", "3111", .92),
                career("C09", "3112", .91), career("C10", "3113", .90), career("C11", "4111", .89), career("C12", "4112", .88));
    }

    private static Set<String> groupsOf(List<PoolCareer> pool) {
        Set<String> groups = new HashSet<>();
        pool.forEach(c -> groups.add(c.unitGroup()));
        return groups;
    }

    private static Step next(List<PoolCareer> pool, Map<String, Integer> answers, List<String> asked, List<String> titled,
            Set<String> ticked, boolean finish) {
        return InterestSelection.next(pool, new CardAnswers(answers, ticked), asked, titled, groupsOf(pool), finish, LIMITS, TOP_N, CAP);
    }

    /** Asks every card the rule asks, answering each with {@code answer}; returns the unit groups in the order asked. */
    private static List<String> walk(List<PoolCareer> pool, Function<String, Integer> answer) {
        Map<String, Integer> answers = new HashMap<>();
        List<String> asked = new ArrayList<>();
        for (int guard = 0; guard < 30; guard++) {
            Step step = next(pool, answers, asked, List.of(), Set.of(), false);
            if (step.kind() != Kind.TASK) {
                return asked;
            }
            asked.add(step.unitGroup());
            answers.put(step.unitGroup(), answer.apply(step.unitGroup()));
        }
        throw new AssertionError("the cards did not stop");
    }

    // ===== the first three cards ===================================================================================

    @Test
    void theFirstThreeCardsAreTheUnitGroupsOfTheHighestCareerOfEachOfTheFirstThreeSubMajorGroups() {
        List<String> asked = walk(pool(), group -> 0);

        // 25 (C01: 2511), then 26 (C04: 2611; C02 and C03 are in 25 again), then 22 (C06: 2211)
        assertThat(asked.subList(0, 3)).containsExactly("2511", "2611", "2211");
    }

    @Test
    void fewerThanThreeSubMajorGroupsGiveFewerFirstCardsAndTheRuleForTheNextCardTakesOver() {
        List<PoolCareer> pool = List.of(career("C01", "2511", .99), career("C02", "2512", .98), career("C03", "2611", .97),
                career("C04", "2612", .96));

        List<String> asked = walk(pool, group -> 0);

        // two sub-major groups: 2511 and 2611 first, then the first unasked unit group of the first five
        assertThat(asked).containsExactly("2511", "2611", "2512", "2612");
    }

    // ===== each next card ==========================================================================================

    @Test
    void eachNextCardIsTheFirstUnaskedUnitGroupOfTheCurrentFirstFiveThenOfPlacesSixToTen() {
        List<String> asked = walk(pool(), group -> 0);

        // after the first three: the first five are C01, C02 (2511), C03 (2512), C04, C05 (2611), so 2512 is next; then all five are
        // asked, so places 6 to 10: C06 (2211, asked), C07 (2212), then C08 (3111)
        assertThat(asked.subList(3, 6)).containsExactly("2512", "2212", "3111");
    }

    @Test
    void aNoMovesTheNextCardBecauseTheFirstFiveAreTheCurrentOnes() {
        // 2511 answered No drops C01 and C02 to the bottom of the order: the first five are then C03, C04, C05, C06, C07
        Map<String, Integer> answers = new HashMap<>(Map.of("2511", -1));
        List<String> asked = new ArrayList<>(List.of("2511"));

        Step step = next(pool(), answers, asked, List.of(), Set.of(), false);

        // the second of the first three cards is still the sub-major group 26's
        assertThat(step.unitGroup()).isEqualTo("2611");
        answers.put("2611", 0);
        asked.add("2611");
        answers.put("2211", 0);
        asked.add("2211");
        // now the first five are C03 (2512), C04, C05 (2611), C06 (2211), C07 (2212): 2512 comes first
        assertThat(next(pool(), answers, asked, List.of(), Set.of(), false).unitGroup()).isEqualTo("2512");
    }

    // ===== when the cards stop =====================================================================================

    @Test
    void theCardsStopAtSixWhenEveryUnitGroupOfTheFirstFiveIsYesOrNotSure() {
        List<String> asked = walk(pool(), group -> 0);

        assertThat(asked).hasSize(6).containsExactly("2511", "2611", "2211", "2512", "2212", "3111");
    }

    @Test
    void fewerThanSixAreNeverStoppedForTheFirstFiveBeingSettled() {
        // five asked, every unit group of the first five answered Yes: the sixth is still asked
        Map<String, Integer> answers = new HashMap<>(Map.of("2511", 1, "2611", 1, "2211", 1, "2512", 1, "2212", 1));
        List<String> asked = List.of("2511", "2611", "2211", "2512", "2212");

        assertThat(next(pool(), answers, asked, List.of(), Set.of(), false).kind()).isEqualTo(Kind.TASK);
    }

    @Test
    void aNoInTheFirstFiveKeepsTheCardsGoingPastSix() {
        // every card is answered No: the first five keep changing and a card is asked until the limit of eight
        List<String> asked = walk(pool(), group -> -1);

        assertThat(asked).hasSize(8);
    }

    @Test
    void theCardsStopWhenNoUnitGroupInTheFirstTenIsUnasked() {
        List<PoolCareer> pool = List.of(career("C01", "2511", .99), career("C02", "2611", .98), career("C03", "2211", .97));

        List<String> asked = walk(pool, group -> -1);

        // three unit groups in all: after three cards nothing in the first ten is left to ask
        assertThat(asked).hasSize(3);
    }

    @Test
    void theCardsStopAtEightTaskCards() {
        List<String> asked = walk(pool(), group -> -1);

        assertThat(asked).hasSize(LIMITS.maxTask());
        Map<String, Integer> answers = new HashMap<>();
        asked.forEach(group -> answers.put(group, -1));
        assertThat(next(pool(), answers, asked, List.of(), Set.of(), false).kind()).isNotEqualTo(Kind.TASK);
    }

    @Test
    void finishNowEndsTheCardsAtOnceAndAlsoBeforeTheFirst() {
        assertThat(next(pool(), Map.of(), List.of(), List.of(), Set.of(), true).kind()).isEqualTo(Kind.DONE);
        assertThat(next(pool(), Map.of("2511", 0), List.of("2511"), List.of(), Set.of(), true).kind()).isEqualTo(Kind.DONE);
        // while without it the same state asks another
        assertThat(next(pool(), Map.of("2511", 0), List.of("2511"), List.of(), Set.of(), false).kind()).isEqualTo(Kind.TASK);
    }

    @Test
    void anEmptyPoolHasNoCards() {
        assertThat(next(List.of(), Map.of(), List.of(), List.of(), Set.of(), false).kind()).isEqualTo(Kind.DONE);
    }

    @Test
    void aUnitGroupWithNoCardIsNeverAskedAndCountsAsSettled() {
        Set<String> cardGroups = new HashSet<>(groupsOf(pool()));
        cardGroups.remove("2511");

        Step step = InterestSelection.next(pool(), CardAnswers.NONE, List.of(), List.of(), cardGroups, false, LIMITS, TOP_N, CAP);

        // 2511 holds the highest career but has no card: its sub-major group's first card is that of the highest career with a card
        assertThat(step.unitGroup()).isEqualTo("2512");
    }

    // ===== the title cards =========================================================================================

    /** Three careers of one unit group, which the cap of two cannot all list, then others. */
    private static List<PoolCareer> crowded() {
        return List.of(career("C01", "2511", .99), career("C02", "2511", .98), career("C03", "2511", .97), career("C04", "2611", .96),
                career("C05", "2211", .95), career("C06", "2212", .94), career("C07", "2612", .93));
    }

    @Test
    void aUnitGroupAnsweredYesWithMoreCareersThanTheCapLetsInGetsATitleCardListingThemInPoolOrder() {
        Step step = next(crowded(), Map.of("2511", 1), List.of("2511"), List.of(), Set.of(), true);

        assertThat(step.kind()).isEqualTo(Kind.TITLE);
        assertThat(step.unitGroup()).isEqualTo("2511");
        assertThat(step.careers()).containsExactly("C01", "C02", "C03");
    }

    @Test
    void noTitleCardForAYesWhoseCareersAllFitOrForAnAnswerThatIsNotYes() {
        // 2511 holds two careers here: the cap lets both in, so there is nothing to choose between
        List<PoolCareer> fits = List.of(career("C01", "2511", .99), career("C02", "2511", .98), career("C04", "2611", .96));

        assertThat(next(fits, Map.of("2511", 1), List.of("2511"), List.of(), Set.of(), true).kind()).isEqualTo(Kind.DONE);
        assertThat(next(crowded(), Map.of("2511", 0), List.of("2511"), List.of(), Set.of(), true).kind()).isEqualTo(Kind.DONE);
        assertThat(next(crowded(), Map.of("2511", -1), List.of("2511"), List.of(), Set.of(), true).kind()).isEqualTo(Kind.DONE);
    }

    @Test
    void aTitleCardIsShownOnceAndTheTaskCardsComeFirstUnlessTheStudentFinishedNow() {
        // the task cards are not over: the next card is a task card, not the title card
        assertThat(next(crowded(), Map.of("2511", 1), List.of("2511"), List.of(), Set.of(), false).kind()).isEqualTo(Kind.TASK);
        // once shown, the title card is not shown again
        assertThat(next(crowded(), Map.of("2511", 1), List.of("2511"), List.of("2511"), Set.of(), true).kind()).isEqualTo(Kind.DONE);
    }

    @Test
    void atMostTwoTitleCardsAndInTheOrderOfTheCurrentFirstFive() {
        List<PoolCareer> pool = List.of(career("C01", "2511", .99), career("C02", "2511", .98), career("C03", "2511", .97),
                career("C04", "2611", .96), career("C05", "2611", .95), career("C06", "2611", .94), career("C07", "2211", .93),
                career("C08", "2211", .92), career("C09", "2211", .91), career("C10", "3111", .90));
        Map<String, Integer> answers = Map.of("2511", 1, "2611", 1, "2211", 1);
        List<String> asked = List.of("2511", "2611", "2211");

        Step first = next(pool, answers, asked, List.of(), Set.of(), true);
        Step second = next(pool, answers, asked, List.of(first.unitGroup()), Set.of(), true);
        Step third = next(pool, answers, asked, List.of(first.unitGroup(), second.unitGroup()), Set.of(), true);

        // all three groups are Yes with three careers; the first five are C01, C02, C04, C05, C07, so 2511, then 2611
        assertThat(first.unitGroup()).isEqualTo("2511");
        assertThat(second.unitGroup()).isEqualTo("2611");
        assertThat(third.kind()).isEqualTo(Kind.DONE);
    }

    @Test
    void theSecondTitleCardFollowsTheFirstWhateverWasTickedOnIt() {
        List<PoolCareer> pool = List.of(career("C01", "2511", .99), career("C02", "2511", .98), career("C03", "2511", .97),
                career("C04", "2611", .96), career("C05", "2611", .95), career("C06", "2611", .94), career("C07", "2211", .93));
        Map<String, Integer> answers = Map.of("2511", 1, "2611", 1);

        // after the title card of 2511, with C03 ticked on it, 2611's card follows
        Step second = next(pool, answers, List.of("2511", "2611"), List.of("2511"), Set.of("C03"), true);

        assertThat(second.kind()).isEqualTo(Kind.TITLE);
        assertThat(second.unitGroup()).isEqualTo("2611");
        assertThat(second.careers()).containsExactly("C04", "C05", "C06");
    }
}
