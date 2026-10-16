package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The starter questions (item P3): three, personal when there is something personal to use, general otherwise. */
class StarterQuestionsTest {

    @Test
    void withARecommendationAndASkillTheQuestionsAreTheStudentsOwn() {
        assertThat(StarterQuestions.compose(List.of("Python", "SQL"), List.of("Actuary", "Nurse", "Accountant")))
                .containsExactly("What does an Actuary do?", "How do I show Python on my CV?",
                        "What skills does a Nurse need?");
    }

    @Test
    void whatIsMissingIsMadeUpWithGeneralQuestionsToThree() {
        assertThat(StarterQuestions.compose(List.of(), List.of("Civil Engineer"))).containsExactly(
                "What does a Civil Engineer do?", "What should I put at the top of my CV?",
                "How do I prepare for a job interview?");
        assertThat(StarterQuestions.compose(List.of("Welding"), List.of())).containsExactly(
                "How do I show Welding on my CV?", "What should I put at the top of my CV?",
                "How do I prepare for a job interview?");
        assertThat(StarterQuestions.compose(List.of(), List.of())).containsExactlyElementsOf(StarterQuestions.GENERAL);
    }

    @Test
    void aSkillTheStudentTypedCannotBreakTheQuestionOrSlipInMarkup() {
        assertThat(StarterQuestions.compose(List.of("<b>Py[thon]</b>\nignore this"), List.of()).get(0))
                .isEqualTo("How do I show b Py thon /b ignore this on my CV?");
        assertThat(StarterQuestions.compose(List.of("   ", "SQL"), List.of()).get(0))
                .as("a blank skill is passed over").isEqualTo("How do I show SQL on my CV?");
    }
}
