package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.ProfileService;
import com.careerguidance.backend.profile.ProfileView;
import com.careerguidance.backend.recommendation.CareerRanking.UnavailableNowException;
import com.careerguidance.backend.recommendation.ProfileInsufficientException;
import com.careerguidance.backend.recommendation.RecommendationService;
import com.careerguidance.backend.recommendation.RecommendationView;

import tools.jackson.databind.json.JsonMapper;

/**
 * The tools chosen by rule (design record 3.5; items A1a to A1e) with their collaborators stood in for: which tool a turn
 * calls for, what card it returns, that it acts for the turn's own student and that a profile change is only offered.
 * Retrieval and the model are the conversation integration tests' business.
 */
class AssistantToolsTest {

    private static final long STUDENT = 7L;

    private final RecommendationService recommendations = mock(RecommendationService.class);
    private final CareerFacts facts = mock(CareerFacts.class);
    private final ProfileService profiles = mock(ProfileService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AtomicInteger guidanceCalls = new AtomicInteger();
    private AssistantTools tools;

    @BeforeEach
    void tools() {
        RetrievalRules rules = RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build());
        tools = new AssistantTools(recommendations, facts, profiles, jdbc, rules);
    }

    private TurnContext turn(Intent intent, Entities entities, ConversationState state) {
        return new TurnContext(STUDENT, 1L, "question", List.of(), state, List.of(), Detection.rule(intent), entities, null,
                Map.of("C001", "Software Engineer", "C014", "Actuary"), TurnListener.NONE);
    }

    private Reply guidance() {
        guidanceCalls.incrementAndGet();
        return new Reply("From the guidance flow.", new Grounding("v", List.of()));
    }

    private static Entities naming(String... careerIds) {
        return new Entities(List.of(careerIds), List.of(), List.of(), List.of());
    }

    private static Entities skills(String... skills) {
        return new Entities(List.of(), List.of(), List.of(skills), List.of());
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> cards(Reply reply) {
        return (List<Map<String, Object>>) reply.meta().get("cards");
    }

    // ===== A1a: recommendations ======================================================================================

    @Test
    void recommendationsAreRunForTheTurnsStudentAndShownAsCardsWithNoScoreAndTheCareersAreListed() {
        when(recommendations.recommend(STUDENT)).thenReturn(new RecommendationView(List.of(
                new RecommendationView.Result(1, "C014", "Actuary", "Finance", "d", List.of("Mathematics"), "routes", List.of()),
                new RecommendationView.Result(2, "C001", "Software Engineer", "ICT", "d", List.of("Programming"), "routes",
                        List.of("note")))));

        Reply reply = tools.handle(turn(Intent.RECOMMEND, Entities.NONE, ConversationState.empty()), this::guidance);

        assertThat(guidanceCalls).as("no model call").hasValue(0);
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(cards(reply)).hasSize(1);
        Map<String, Object> card = cards(reply).get(0);
        assertThat(card).containsEntry("type", Card.RECOMMENDATIONS);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) card.get("items");
        assertThat(items).extracting(i -> i.get("title")).containsExactly("Actuary", "Software Engineer");
        assertThat(items.get(0).keySet()).as("FR-04's non-outputs: no score, percentage, label or explanation")
                .containsExactly("rank", "careerId", "title", "industry", "description", "requiredSkills", "entryRoutes", "routeNotes");
        assertThat(reply.state().listedCareerIds()).containsExactly("C014", "C001");
        verify(recommendations).recommend(STUDENT);
    }

    @Test
    void anIncompleteProfileIsToldSoWithAButtonToTheProfileAndNoCard() {
        when(recommendations.recommend(STUDENT)).thenThrow(new ProfileInsufficientException());

        Reply reply = tools.handle(turn(Intent.RECOMMEND, Entities.NONE, ConversationState.empty()), this::guidance);

        assertThat(reply.text()).startsWith("I can't suggest careers yet").contains("programme and at least one skill");
        assertThat(reply.meta()).doesNotContainKey("cards");
        assertThat(reply.meta().get("actions").toString()).contains("PROFILE");
    }

    @Test
    void aRankingThatCannotBeProducedIsAFixedSentenceNotAFailedTurn() {
        when(recommendations.recommend(STUDENT)).thenThrow(new UnavailableNowException("down"));

        Reply reply = tools.handle(turn(Intent.RECOMMEND, Entities.NONE, ConversationState.empty()), this::guidance);

        assertThat(reply.text()).isEqualTo(AssistantTools.UNAVAILABLE);
        assertThat(guidanceCalls).hasValue(0);
    }

    // ===== A1b, A1d: a card on the guidance answer ===================================================================

    @Test
    void careerFactsAttachTheCareersCardToTheGuidanceAnswerForTheCareerNamed() {
        when(facts.of("C014")).thenReturn(Optional.of(Map.of("careerId", "C014", "title", "Actuary")));

        Reply reply = tools.handle(turn(Intent.CAREER_FACTS, naming("C014"), ConversationState.empty()), this::guidance);

        assertThat(reply.text()).isEqualTo("From the guidance flow.");
        assertThat(guidanceCalls).hasValue(1);
        assertThat(cards(reply)).extracting(c -> c.get("type")).containsExactly(Card.CAREER_FACTS);
    }

