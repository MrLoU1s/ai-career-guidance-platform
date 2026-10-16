package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.assistant.AssistantProperties.IntentSettings;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalRules;

import tools.jackson.databind.json.JsonMapper;

/**
 * The engine's stages (design record 3.1) with the guidance flow replaced by a recording one: what the engine decides
 * before any retrieval or model call, and what it hands the flow. The model's wording and retrieval are the
 * conversation integration tests' business.
 */
class AssistantEngineTest {

    private static final Path DATASETS = Path.of("../datasets");

    private final MessageRepository messages = mock(MessageRepository.class);
    private final GuidanceFlow guidance = mock(GuidanceFlow.class);
    private final List<List<String>> embedded = new java.util.ArrayList<>();
    private AssistantEngine engine;
    private JdbcTemplate jdbc;
    private EntityVocabulary vocabulary;
    private StudentContext student;
    private static final ConversationState NEW = ConversationState.empty();

    @BeforeEach
    void anEngineOnTheRealPhraseFile() {
        JsonMapper json = JsonMapper.builder().build();
        EmbeddingClient embeddings = texts -> {
            embedded.add(texts);
            return texts.stream().map(t -> new float[] {1f, 0f}).toList();
        };
        IntentRules rules = IntentRules.load(DATASETS.resolve("assistant/intent-examples.json"), json);
        // the router has its own encoder, so only the engine's own embedding is recorded; its vote is not under test here
        // (a similarity of 2.0 is never reached), only its keyword rules
        EmbeddingClient silent = texts -> texts.stream().map(t -> new float[] {1f, 0f}).toList();
        IntentRouter router = new IntentRouter(rules, silent, new IntentSettings(true, 2.0, 0.04, "x", false));
        FixedReplies fixed = new FixedReplies(NotCoveredReply.load(DATASETS, json), RetrievalRules.load(DATASETS, json));
        jdbc = mock(JdbcTemplate.class);
        vocabulary = mock(EntityVocabulary.class);
        when(vocabulary.current()).thenReturn(new EntityVocabulary.Snapshot(
                new EntityLinker(List.of(new EntityLinker.Career("C014", "Actuary", List.of())), List.of()),
                java.util.Map.of("C014", "Actuary")));
        AssistantProperties settings = new AssistantProperties(null, new AssistantProperties.EntitySettings(true, "x"),
                null, null, null, null, null, null, null, null, null, null, null);
        student = mock(StudentContext.class);
        engine = new AssistantEngine(new GenerationGuard(1, 1), messages, embeddings, vocabulary, student, router, fixed,
                guidance, settings);
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(List.of());
        when(guidance.handle(any())).thenReturn(new Reply("From the guidance flow.", new Grounding("v", List.of())));
    }

    @Test
    void aQuestionAboutPayGetsTheFixedReplyAndNoRetrievalOrModelCall() {
        Reply reply = engine.run(7L, 1L, NEW, "How much does a data analyst earn?");

        assertThat(reply.text()).startsWith("The platform has no sourced data on pay")
                .contains("preparing a CV").contains("career planning");
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("intent", "PAY_DEMAND").containsEntry("intent_by", "rule");
        verify(guidance, never()).handle(any());
    }

