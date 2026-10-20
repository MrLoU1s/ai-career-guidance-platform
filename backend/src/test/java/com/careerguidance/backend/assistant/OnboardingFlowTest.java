package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G1: the conversational onboarding. Its steps, that every answer comes back as a card to be pressed and nothing is
 * saved by the flow, that a question can be skipped and the flow left, and that it makes no model call (it has no model to call).
 */
class OnboardingFlowTest {

    private static final long STUDENT = 7L;

    private final ProfileService profiles = mock(ProfileService.class);
    private final SkillSuggestions skills = mock(SkillSuggestions.class);
    private OnboardingFlow flow;

    @BeforeEach
    void aFlowForAStudentWithAnEmptyProfile() {
        flow = new OnboardingFlow(skills, profiles, RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build()));
        when(profiles.view(STUDENT)).thenReturn(new ProfileView(List.of(), List.of(), null, List.of()));
    }

    private TurnContext turn(String said, String step) {
        ConversationState state = ConversationState.empty().inFlow(OnboardingFlow.NAME, step, null);
        return new TurnContext(STUDENT, 1L, said, List.of(), state, List.of(), Detection.rule(Intent.ASK), Entities.NONE, null,
                Map.of(), TurnListener.NONE);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> cards(Reply reply) {
        return (List<Map<String, Object>>) reply.meta().getOrDefault("cards", List.of());
    }

    @SuppressWarnings("unchecked")
    private static List<String> buttons(Reply reply) {
        return ((List<Map<String, Object>>) reply.meta().get("actions")).stream().map(a -> (String) a.get("label")).toList();
    }

    @Test
    void itBeginsByAskingForTheProgrammeAndSaysNothingIsSavedUntilAdd() {
        Reply reply = flow.begin(ConversationState.empty());

        assertThat(reply.text()).contains("Nothing is saved until you press Add").endsWith(OnboardingFlow.PROGRAMME_Q);
        assertThat(reply.state().flow()).isEqualTo("onboarding");
        assertThat(reply.state().step()).isEqualTo("PROGRAMME");
        assertThat(buttons(reply)).containsExactly(OnboardingFlow.SKIP, OnboardingFlow.STOP);
        assertThat(reply.grounding().passages()).isEmpty();
    }

    @Test
    void theProgrammeAnswerComesBackAsACardAndTheNextQuestion() {
        Reply reply = flow.handle(turn("BBIT, year 2", "PROGRAMME"));

        assertThat(cards(reply)).hasSize(1);
        assertThat(cards(reply).get(0)).containsEntry("action", "SET_PROGRAMME").containsEntry("programme", "BBIT, year 2");
        assertThat(reply.text()).endsWith(OnboardingFlow.SKILLS_Q);
        assertThat(reply.state().step()).isEqualTo("SKILLS");
        verify(profiles, never()).save(any(), any());
    }

    @Test
    void aProgrammeNameTooLongForTheProfileIsAskedAgain() {
        Reply reply = flow.handle(turn("x".repeat(81), "PROGRAMME"));

        assertThat(reply.text()).isEqualTo(OnboardingFlow.TOO_LONG);
        assertThat(reply.state().step()).isEqualTo("PROGRAMME");
        assertThat(cards(reply)).isEmpty();
    }

    @Test
    void skippingAQuestionOffersNothingAndMovesOn() {
        Reply reply = flow.handle(turn("skip", "PROGRAMME"));

        assertThat(cards(reply)).isEmpty();
        assertThat(reply.text()).startsWith("No problem.").endsWith(OnboardingFlow.SKILLS_Q);
        assertThat(reply.state().step()).isEqualTo("SKILLS");
    }

    @Test
    void theSkillsTheStudentNamedAreOfferedAsOneCardWithTheRoomTheProfileHas() {
        when(skills.candidates("coding, maths", List.of(), true)).thenReturn(List.of("Programming", "Mathematics"));

        Reply reply = flow.handle(turn("coding, maths", "SKILLS"));

        assertThat(cards(reply).get(0)).containsEntry("action", "ADD_SKILLS").containsEntry("skills", List.of("Programming", "Mathematics"));
        assertThat(reply.text()).endsWith(OnboardingFlow.INTERESTS_Q);
        assertThat(reply.state().step()).isEqualTo("INTERESTS");
    }

    @Test
    void theTypedWordIsKeptBesideItsNearestSkillAndOnlyTheRoomIsOffered() {
        when(profiles.view(STUDENT)).thenReturn(new ProfileView(List.of("A", "B", "C", "D", "E", "F"), List.of(), null, List.of()));
        when(skills.candidates("Biology, maths", List.of("A", "B", "C", "D", "E", "F"), true))
                .thenReturn(List.of("Biology", "Science", "maths", "Mathematics"));

        Reply reply = flow.handle(turn("Biology, maths", "SKILLS"));

        assertThat(cards(reply).get(0)).containsEntry("skills", List.of("Biology", "Science"));
    }

    @Test
    void ifNoSkillCanBePickedOutTheQuestionIsAskedAgain() {
        when(skills.candidates(any(), anyList(), anyBoolean())).thenReturn(List.of());

        Reply reply = flow.handle(turn("hmm", "SKILLS"));

        assertThat(reply.text()).isEqualTo(OnboardingFlow.NO_SKILLS);
        assertThat(reply.state().step()).isEqualTo("SKILLS");
    }

    @Test
    void interestsAlreadyOnTheProfileAreNotOfferedAgain() {
        when(profiles.view(STUDENT)).thenReturn(new ProfileView(List.of(), List.of("Maps"), null, List.of()));

        Reply reply = flow.handle(turn("maps, football and chess", "INTERESTS"));

        assertThat(cards(reply).get(0)).containsEntry("action", "ADD_INTERESTS").containsEntry("interests", List.of("football", "chess"));
        assertThat(reply.state().step()).isEqualTo("ROUTES");
    }

    @Test
    void bothRoutePreferencesAreOfferedUsingTheRuleFilesIdsAndTheFlowThenEnds() {
        Reply reply = flow.handle(turn("Both", "ROUTES"));

        assertThat(cards(reply).get(0)).containsEntry("action", "SET_ROUTES")
                .containsEntry("constraints", List.of("avoid-internship", "avoid-exam"));
        assertThat(reply.text()).isEqualTo(OnboardingFlow.FINISHED);
        assertThat(reply.state().flow()).as("the flow has ended").isEqualTo(ConversationState.GUIDANCE);
        assertThat(buttons(reply)).contains(OnboardingFlow.RECOMMEND);
    }

    @Test
    void onePreferenceIsOfferedAlone_andNeitherOffersNone() {
        assertThat(cards(flow.handle(turn("Avoid exams", "ROUTES"))).get(0)).containsEntry("constraints", List.of("avoid-exam"));
        assertThat(cards(flow.handle(turn("internship please", "ROUTES"))).get(0)).containsEntry("constraints", List.of("avoid-internship"));
        assertThat(cards(flow.handle(turn("Neither", "ROUTES")))).isEmpty();
    }

    @Test
    void anAnswerThatIsNoneOfTheChoicesIsAskedAgain() {
        Reply reply = flow.handle(turn("what do you mean", "ROUTES"));

        assertThat(reply.text()).isEqualTo(OnboardingFlow.NO_ROUTES);
        assertThat(reply.state().step()).isEqualTo("ROUTES");
    }

    @Test
    void theStudentCanLeaveAtAnyStepAndNothingIsSaved() {
        for (String step : List.of("PROGRAMME", "SKILLS", "INTERESTS", "ROUTES")) {
            Reply reply = flow.handle(turn("Stop setting up my profile", step));

            assertThat(reply.text()).isEqualTo(OnboardingFlow.STOPPED);
            assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
            assertThat(cards(reply)).isEmpty();
        }
        verify(profiles, never()).save(any(), any());
    }
}
