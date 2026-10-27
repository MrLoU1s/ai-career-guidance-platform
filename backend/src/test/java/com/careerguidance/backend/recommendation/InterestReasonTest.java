package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.interest.OccupationInterests.Occupation;

/**
 * The reason a career is listed (Decision 83(g)(5)), built by rule from the student's result and the occupation's own high-point
 * codes. It is Decision 83's sentence word for word and names no score, percentage or fit.
 */
class InterestReasonTest {

    private static final int[] INVESTIGATIVE_THEN_CONVENTIONAL = {3, 18, 5, 2, 6, 12};

    @Test
    void theSentenceIsDecision83sWithTheStudentsTwoStrongestAndTheOccupationsTwoHighPoints() {
        Occupation developer = new Occupation("C001", "15-1252.00", "Software Developers",
                new double[] {3.61, 6.05, 2.37, 1.81, 1.87, 5.62}, List.of(InterestType.INVESTIGATIVE, InterestType.CONVENTIONAL));

        assertThat(InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, developer)).isEqualTo(
                "Why it is listed: your strongest interests are investigating: studying and working out answers to problems "
                        + "(Investigative) and organising information, records and procedures (Conventional). The O*NET database, "
                        + "from the United States, rates the closest occupation it describes (Software Developers) highest on "
                        + "investigating: studying and working out answers to problems (Investigative) and organising "
                        + "information, records and procedures (Conventional).");
    }

    @Test
    void anOccupationWithOneHighPointIsNamedByThatOneAlone() {
        Occupation teacher = new Occupation("C040", "25-2031.00", "Secondary School Teachers, Except Special and Career/Technical Education",
                new double[] {2.73, 3.19, 3.77, 7.00, 2.90, 3.61}, List.of(InterestType.SOCIAL));

        assertThat(InterestReason.of(new int[] {12, 4, 3, 2, 6, 5}, teacher)).endsWith("highest on helping: teaching, advising and "
                + "caring for people (Social).").doesNotContain("(Social) and");
    }

    @Test
    void aThirdHighPointIsNotNamedBecauseTheSentenceHasTwoPlaces() {
        Occupation nurse = new Occupation("C003", "29-1141.00", "Registered Nurses", new double[] {3.46, 4.71, 1.34, 5.57, 2.38, 4.75},
                List.of(InterestType.SOCIAL, InterestType.CONVENTIONAL, InterestType.INVESTIGATIVE));

        assertThat(InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, nurse)).endsWith("(Social) and organising information, records "
                + "and procedures (Conventional).");
    }

    @Test
    void theSentenceShowsNoNumberAndNoVerdict() {
        Occupation developer = new Occupation("C001", "15-1252.00", "Software Developers",
                new double[] {3.61, 6.05, 2.37, 1.81, 1.87, 5.62}, List.of(InterestType.INVESTIGATIVE, InterestType.CONVENTIONAL));
        String reason = InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, developer);

        assertThat(reason).doesNotContainPattern("\\d").doesNotContainIgnoringCase("match").doesNotContainIgnoringCase("fit")
                .doesNotContain("%").doesNotContainIgnoringCase("score");
    }

    // ===== Decision 95(d): the facet that lifted the career ========================================================

    private static final Occupation DEVELOPER = new Occupation("C001", "15-1252.00", "Software Developers",
            new double[] {3.61, 6.05, 2.37, 1.81, 1.87, 5.62}, List.of(InterestType.INVESTIGATIVE, InterestType.CONVENTIONAL));

    private static final String C2 = "Your strongest interests are investigating: studying and working out answers to problems "
            + "(Investigative) and organising information, records and procedures (Conventional). The O*NET database, from the United "
            + "States, rates the closest occupation it describes (Software Developers) highest on investigating: studying and working "
            + "out answers to problems (Investigative) and organising information, records and procedures (Conventional).";

    @Test
    void withNoFacetTheReasonIsTheOldSentenceExactly() {
        assertThat(InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, DEVELOPER, null))
                .isEqualTo(InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, DEVELOPER))
                .startsWith("Why it is listed: your strongest interests are ");
    }

    @Test
    void aFacetIsQuotedFirstWithoutItsFullStopAndTheStrongestInterestsSentenceBeginsWithACapital() {
        assertThat(InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, DEVELOPER, "Prefers building new systems to keeping them running."))
                .isEqualTo("Why it is listed: It is among the careers closest to something you kept about the work you enjoy: "
                        + "\u201cPrefers building new systems to keeping them running\u201d. " + C2);
    }

    @Test
    void aCareerMergedFromSeveralOccupationsSaysTheClosestOccupationsInThePlural() {
        Occupation teacher = new Occupation("C036", "25-2055.00+25-2051.00+25-2057.00+25-2056.00",
                "Special Education Teachers, 4 occupations it lists separately", new double[] {2.46, 3.79, 3.81, 7.00, 1.75, 3.41},
                List.of(InterestType.SOCIAL));

        assertThat(teacher.merged()).isTrue();
        assertThat(InterestReason.of(new int[] {12, 4, 3, 2, 6, 5}, teacher)).contains("rates the closest occupations it describes "
                + "(Special Education Teachers, 4 occupations it lists separately) highest on helping: teaching, advising and caring "
                + "for people (Social).").doesNotContain("closest occupation it");
        assertThat(DEVELOPER.merged()).isFalse();
    }

    @Test
    void noVariantShowsAScorePercentageOrFitLabel() {
        for (String facet : new String[] {null, "Wants outdoor, hands-on work with animals"}) {
            assertThat(InterestReason.of(INVESTIGATIVE_THEN_CONVENTIONAL, DEVELOPER, facet)).doesNotContainPattern("\\d")
                    .doesNotContain("%").doesNotContainIgnoringCase("match").doesNotContainIgnoringCase("fit")
                    .doesNotContainIgnoringCase("score");
        }
    }
}