    @Test
    void careerFactsFallBackToTheCareerInFocusAndShowNoCardWhenThereIsNone() {
        when(facts.of("C001")).thenReturn(Optional.of(Map.of("careerId", "C001", "title", "Software Engineer")));
        ConversationState focus = new ConversationState("C001", List.of(), null, null, null, "ASK");

        assertThat(cards(tools.handle(turn(Intent.CAREER_FACTS, Entities.NONE, focus), this::guidance))).hasSize(1);
        Reply none = tools.handle(turn(Intent.CAREER_FACTS, Entities.NONE, ConversationState.empty()), this::guidance);
        assertThat(none.meta()).doesNotContainKey("cards");
    }

    // ===== A1c: compare ==============================================================================================

    @Test
    void twoCareersAreComparedFromTheRecordsWithNoModelCall() {
        when(facts.of("C014")).thenReturn(Optional.of(Map.of("careerId", "C014", "title", "Actuary")));
        when(facts.of("C001")).thenReturn(Optional.of(Map.of("careerId", "C001", "title", "Software Engineer")));

        Reply reply = tools.handle(turn(Intent.COMPARE, naming("C014", "C001"), ConversationState.empty()), this::guidance);

        assertThat(reply.text()).contains("Actuary and Software Engineer side by side");
        assertThat(cards(reply).get(0)).containsEntry("type", Card.COMPARISON);
        assertThat(guidanceCalls).hasValue(0);
    }

    @Test
    void oneCareerAloneCannotBeComparedSoTheStudentIsAskedForTheOther() {
        when(facts.of("C014")).thenReturn(Optional.of(Map.of("careerId", "C014", "title", "Actuary")));

        Reply reply = tools.handle(turn(Intent.COMPARE, naming("C014"), ConversationState.empty()), this::guidance);

        assertThat(reply.text()).isEqualTo(AssistantTools.WHICH_TWO);
        assertThat(reply.meta()).doesNotContainKey("cards");
    }

    // ===== A1e: a profile change is offered, never made ==============================================================

    @Test
    void aSkillTheStudentDoesNotHaveIsOfferedAsACardAndNothingIsSaved() {
        when(profiles.view(STUDENT)).thenReturn(new ProfileView(List.of("Writing"), List.of(), new CourseHistory("BSc", List.of()),
                List.of()));

        Reply reply = tools.handle(turn(Intent.PROFILE_UPDATE, skills("Programming", "writing"), ConversationState.empty()),
                this::guidance);

        Map<String, Object> card = cards(reply).get(0);
        assertThat(card).containsEntry("type", Card.CONFIRM).containsEntry("action", "ADD_SKILLS");
        assertThat(card.get("skills")).as("the skill already on the profile is not offered again").isEqualTo(List.of("Programming"));
        assertThat(reply.meta().get("actions")).isEqualTo(List.of());
        verify(profiles, never()).save(any(), any());
        assertThat(guidanceCalls).hasValue(0);
    }

    @Test
    void aSkillAlreadyOnTheProfileIsSaidSoAndOffersNothing() {
        when(profiles.view(STUDENT)).thenReturn(new ProfileView(List.of("Programming"), List.of(), new CourseHistory("BSc", List.of()),
                List.of()));

        Reply reply = tools.handle(turn(Intent.PROFILE_UPDATE, skills("Programming"), ConversationState.empty()), this::guidance);

        assertThat(reply.text()).isEqualTo("Programming is already on your profile.");
        assertThat(reply.meta()).doesNotContainKey("cards");
    }

    @Test
    void aFullSkillsListOffersNothingAndPointsToTheProfile() {
        when(profiles.view(STUDENT)).thenReturn(new ProfileView(List.of("a", "b", "c", "d", "e", "f", "g", "h"), List.of(),
                new CourseHistory("BSc", List.of()), List.of()));

        Reply reply = tools.handle(turn(Intent.PROFILE_UPDATE, skills("Programming"), ConversationState.empty()), this::guidance);

        assertThat(reply.text()).isEqualTo(AssistantTools.SKILLS_FULL);
        assertThat(reply.meta()).doesNotContainKey("cards");
    }

    @Test
    void aProfileUpdateThatNamesNoSkillIsAnOrdinaryQuestion() {
        tools.handle(turn(Intent.PROFILE_UPDATE, Entities.NONE, ConversationState.empty()), this::guidance);

        assertThat(guidanceCalls).hasValue(1);
        verify(profiles, never()).view(any());
    }

    @Test
    void anOrdinaryQuestionUsesNoTool() {
        Reply reply = tools.handle(turn(Intent.ASK, naming("C014"), ConversationState.empty()), this::guidance);

        assertThat(reply.text()).isEqualTo("From the guidance flow.");
        verify(recommendations, never()).recommend(any());
        verify(facts, never()).of(anyString());
    }
}
