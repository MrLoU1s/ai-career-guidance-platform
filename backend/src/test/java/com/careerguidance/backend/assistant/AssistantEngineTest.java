package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.memory.MemoryStore;

import tools.jackson.databind.json.JsonMapper;

/**
 * The engine's routing (Decision 92): the screen first, then a conversation's flow, then "remember that ...", then the guidance turn,
 * where the model chooses its tools. The turn itself is {@link AssistantTurn}'s, proved through the stack in
 * {@code ConversationIntegrationTest}; here it is a mock, so what is shown is which part answers and that the parts before it make no
 * model call.
 */
class AssistantEngineTest {

    private static final long STUDENT = 7L;

    private final MessageRepository messages = mock(MessageRepository.class);
    private final EmbeddingClient embeddings = mock(EmbeddingClient.class);
    private final StudentContext student = mock(StudentContext.class);
    private final FixedReplies fixed = mock(FixedReplies.class);
    private final AssistantTurn turn = mock(AssistantTurn.class);
    private final AssistantFlows flows = mock(AssistantFlows.class);
    private final MemoryContext memoryContext = mock(MemoryContext.class);
    private final RollingSummary summaries = mock(RollingSummary.class);
    private final RememberRule remember = mock(RememberRule.class);
    private final MemoryStore memory = mock(MemoryStore.class);
    private final Flow onboarding = mock(Flow.class);
    private AssistantEngine engine;

    @BeforeEach
    void anEngineOverMockedParts() {
        InputScreen screen = InputScreen.load(Path.of("../datasets/assistant/screen-rules.json"), JsonMapper.builder().build());
        engine = new AssistantEngine(new GenerationGuard(2, 2), messages, embeddings, student, screen, fixed, turn, flows, memoryContext,
                summaries, remember, memory);
        when(messages.findByConversationIdOrderByIdAsc(anyLong())).thenReturn(List.of());
        when(memoryContext.choose(anyLong(), anyLong(), any(), any())).thenAnswer(call -> call.getArgument(2));
        when(embeddings.embed(any())).thenReturn(List.of(new float[] {1f}));
        when(fixed.distress()).thenReturn(new Reply("The support message.", new Grounding("v", List.of())));
        when(fixed.payAndDemand()).thenReturn(new Reply("The pay reply.", new Grounding("v", List.of())));
        when(turn.run(anyLong(), anyLong(), any(), anyString(), any(), any(), any()))
                .thenReturn(new Reply("From the assistant.", new Grounding("v", List.of()), Map.of("covered", true, "actions", List.of()),
                        null));
    }

    @Test
    void distressIsAnsweredByTheFixedReplyAndReachesNoModelNoFlowAndNoSearch() {
        Reply reply = engine.run(STUDENT, 1L, ConversationState.empty(), "I feel hopeless, I want to die");

        assertThat(reply.text()).isEqualTo("The support message.");
        assertThat(reply.meta()).containsEntry("actions", List.of());
        verifyNoInteractions(turn, embeddings);
        verify(flows, never()).active(any());
    }

    @Test
    void aPlainMessageIsTheGuidanceTurnsAndTheScreenTellsItWhetherItIsAboutPay() {
        ArgumentCaptor<InputScreen.Screened> screened = ArgumentCaptor.forClass(InputScreen.Screened.class);

        Reply reply = engine.run(STUDENT, 1L, ConversationState.empty(), "How much does an actuary earn?");

        assertThat(reply.text()).isEqualTo("From the assistant.");
        verify(turn).run(eq(STUDENT), eq(1L), any(), eq("How much does an actuary earn?"), any(), screened.capture(), any());
        assertThat(screened.getValue().pay()).isTrue();
        assertThat(screened.getValue().distress()).isFalse();
        verifyNoInteractions(embeddings);
    }

    @Test
    void aConversationInAFlowGivesItItsMessageAndTheTurnDoesNotRun() {
        ConversationState inFlow = ConversationState.empty().inFlow(OnboardingFlow.NAME, "PROGRAMME", null);
        when(flows.active(inFlow)).thenReturn(onboarding);
        when(onboarding.handle(any())).thenReturn(new Reply("The next question.", new Grounding("v", List.of())));

        Reply reply = engine.run(STUDENT, 1L, inFlow, "BBIT");

        assertThat(reply.text()).isEqualTo("The next question.");
        verifyNoInteractions(turn);
    }

    @Test
    void aMessageAFlowGivesBackLeavesTheFlowUnfinishedAndIsAGuidanceTurn() {
        ConversationState triage = ConversationState.empty().inFlow(ExplorationFlow.NAME, "TRIAGE", null);
        when(flows.active(triage)).thenReturn(onboarding);
        when(onboarding.declines(any())).thenReturn(true);
        ArgumentCaptor<ConversationState> state = ArgumentCaptor.forClass(ConversationState.class);

        engine.run(STUDENT, 1L, triage, "What does a nurse do?");

        verify(turn).run(eq(STUDENT), eq(1L), state.capture(), eq("What does a nurse do?"), any(), any(), any());
        assertThat(state.getValue().flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(state.getValue().endedFlow()).as("left, not finished").isNull();
        verify(onboarding, never()).handle(any());
    }

    @Test
    void aPayQuestionInsideAFlowThatDoesNotOwnPayWordsGetsTheFixedReply() {
        ConversationState inFlow = ConversationState.empty().inFlow(OnboardingFlow.NAME, "SKILLS", null);
        when(flows.active(inFlow)).thenReturn(onboarding);

        Reply reply = engine.run(STUDENT, 1L, inFlow, "Which career pays the most?");

        assertThat(reply.text()).isEqualTo("The pay reply.");
        verify(onboarding, never()).handle(any());
        verifyNoInteractions(turn);
    }

    @Test
    void rememberThatIsOfferedBackForAClickWithNoModelCall() {
        Reply offer = new Reply(RememberRule.OFFER, new Grounding("v", List.of()), Map.of("covered", true), null);
        when(remember.offer(eq(STUDENT), anyString(), any())).thenReturn(offer);

        Reply reply = engine.run(STUDENT, 1L, ConversationState.empty(), "Remember that I want to work in Mombasa");

        assertThat(reply.text()).isEqualTo(RememberRule.OFFER);
        verifyNoInteractions(turn);
    }

    @Test
    void aCareerATurnReadTakesTheFocusAndIsRememberedAsLookedAt() {
        when(turn.run(anyLong(), anyLong(), any(), anyString(), any(), any(), any())).thenReturn(new Reply("About actuaries.",
                new Grounding("v", List.of()), Map.of("actions", List.of()), ConversationState.empty().withFocus("C014")));

        Reply reply = engine.run(STUDENT, 1L, ConversationState.empty(), "Tell me about actuaries");

        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
        assertThat(reply.meta()).containsEntry("focus", "C014");
        verify(memory).noteCareer(STUDENT, MemoryStore.Topic.LOOKED_AT, "C014", "conversation:1");
    }
}
