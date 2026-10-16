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
        engine = new AssistantEngine(new GenerationGuard(1, 1), messages, embeddings, router, fixed, guidance);
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(List.of());
        when(guidance.handle(any())).thenReturn(new Reply("From the guidance flow.", new Grounding("v", List.of())));
    }

    @Test
    void aQuestionAboutPayGetsTheFixedReplyAndNoRetrievalOrModelCall() {
        Reply reply = engine.run(7L, 1L, "How much does a data analyst earn?");

        assertThat(reply.text()).startsWith("The platform has no sourced data on pay")
                .contains("preparing a CV").contains("career planning");
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("intent", "PAY_DEMAND").containsEntry("intent_by", "rule");
        verify(guidance, never()).handle(any());
    }

    @Test
    void anOrdinaryQuestionGoesToTheGuidanceFlowWithItsVectorAndItsIntent() {
        Reply reply = engine.run(7L, 1L, "What is the STAR method?");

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

        engine.run(7L, 1L, "What should I study to become one?");

        assertThat(embedded).containsExactly(List.of("What should I study to become one?",
                "What does an actuary do? What should I study to become one?"));
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().searchVectors()).hasSize(2);
    }
}
