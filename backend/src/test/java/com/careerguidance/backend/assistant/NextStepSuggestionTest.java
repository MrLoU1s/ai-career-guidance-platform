package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

/** Item J2: the dashboard's one suggestion, by the fixed rules, read for the one student asked about. */
class NextStepSuggestionTest {

    private final ProfileService profiles = mock(ProfileService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private NextStepSuggestion suggestion;

    @BeforeEach
    void aSuggestion() {
        suggestion = new NextStepSuggestion(profiles, jdbc);
    }

    private void profile(String programme, String... skills) {
        when(profiles.view(7L)).thenReturn(new ProfileView(List.of(skills), List.of(),
                programme == null ? null : new CourseHistory(programme, List.of()), List.of()));
    }

    private void topRecommended(List<Map<String, Object>> rows) {
        when(jdbc.queryForList(anyString(), eq(7L))).thenReturn(rows);
    }

    private void reviews(int count) {
        when(jdbc.queryForObject(contains("coaching_runs"), eq(Integer.class), eq(7L))).thenReturn(count);
    }

    private void interviews(int count) {
        when(jdbc.queryForObject(contains("kind = 'INTERVIEW'"), eq(Integer.class), eq(7L))).thenReturn(count);
    }

    @Test
    void aProfileWithNoProgrammeOrNoSkillIsToBeFinishedFirst() {
        profile(null, "Writing");
        assertThat(suggestion.forUser(7L).kind()).isEqualTo(NextStep.START);
        assertThat(suggestion.forUser(7L).target()).isEqualTo(NextStep.ONBOARDING);
        profile("BSc Informatics");
        assertThat(suggestion.forUser(7L).target()).isEqualTo(NextStep.ONBOARDING);
    }

    @Test
    void aCompleteProfileWithNoRecommendationsIsSentToTheRecommendations() {
        profile("BSc Informatics", "Writing");
        topRecommended(List.of());

        assertThat(suggestion.forUser(7L).target()).isEqualTo(NextStep.RECOMMENDATIONS);
    }

    @Test
    void recommendationsAndNoCvReviewSuggestReviewingTheCvForTheTopCareer() {
        profile("BSc Informatics", "Writing");
        topRecommended(List.of(Map.of("career_id", "C014", "title", "Actuary")));
        reviews(0);

        NextStep step = suggestion.forUser(7L);

        assertThat(step.target()).isEqualTo(NextStep.CV_REVIEW);
        assertThat(step.careerId()).isEqualTo("C014");
        assertThat(step.label()).isEqualTo("Coach your CV for Actuary");
    }

    @Test
    void aCvReviewAndNoInterviewPracticeSuggestPractisingAnInterviewForTheTopCareer() {
        profile("BSc Informatics", "Writing");
        topRecommended(List.of(Map.of("career_id", "C014", "title", "Actuary")));
        reviews(1);
        interviews(0);

        NextStep step = suggestion.forUser(7L);

        assertThat(step.kind()).isEqualTo(NextStep.OPEN);
        assertThat(step.target()).isEqualTo(NextStep.INTERVIEW);
        assertThat(step.careerId()).isEqualTo("C014");
        assertThat(step.label()).isEqualTo("Practise an interview for Actuary");
    }

    @Test
    void aStudentWhoHasDoneAllFourHasNoSuggestion() {
        profile("BSc Informatics", "Writing");
        topRecommended(List.of(Map.of("career_id", "C014", "title", "Actuary")));
        reviews(2);
        interviews(1);

        assertThat(suggestion.forUser(7L)).isNull();
    }

    @Test
    void theCvReviewComesBeforeInterviewPractice() {
        profile("BSc Informatics", "Writing");
        topRecommended(List.of(Map.of("career_id", "C014", "title", "Actuary")));
        reviews(0);
        interviews(0);

        assertThat(suggestion.forUser(7L).target()).isEqualTo(NextStep.CV_REVIEW);
    }

    @Test
    void everythingIsReadForTheStudentAskedAbout() {
        profile("BSc Informatics", "Writing");
        topRecommended(List.of());

        suggestion.forUser(7L);

        verify(profiles).view(7L);
        verify(jdbc).queryForList(anyString(), eq(7L));
        verify(profiles, never()).view(eq(8L));
    }
}
