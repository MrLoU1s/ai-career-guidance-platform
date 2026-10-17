package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.assistant.NextStep;
import com.careerguidance.backend.knowledge.DocumentRegister;

/** A stored message reaches the student with its buttons, read from the notes stored beside it (item A2). */
class MessageViewTest {

    private static final Grounding NONE = new Grounding("0.3.3", List.of());

    @Test
    void theButtonsStoredWithAnAnswerAreInItsView() {
        Message answer = Message.fromAssistant(1L, "An answer.", NONE, Map.of("intent", "ASK", "actions", List.of(
                Map.of("kind", "OPEN", "target", "CV_REVIEW", "label", "Review my CV for Actuary", "career_id", "C014"),
                Map.of("kind", "OPEN"))), Instant.now());

        MessageView view = MessageView.of(answer, null);

        assertThat(view.actions()).containsExactly(new NextStep("OPEN", "CV_REVIEW", "Review my CV for Actuary", "C014"));
    }

    private static final DocumentRegister REGISTER = org.mockito.Mockito.mock(DocumentRegister.class,
            invocation -> "Title of " + invocation.getArgument(0));

    @Test
    void aMarkerPointsAtThePositionOfItsPassagesDocumentInTheSourcesLine() {
        // the retrieved documents in rank order, then the document of the carried passage the answer cites (Decision 66(e))
        Grounding grounding = new Grounding("0.3.3", List.of(
                new Grounding.Passage("a#0", "doc-a", 1, 0.9), new Grounding.Passage("b#0", "doc-b", 2, 0.8),
                new Grounding.Passage("a#1", "doc-a", 3, 0.7), new Grounding.Passage("c#0", "doc-c", 1, 0.85, true)));
        Message answer = Message.fromAssistant(1L, "Fact [5]. Fact [6][7]. Fact [9].", grounding, Map.of("citations", List.of(
                Map.of("n", 5, "passage", "a#0", "from", "current"), Map.of("n", 6, "passage", "a#1", "from", "current"),
                Map.of("n", 7, "passage", "b#0", "from", "current"), Map.of("n", 2, "passage", "c#0", "from", "carried"),
                Map.of("n", 8, "passage", "gone#0", "from", "carried"))), Instant.now());

        MessageView view = MessageView.of(answer, REGISTER);

        assertThat(view.retrievedFrom()).extracting(MessageView.RetrievedFrom::documentId)
                .containsExactly("doc-a", "doc-b", "doc-c");
        assertThat(view.citations()).containsExactly(new MessageView.Citation(5, 1), new MessageView.Citation(6, 1),
                new MessageView.Citation(7, 2), new MessageView.Citation(2, 3));
    }

    @Test
    void anAnswerStoredBeforeMarkersHasNoCitationsAndTheStudentsOwnMessageNeitherSources() {
        Message old = Message.fromAssistant(1L, "An old answer [1].", new Grounding("0.3.3",
                List.of(new Grounding.Passage("a#0", "doc-a", 1, 0.9))), Instant.now());

        assertThat(MessageView.of(old, REGISTER).citations()).isEmpty();
        assertThat(MessageView.of(Message.fromStudent(1L, "Tell me more", Map.of("more", true), Instant.now()), REGISTER)
                .retrievedFrom()).isEmpty();
    }

    @Test
    void aMessageWithoutNotesHasNoButtons() {
        assertThat(MessageView.of(Message.fromAssistant(1L, "An answer.", NONE, Instant.now()), null).actions()).isEmpty();
        assertThat(MessageView.of(Message.fromStudent(1L, "A question?", Instant.now()), null).actions()).isEmpty();
    }
}