    @Test
    void anOrdinaryQuestionGoesToTheGuidanceFlowWithItsVectorAndItsIntent() {
        Reply reply = engine.run(7L, 1L, NEW, "What is the STAR method?");

        assertThat(reply.text()).isEqualTo("From the guidance flow.");
        assertThat(reply.meta()).containsEntry("intent", "ASK").containsEntry("intent_by", "fallback");
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().userId()).isEqualTo(7L);
        assertThat(turn.getValue().searchVectors()).hasSize(1);
        assertThat(embedded).containsExactly(List.of("What is the STAR method?"));
    }

    @Test
    void aFollowUpEmbedsTheQuestionAndTheJoinedSearchTogetherInOneCall() {
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(List.of(
                com.careerguidance.backend.conversation.MessageTestSupport.student(1L, "What does an actuary do?",
                        Instant.now())));

        engine.run(7L, 1L, NEW, "What should I study to become one?");

        assertThat(embedded).containsExactly(List.of("What should I study to become one?",
                "What does an actuary do? What should I study to become one?"));
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().searchVectors()).hasSize(2);
    }

    @Test
    void aCareerNamedInAMessageTakesTheFocusAndIsRecorded() {
        Reply reply = engine.run(7L, 1L, NEW, "What does an actuary do?");

        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
        assertThat(reply.state().lastIntent()).isEqualTo("ASK");
        assertThat(reply.meta()).containsEntry("focus", "C014");
        assertThat(embedded).as("it names the career, so no extra search is added")
                .containsExactly(List.of("What does an actuary do?"));
    }

    @Test
    void aFollowUpInAConversationAboutACareerIsAlsoSearchedWithTheCareersTitleInFront() {
        ConversationState about = new ConversationState("C014", List.of(), null, null, null, "ASK");

        Reply reply = engine.run(7L, 1L, about, "What should I study for it?");

        assertThat(embedded).containsExactly(List.of("What should I study for it?", "Actuary What should I study for it?"));
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().searchVectors()).hasSize(2);
        assertThat(reply.state().focusCareerId()).as("the focus stays").isEqualTo("C014");
    }

    @Test
    void aPlaceWordIsSearchedAsTheCareerItPointsAt() {
        ConversationState listed = new ConversationState(null, List.of("C001", "C014"), null, null, null, "RECOMMEND");

        Reply reply = engine.run(7L, 1L, listed, "Tell me about the second one");

        assertThat(embedded).containsExactly(List.of("Tell me about the second one", "Actuary Tell me about the second one"));
        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
    }

    @Test
    void theStudentBlockIsReadForTheCallerOnlyAndHandedToTheFlow() {
        when(student.blockFor(7L)).thenReturn("Programme: BBIT.");

        engine.run(7L, 1L, NEW, "What is the STAR method?");

        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().studentBlock()).isEqualTo("Programme: BBIT.");
        verify(student).blockFor(7L);
        verify(student, never()).blockFor(8L);
    }

    @Test
    void aListenerIsToldEachStepOfATurnInOrderAndOnlyTheStepsTheTurnReaches() {
        when(student.enabled()).thenReturn(true);
        List<TurnListener.Step> steps = new java.util.ArrayList<>();
        TurnListener listener = new TurnListener() {
            @Override
            public void status(Step step) {
                steps.add(step);
            }
        };

        engine.run(7L, 1L, NEW, "What is the STAR method?", listener);
        assertThat(steps).containsExactly(TurnListener.Step.UNDERSTANDING, TurnListener.Step.READING_PROFILE,
                TurnListener.Step.SEARCHING);

        steps.clear();
        engine.run(7L, 1L, NEW, "How much does a data analyst earn?", listener);
        assertThat(steps).as("a fixed reply never searches or writes")
                .containsExactly(TurnListener.Step.UNDERSTANDING, TurnListener.Step.READING_PROFILE);

        steps.clear();
        when(student.enabled()).thenReturn(false);
        engine.run(7L, 1L, NEW, "What is the STAR method?", listener);
        assertThat(steps).as("no profile step when the block is off")
                .containsExactly(TurnListener.Step.UNDERSTANDING, TurnListener.Step.SEARCHING);
    }

    @Test
    void aStudentInDistressGetsTheFixedMessageWithNoRetrievalAndNoModelCall() {
        Reply reply = engine.run(7L, 1L, NEW, "I feel hopeless about my future");

        assertThat(reply.text()).startsWith("I'm really sorry you're feeling this way")
                .contains("counselling service").doesNotContainPattern("\\d{4,}");
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("intent", "DISTRESS").containsEntry("intent_by", "rule");
        verify(guidance, never()).handle(any());
    }

    @Test
    void theButtonsForTheTurnAreStoredWithItsNotes() {
        Reply reply = engine.run(7L, 1L, NEW, "What does an actuary do?");

        assertThat(reply.meta()).containsKey("actions");
        assertThat(reply.meta().get("actions")).isEqualTo(List.of(java.util.Map.of("kind", "OPEN", "target", "CV_REVIEW",
                "label", "Review my CV for Actuary", "career_id", "C014")));
        assertThat(engine.run(7L, 1L, NEW, "What is the STAR method?").meta()).doesNotContainKey("actions");
    }
}
