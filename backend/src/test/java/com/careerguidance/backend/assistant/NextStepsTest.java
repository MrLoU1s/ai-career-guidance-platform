package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The buttons under an answer (item A2): which, in what order, and none where a button would mean nothing. */
class NextStepsTest {

    @Test
    void aPlainQuestionWithNoCareerInFocusGetsNoButtons() {
        assertThat(NextSteps.choose(Intent.ASK, null, null)).isEmpty();
        assertThat(NextSteps.choose(Intent.SMALL_TALK, null, null)).isEmpty();
    }

    @Test
    void aCareerInFocusOffersTheCvReviewAndInterviewPracticeForThatCareer() {
        assertThat(NextSteps.choose(Intent.ASK, "C014", "Actuary")).containsExactly(
                new NextStep("OPEN", "CV_REVIEW", "Review my CV for Actuary", "C014"),
                new NextStep("OPEN", "INTERVIEW", "Practise an interview for Actuary", "C014"));
    }

    @Test
    void aMessageAboutPractisingAnInterviewOffersItForTheCareerInFocusOrForNoneAndOfferedOnce() {
        assertThat(NextSteps.choose(Intent.INTERVIEW, null, null)).containsExactly(
                new NextStep("OPEN", "INTERVIEW", "Practise an interview", null));
        assertThat(NextSteps.choose(Intent.INTERVIEW, "C014", "Actuary")).containsExactly(
                new NextStep("OPEN", "INTERVIEW", "Practise an interview for Actuary", "C014"),
                new NextStep("OPEN", "CV_REVIEW", "Review my CV for Actuary", "C014"));
    }

    @Test
    void theInterviewButtonOpensTheModuleAndStartsNothing() {
        assertThat(NextSteps.choose(Intent.INTERVIEW, "C014", "Actuary")).extracting(NextStep::kind).containsOnly("OPEN");
    }

    @Test
    void aMessageAboutRecommendationsTheCvOrTheProfileOffersThatModule() {
        assertThat(NextSteps.choose(Intent.RECOMMEND, null, null)).containsExactly(
                new NextStep("OPEN", "RECOMMENDATIONS", "See my recommendations", null));
        assertThat(NextSteps.choose(Intent.CV_HELP, null, null)).containsExactly(
                new NextStep("OPEN", "CV_REVIEW", "Review my CV", null));
        assertThat(NextSteps.choose(Intent.EXPLORE, null, null)).containsExactly(
                new NextStep("OPEN", "PROFILE", "Open my profile", null));
        assertThat(NextSteps.choose(Intent.PROFILE_UPDATE, null, null)).extracting(NextStep::target)
                .containsExactly("PROFILE");
    }

    @Test
    void theCvReviewIsOfferedOnceAndWithTheCareerWhenOneIsInFocus() {
        assertThat(NextSteps.choose(Intent.CV_HELP, "C001", "Software Engineer")).containsExactly(
                new NextStep("OPEN", "CV_REVIEW", "Review my CV for Software Engineer", "C001"),
                new NextStep("OPEN", "INTERVIEW", "Practise an interview for Software Engineer", "C001"));
        assertThat(NextSteps.choose(Intent.RECOMMEND, "C001", "Software Engineer")).extracting(NextStep::target)
                .containsExactly("RECOMMENDATIONS", "CV_REVIEW", "INTERVIEW");
    }

    // --- Item X2 / Decision 66(g): "Tell me more" ----------------------------------------------------------

    @Test
    void tellMeMoreComesFirstAndOnlyWhenTheCallerSaysTheAnswerMayHaveIt() {
        assertThat(NextSteps.choose(Intent.ASK, null, null, true)).containsExactly(
                new NextStep("MORE", "MORE", "Tell me more", null));
        assertThat(NextSteps.choose(Intent.ASK, "C014", "Actuary", true)).extracting(NextStep::kind, NextStep::target)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("MORE", "MORE"),
                        org.assertj.core.groups.Tuple.tuple("OPEN", "CV_REVIEW"),
                        org.assertj.core.groups.Tuple.tuple("OPEN", "INTERVIEW"));
        assertThat(NextSteps.choose(Intent.ASK, "C014", "Actuary", false)).extracting(NextStep::kind)
                .containsExactly("OPEN", "OPEN");
        assertThat(NextSteps.choose(Intent.ASK, null, null)).as("the three-argument form never offers it").isEmpty();
    }

    @Test
    void tellMeMoreNeverPushesAnOtherButtonPastThree() {
        assertThat(NextSteps.choose(Intent.RECOMMEND, "C001", "Software Engineer", true)).extracting(NextStep::target)
                .containsExactly("MORE", "RECOMMENDATIONS", "CV_REVIEW");
    }

    @Test
    void aStudentInDistressGetsNoTellMeMoreEither() {
        assertThat(NextSteps.choose(Intent.DISTRESS, null, null, true)).isEmpty();
    }

    @Test
    void aStudentInDistressGetsNoButtonsWhateverElseIsTrue() {
        assertThat(NextSteps.choose(Intent.DISTRESS, "C014", "Actuary")).isEmpty();
    }

    @Test
    void aButtonSurvivesStorageAndAnUnknownStoredEntryIsLeftOut() {
        NextStep step = new NextStep("OPEN", "CV_REVIEW", "Review my CV for Actuary", "C014");

        assertThat(NextStep.from(step.toMap())).isEqualTo(step);
        assertThat(NextStep.from(Map.of("kind", "OPEN"))).isNull();
        assertThat(NextStep.from("text")).isNull();
        assertThat(List.of(step.toMap())).hasSize(1);
    }
}
