package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.MessageView;
import com.careerguidance.backend.interest.InterestChecks;
import com.careerguidance.backend.interest.InterestType;
import com.careerguidance.backend.knowledge.RetrievalRules;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G2 led by the model (Decision 95(f)): the triage and the stuck path stay fixed (Decision 83(g)(1), (4)); a message at the triage
 * that is not its own is given back; after the interest check one fixed question, then the model leads; the flow ends once a facet or
 * profile card is offered; a conversation begun before this version reads as the triage.
 */
class ExplorationFlowTest {

    private static final long STUDENT = 7L;

    private final InterestChecks results = mock(InterestChecks.class);
    private final ExplorationFlow flow = new ExplorationFlow(RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build()),
            results);

    private static ConversationState at(String step) {
        return ConversationState.empty().inFlow(ExplorationFlow.NAME, step, null);
    }

    private static TurnContext turn(String said, String step) {
        return new TurnContext(STUDENT, 1L, said, List.of(), at(step), List.of(), null, TurnListener.NONE);
    }

    @Test
    void itOpensWithTheTriageWordForWord() {
        Reply triage = flow.begin(ConversationState.empty());

        assertThat(triage.text()).isEqualTo(ExplorationFlow.TRIAGE);
        assertThat(OnboardingFlowTest.buttons(triage)).containsExactly(ExplorationFlow.TRIAGE_PLATFORM, ExplorationFlow.TRIAGE_CAREERS,
                ExplorationFlow.TRIAGE_NEXT_STEP, ExplorationFlow.TRIAGE_STUCK);
        assertThat(triage.meta().get(MessageView.AFTER_ACTIONS)).isEqualTo(ExplorationFlow.TRIAGE_OWN_WORDS);
        assertThat(flow.lead(triage.state(), "anything")).isNull();
    }

    @Test
    void atTheTriageEverythingButStuckAndStopIsGivenBackAndNothingIsOnceTheModelLeads() {
        assertThat(flow.declines(turn("What does a nurse do?", ExplorationFlow.AT_TRIAGE))).isTrue();
        assertThat(flow.declines(turn(ExplorationFlow.TRIAGE_NEXT_STEP, ExplorationFlow.AT_TRIAGE))).isTrue();
        assertThat(flow.declines(turn(ExplorationFlow.TRIAGE_STUCK, ExplorationFlow.AT_TRIAGE))).isFalse();
        assertThat(flow.declines(turn("stop", ExplorationFlow.AT_TRIAGE))).isFalse();
        assertThat(flow.declines(turn("What does a nurse do?", "2"))).isFalse();
    }

    @Test
    void theStuckPathIsFixedKindWordsWithFourWaysOnAndTheCounsellingLine() {
        Reply stuck = flow.handle(turn(ExplorationFlow.TRIAGE_STUCK, ExplorationFlow.AT_TRIAGE));

        assertThat(stuck.text()).isEqualTo(ExplorationFlow.STUCK);
        assertThat(OnboardingFlowTest.buttons(stuck)).hasSize(4).contains(ExplorationFlow.STUCK_INTERESTS);
        assertThat(stuck.meta().get(MessageView.AFTER_ACTIONS)).isEqualTo(ExplorationFlow.STUCK_COUNSELLING);
        assertThat(stuck.state().step()).isEqualTo(ExplorationFlow.AT_TRIAGE);
    }

    @Test
    void afterTheCheckOneFixedQuestionThenTheModelLeads() {
        when(results.summary(STUDENT)).thenReturn(Optional.of(new InterestChecks.Summary(Instant.now(),
                java.util.List.of(InterestType.INVESTIGATIVE), false, null)));

        Reply done = flow.afterCheck(at(ExplorationFlow.AT_TRIAGE), STUDENT, true);
        Reply declined = flow.afterCheck(at(ExplorationFlow.AT_TRIAGE), STUDENT, false);

        assertThat(done.text()).isEqualTo(ExplorationFlow.AFTER_CHECK + ExplorationFlow.CONFIDENCE_Q);
        assertThat(declined.text()).isEqualTo("No problem. " + ExplorationFlow.INTERESTS_Q);
        assertThat(done.state().step()).isEqualTo("1");
        assertThat(flow.lead(done.state(), "Maths and drawing")).isEqualTo(ExplorationFlow.LEAD);
        assertThat(flow.lead(at("5"), "Maths and drawing")).endsWith(ExplorationFlow.WRAP_UP);
        assertThat(flow.lead(at("2"), "Stop exploring")).isNull();
    }

    @Test
    void theCheckReturnsOnlyToAConversationAtTheTriage() {
        assertThatThrownBy(() -> flow.afterCheck(at("2"), STUDENT, true)).isInstanceOf(InterestCheckNotWaitingException.class);
        assertThatThrownBy(() -> flow.afterCheck(ConversationState.empty(), STUDENT, true))
                .isInstanceOf(InterestCheckNotWaitingException.class);
    }

    @Test
    void aFacetCardEndsTheFlowAndAReplyWithoutOneGoesOn() {
        Map<String, Object> facet = Map.of("type", Card.CONFIRM, "action", Proposals.KEEP_FACET, "facet", "Likes outdoor work");

        Reply ended = flow.afterLed(OnboardingFlowTest.led(at("4"), List.of(facet)));
        Reply goesOn = flow.afterLed(OnboardingFlowTest.led(at("2"), List.of()));

        assertThat(ended.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(ended.state().endedFlow()).isEqualTo(ExplorationFlow.NAME);
        assertThat(goesOn.state().step()).isEqualTo("3");
        assertThat(OnboardingFlowTest.buttons(goesOn)).endsWith(ExplorationFlow.STOP);
    }

    @Test
    void aConversationAtAStepOfTheOldExplorationReadsAsTheTriage() {
        assertThat(ExplorationFlow.atTriage(at("OWN_WORDS"))).isTrue();
        assertThat(flow.declines(turn("I like animals", "LIMITS"))).isTrue();
    }

    @Test
    void theInstructionsKeepLimitsOutOfTheRankingAndAskForTheEndingCards() {
        assertThat(flow.ownsPayWords()).isTrue();
        assertThat(ExplorationFlow.LEAD).contains("never rule a career in or out for it").contains("propose_facets")
                .contains("no score, fit label or verdict").contains("Do not list or rank careers yet");
    }
}
