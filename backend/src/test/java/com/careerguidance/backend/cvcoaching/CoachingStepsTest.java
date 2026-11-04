package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The project step's and the rewrite step's plain-text rules (Decisions 100(d), (e) and 106), on the cases the real-model pass of
 * Sprint 7A found: the item ids the model sees never reach the student, a project names what it builds on, and a rewrite's
 * additions are listed as written and only when they are new.
 */
class CoachingStepsTest {

    private static final List<String[]> ITEMS = List.of(new String[] {"programme", "BSc Statistics"},
            new String[] {"module", "Regression analysis"}, new String[] {"module", "Survey sampling"});

    @Test
    void theItemIdsTheModelSeesAreTakenOutOfTheLinkSentence() {
        assertThat(CoachingSteps.withoutIds("It applies the regression analysis from S2 to real county spending data.", ITEMS))
                .isEqualTo("It applies the regression analysis to real county spending data.");
        assertThat(CoachingSteps.withoutIds("It builds on the Public finance module (S2) by turning its concepts into a brief.", ITEMS))
                .isEqualTo("It builds on the Public finance module by turning its concepts into a brief.");
        assertThat(CoachingSteps.withoutIds("S3 is where it starts: a proper sample.", ITEMS))
                .isEqualTo("Survey sampling is where it starts: a proper sample.");
        assertThat(CoachingSteps.withoutIds("It uses SQL and the S-curve of spending.", ITEMS)).isEqualTo("It uses SQL and the S-curve of spending.");
    }

    @Test
    void aProjectNamesWhatItBuildsOnByAnOwnWordOrAShortName() {
        assertThat(CoachingSteps.names("Regression analysis", "It applies regression to county spending.")).isTrue();
        assertThat(CoachingSteps.names("Survey sampling", "A sampled questionnaire of county officers.")).isTrue();
        assertThat(CoachingSteps.names("R", "Built in R with tidy data.")).isTrue();
        assertThat(CoachingSteps.names("BSc Statistics", "A good project for any student who wants one.")).isFalse();
        assertThat(CoachingSteps.names("Third-year student with data experience", "Students with data experience build this.")).isFalse();
    }

    @Test
    void aRewritesAdditionsAreListedAsWrittenAndOnlyWhenNew() {
        String original = "- Taught basic computer skills to secondary school students on Saturdays using QR codes";
        // the pass's false additions: a plural, a hyphen, and a term inside a longer word
        assertThat(CoachingSteps.asWritten(List.of("saturday", "qr-code"), "Taught students in weekly Saturday sessions with QR-code sign-in",
                original)).isEmpty();
        assertThat(CoachingSteps.asWritten(List.of("postgresql", "sql"), "Built it on PostgreSQL.", "Built a web app.")).containsExactly("PostgreSQL");
        // a real addition, as the rewrite writes it
        assertThat(CoachingSteps.asWritten(List.of("40%", "safaricom"), "Cut errors by 40% at Safaricom.", "Helped with reports."))
                .containsExactly("40%", "Safaricom");
    }
}
