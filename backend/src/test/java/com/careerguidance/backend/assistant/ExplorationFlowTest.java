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
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MessageTestSupport;
import com.careerguidance.backend.knowledge.RetrievalRules;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G2: exploration for a student who does not know what they want. Four fixed questions with no model call, then the four
 * answers put to the guidance flow as one question (the reflection), and the flow ends.
 */
class ExplorationFlowTest {

    private final GuidanceFlow guidance = mock(GuidanceFlow.class);
    private final List<List<String>> embedded = new java.util.ArrayList<>();
    private ExplorationFlow flow;

    @BeforeEach
    void aFlowWhoseGuidanceAnswersWithAReflection() {
        flow = new ExplorationFlow(guidance, texts -> {
            embedded.add(texts);
            return texts.stream().map(t -> new float[] {1f}).toList();
        }, RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build()));
        when(guidance.answer(any())).thenReturn(new Reply("A reflection [1].", new Grounding("v", List.of())));
    }

    private static Message said(String text) {
        return MessageTestSupport.student(1L, text, Instant.now());
    }

    private static Message asked(String text) {
        return MessageTestSupport.answer(1L, text, new Grounding("v", List.of()), Map.of(), Instant.now());
    }

    private TurnContext turn(String said, String step, List<Message> history) {
        ConversationState state = ConversationState.empty().inFlow(ExplorationFlow.NAME, step, null);
        return new TurnContext(7L, 1L, said, history, state, List.of(), Detection.rule(Intent.EXPLORE), Entities.NONE, "student block",
                Map.of("C001", "Software Engineer"), TurnListener.NONE);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> buttons(Reply reply) {
        return (List<Map<String, Object>>) reply.meta().get("actions");
    }

    @Test
    void itOpensWithTheFirstQuestionAndSaysTheStudentCanSkipOrStop() {
        Reply reply = flow.begin(ConversationState.empty());

        assertThat(reply.text()).contains("four short questions").endsWith(ExplorationFlow.INTERESTS_Q);
        assertThat(reply.state().flow()).isEqualTo("exploration");
        assertThat(reply.state().step()).isEqualTo("INTERESTS");
        assertThat(buttons(reply)).extracting(b -> b.get("label")).containsExactly(ExplorationFlow.SKIP, ExplorationFlow.STOP);
    }

    @Test
    void theFirstThreeAnswersEachGetTheNextFixedQuestionAndNoModelCall() {
        Reply second = flow.handle(turn("drawing and football", "INTERESTS", List.of()));
        Reply third = flow.handle(turn("maths", "CONFIDENCE", List.of()));
        Reply fourth = flow.handle(turn("a steady income", "EXPECTATIONS", List.of()));

        assertThat(second.text()).endsWith(ExplorationFlow.CONFIDENCE_Q);
        assertThat(third.text()).endsWith(ExplorationFlow.EXPECTATIONS_Q);
        assertThat(fourth.text()).endsWith(ExplorationFlow.LIMITS_Q);
        assertThat(fourth.state().step()).isEqualTo("LIMITS");
        verify(guidance, never()).answer(any());
        assertThat(embedded).isEmpty();
    }

    @Test
    void theFourthAnswerPutsAllFourToTheGuidanceFlowAsOneQuestionAndTheFlowEnds() {
        List<Message> history = List.of(
                said("Which careers need chemistry?"), asked("Some do."),     // an earlier, unrelated exchange
                asked(ExplorationFlow.OPENING),
                said("drawing and football"), asked(ExplorationFlow.CONFIDENCE_Q),
                said("maths"), asked(ExplorationFlow.EXPECTATIONS_Q),
                said("a steady income"), asked(ExplorationFlow.LIMITS_Q));

        Reply reply = flow.handle(turn("I must stay in Nairobi", "LIMITS", history));

        ArgumentCaptor<TurnContext> composed = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).answer(composed.capture());
        assertThat(composed.getValue().question()).startsWith("I am not sure which career to choose.")
                .contains("What I enjoy: drawing and football.").contains("What I feel confident doing: maths.")
                .contains("What I want a career to give me: a steady income.")
                .contains("What limits my choices: I must stay in Nairobi.")
                .doesNotContain("chemistry");
        assertThat(composed.getValue().searchVectors()).hasSize(1);
        assertThat(embedded).containsExactly(List.of(composed.getValue().question()));
        assertThat(reply.text()).isEqualTo("A reflection [1].");
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(buttons(reply)).extracting(b -> b.get("label")).containsExactly(ExplorationFlow.RECOMMEND, "Open my profile");
    }

    @Test
    void theInterestsNamedAreOfferedAsAProfileChangeNotSaved() {
        List<Message> history = List.of(asked(ExplorationFlow.OPENING), said("I enjoy drawing, football"), asked("q2"), said("maths"), asked("q3"),
                said("income"), asked("q4"));

        Reply reply = flow.handle(turn("nothing", "LIMITS", history));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cards = (List<Map<String, Object>>) reply.meta().get("cards");
        assertThat(cards.get(0)).containsEntry("action", "ADD_INTERESTS").containsEntry("interests", List.of("drawing", "football"));
    }

    @Test
    void skippedQuestionsAreLeftOutOfTheQuestion() {
        List<Message> history = List.of(asked(ExplorationFlow.OPENING), said("skip"), asked("q2"), said("maths"), asked("q3"),
                said("Skip this question"), asked("q4"));

        flow.handle(turn("skip", "LIMITS", history));

        ArgumentCaptor<TurnContext> composed = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).answer(composed.capture());
        assertThat(composed.getValue().question()).contains("What I feel confident doing: maths.")
                .doesNotContain("What I enjoy").doesNotContain("What I want").doesNotContain("What limits");
    }

    @Test
    void ifEveryQuestionWasSkippedThereIsNothingToReflectAndNoModelCall() {
        List<Message> history = List.of(asked(ExplorationFlow.OPENING), said("skip"), asked("q2"), said("skip"), asked("q3"), said("skip"),
                asked("q4"));

        Reply reply = flow.handle(turn("skip", "LIMITS", history));

        assertThat(reply.text()).isEqualTo(ExplorationFlow.NOTHING_TO_REFLECT);
        verify(guidance, never()).answer(any());
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
    }

    @Test
    void theStudentCanStopAtAnyStep() {
        for (String step : List.of("INTERESTS", "CONFIDENCE", "EXPECTATIONS", "LIMITS")) {
            Reply reply = flow.handle(turn("Stop exploring", step, List.of()));

            assertThat(reply.text()).isEqualTo(ExplorationFlow.STOPPED);
            assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        }
        verify(guidance, never()).answer(any());
    }
}
