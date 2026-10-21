package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;

/**
 * Item U4: a question that names no career and lands equally near the profiles of two careers is answered with "Do you mean
 * ... or ...?" and buttons, and no model call. Anything clearer goes on to the model (here, to a prompt builder that stops
 * the test, so reaching it means the question was not held back).
 */
class ClarifyingQuestionTest {

    private static final Map<String, String> TITLES = Map.of("C001", "Software Engineer", "C004", "Civil Engineer",
            "C014", "Actuary");

    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final PromptBuilder prompts = mock(PromptBuilder.class);
    private final GenerationClient generation = mock(GenerationClient.class);
    private GuidanceFlow flow;

    @BeforeEach
    void aFlowThatStopsWhenItReachesThePrompt() {
        AssistantProperties settings = new AssistantProperties(null, null, null, null, null, null, null, null, null, null, null,
                null, null, new AssistantProperties.Clarify(true, 0.03, 3), null, null, null);
        flow = new GuidanceFlow(retrieval, mock(NotCoveredReplies.class), prompts, generation, new GenerationGuard(1, 1), settings);
        when(prompts.composeWith(any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("went to the model"));
    }

    private static RetrievedPassage passage(String document, int rank, double similarity) {
        return new RetrievedPassage(document + "#s#0", document, "t", "text", rank, similarity);
    }

    private TurnContext turn(Entities entities, ConversationState state, Intent intent) {
        return new TurnContext(7L, 1L, "What do I need to study?", List.of(), state, List.of(), Detection.rule(intent), entities,
                null, TITLES, TurnListener.NONE);
    }

    private void found(RetrievedPassage... passages) {
        when(retrieval.retrieve(any(List.class))).thenReturn(new Retrieval(List.of(passages), "v"));
    }

    @Test
    void twoEquallyNearCareerProfilesAreAskedAboutWithButtonsAndNoModelCall() {
        found(passage("profile-c004", 1, 0.80), passage("profile-c001", 2, 0.79), passage("cv-content", 3, 0.70));

        Reply reply = flow.handle(turn(Entities.NONE, ConversationState.empty(), Intent.ASK));

        assertThat(reply.text()).isEqualTo("Do you mean Civil Engineer or Software Engineer?");
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("clarify", true);
        assertThat(reply.meta().get("actions").toString()).contains("ASK", "Civil Engineer", "C004", "Software Engineer");
        verify(generation, never()).generate(any(), any());
    }

    @Test
    void aClearWinnerGoesToTheModel() {
        found(passage("profile-c004", 1, 0.80), passage("profile-c001", 2, 0.60));

        assertThatThrownBy(() -> flow.handle(turn(Entities.NONE, ConversationState.empty(), Intent.ASK)))
                .hasMessage("went to the model");
    }

    @Test
    void aQuestionThatNamesACareerIsNotAsked() {
        found(passage("profile-c004", 1, 0.80), passage("profile-c001", 2, 0.79));

        assertThatThrownBy(() -> flow.handle(turn(new Entities(List.of("C004"), List.of(), List.of(), List.of()),
                ConversationState.empty(), Intent.ASK))).hasMessage("went to the model");
    }

    @Test
    void aConversationAboutACareerIsNotAsked() {
        found(passage("profile-c004", 1, 0.80), passage("profile-c001", 2, 0.79));
        ConversationState about = new ConversationState("C004", List.of(), null, null, null, "ASK");

        assertThatThrownBy(() -> flow.handle(turn(Entities.NONE, about, Intent.ASK))).hasMessage("went to the model");
    }

    @Test
    void aGuidanceDocumentAtTheTopIsNotAskedAboutEvenWithCareersBeneathIt() {
        found(passage("cv-content", 1, 0.80), passage("profile-c004", 2, 0.79), passage("profile-c001", 3, 0.79));

        assertThatThrownBy(() -> flow.handle(turn(Entities.NONE, ConversationState.empty(), Intent.ASK)))
                .hasMessage("went to the model");
    }

    @Test
    void aComparisonOrARequestForRecommendationsHasItsOwnToolAndIsNotAsked() {
        found(passage("profile-c004", 1, 0.80), passage("profile-c001", 2, 0.79));

        assertThatThrownBy(() -> flow.handle(turn(Entities.NONE, ConversationState.empty(), Intent.COMPARE)))
                .hasMessage("went to the model");
        assertThatThrownBy(() -> flow.handle(turn(Entities.NONE, ConversationState.empty(), Intent.RECOMMEND)))
                .hasMessage("went to the model");
    }

    @Test
    void atMostTheSettingsManyCareersAreOffered() {
        found(passage("profile-c004", 1, 0.80), passage("profile-c001", 2, 0.80), passage("profile-c014", 3, 0.80));
        AssistantProperties two = new AssistantProperties(null, null, null, null, null, null, null, null, null, null, null, null,
                null, new AssistantProperties.Clarify(true, 0.03, 2), null, null, null);
        GuidanceFlow limited = new GuidanceFlow(retrieval, mock(NotCoveredReplies.class), prompts, generation,
                new GenerationGuard(1, 1), two);

        Reply reply = limited.handle(turn(Entities.NONE, ConversationState.empty(), Intent.ASK));

        assertThat(reply.text()).isEqualTo("Do you mean Civil Engineer or Software Engineer?");
    }
}
