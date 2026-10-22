package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.RealDatasets;

import tools.jackson.databind.json.JsonMapper;

/**
 * How the interest check is scored and compared (Decision 83(b), (c)): plain arithmetic, so these tests need no database and no
 * model. The instrument is the real one, read from the datasets folder.
 */
class InterestScoringTest {

    private static final InterestItems INSTRUMENT = InterestItems.load(RealDatasets.DIR, JsonMapper.builder().build());

    private static int[] answersOf(int value) {
        int[] answers = new int[InterestItems.ITEMS];
        Arrays.fill(answers, value);
        return answers;
    }

    @Test
    void aTypesScoreIsTheSumOfItsFiveAnswersFromZeroToTwenty() {
        // like (3) every Social item and strongly like (4) every Investigative one; everything else strongly dislike (0)
        int[] answers = answersOf(0);
        for (InterestItems.Item item : INSTRUMENT.items()) {
            if (item.type() == InterestType.SOCIAL) {
                answers[item.position() - 1] = 3;
            } else if (item.type() == InterestType.INVESTIGATIVE) {
                answers[item.position() - 1] = 4;
            }
        }

        // the order is O*NET's: Realistic, Investigative, Artistic, Social, Enterprising, Conventional
        assertThat(InterestScoring.score(INSTRUMENT.items(), answers)).containsExactly(0, 20, 0, 15, 0, 0);
    }

    @Test
    void anAnswerCountsByTheItemsOwnTypeNotByItsPlaceInTheList() {
        int[] answers = answersOf(0);
        answers[0] = 4; // item 1 is a Realistic item
        answers[5] = 2; // item 6 is a Conventional one

        assertThat(InterestScoring.score(INSTRUMENT.items(), answers)).containsExactly(4, 0, 0, 0, 0, 2);
    }

    @Test
    void aStudentWhoAnswersEveryItemTheSameHasAFlatProfileAndSoDoesOneWithSixEqualSums() {
        for (int value = 0; value <= 4; value++) {
            int[] scores = InterestScoring.score(INSTRUMENT.items(), answersOf(value));
            assertThat(scores).containsOnly(value * 5);
            assertThat(InterestScoring.flat(scores)).as("every answer " + value).isTrue();
        }
        assertThat(InterestScoring.flat(new int[] {7, 7, 7, 7, 7, 7})).isTrue();
        assertThat(InterestScoring.flat(new int[] {7, 7, 7, 7, 7, 8})).isFalse();
    }

    @Test
    void answersThatAreTooFewOrOutsideTheFiveChoicesAreRefused() {
        assertThatThrownBy(() -> InterestScoring.score(INSTRUMENT.items(), new int[29])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> InterestScoring.score(INSTRUMENT.items(), new int[31])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> InterestScoring.score(INSTRUMENT.items(), null)).isInstanceOf(IllegalArgumentException.class);
        int[] five = answersOf(1);
        five[3] = 5;
        assertThatThrownBy(() -> InterestScoring.score(INSTRUMENT.items(), five)).isInstanceOf(IllegalArgumentException.class);
        int[] negative = answersOf(1);
        negative[3] = -1;
        assertThatThrownBy(() -> InterestScoring.score(INSTRUMENT.items(), negative)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theTwoStrongestTypesAreNamedAndThreeWhenTheSecondAndThirdTie() {
        assertThat(InterestScoring.leaning(new int[] {3, 18, 5, 2, 6, 12})).containsExactly(InterestType.INVESTIGATIVE,
                InterestType.CONVENTIONAL);
        // the second and third tie: three are named
        assertThat(InterestScoring.leaning(new int[] {12, 10, 10, 2, 1, 0})).containsExactly(InterestType.REALISTIC,
                InterestType.INVESTIGATIVE, InterestType.ARTISTIC);
        // the first two tie and the third is lower: two, in O*NET's order
        assertThat(InterestScoring.leaning(new int[] {5, 14, 3, 14, 2, 1})).containsExactly(InterestType.INVESTIGATIVE,
                InterestType.SOCIAL);
        // all three of the top tie: three
        assertThat(InterestScoring.leaning(new int[] {9, 9, 9, 2, 1, 0})).hasSize(3);
    }

    @Test
    void theStrongestTwoAreTheSameListCutAtTwo() {
        assertThat(InterestScoring.strongest(new int[] {12, 10, 10, 2, 1, 0})).containsExactly(InterestType.REALISTIC,
                InterestType.INVESTIGATIVE);
    }

    @Test
    void theCorrelationComparesShapesNotLevels() {
        int[] scores = {1, 2, 3, 4, 5, 6};
        // the same shape at a higher level, and at a much larger scale
        assertThat(InterestScoring.correlation(scores, new double[] {2, 4, 6, 8, 10, 12})).isCloseTo(1.0, within(1e-12));
        assertThat(InterestScoring.correlation(scores, new double[] {5.5, 5.6, 5.7, 5.8, 5.9, 6.0})).isCloseTo(1.0, within(1e-9));
        // the opposite shape
        assertThat(InterestScoring.correlation(scores, new double[] {6, 5, 4, 3, 2, 1})).isCloseTo(-1.0, within(1e-12));
        // worked by hand: covariance 15.5 over variance 17.5 on each side
        assertThat(InterestScoring.correlation(scores, new double[] {1, 3, 2, 5, 4, 6})).isCloseTo(15.5 / 17.5, within(1e-12));
    }

    @Test
    void aProfileWithNoShapeHasNoCorrelationWithAnything() {
        assertThat(InterestScoring.correlation(new int[] {10, 10, 10, 10, 10, 10}, new double[] {1, 2, 3, 4, 5, 6})).isNaN();
        assertThat(InterestScoring.correlation(new int[] {1, 2, 3, 4, 5, 6}, new double[] {3.1, 3.1, 3.1, 3.1, 3.1, 3.1})).isNaN();
    }

    @Test
    void theSixTypesCarryTheWordsOfDecision83() {
        assertThat(Arrays.stream(InterestType.values()).map(InterestType::label).toList()).containsExactly(
                "hands-on work with tools, machines, plants or animals (Realistic)",
                "investigating: studying and working out answers to problems (Investigative)",
                "creating: designing and expressing ideas (Artistic)",
                "helping: teaching, advising and caring for people (Social)",
                "leading and persuading: starting, managing and selling (Enterprising)",
                "organising information, records and procedures (Conventional)");
        assertThat(Arrays.stream(InterestType.values()).map(t -> String.valueOf(t.code())).toList())
                .isEqualTo(List.of("R", "I", "A", "S", "E", "C"));
    }
}
