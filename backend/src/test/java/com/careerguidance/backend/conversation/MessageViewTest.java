package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.assistant.NextStep;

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

    @Test
    void aMessageWithoutNotesHasNoButtons() {
        assertThat(MessageView.of(Message.fromAssistant(1L, "An answer.", NONE, Instant.now()), null).actions()).isEmpty();
        assertThat(MessageView.of(Message.fromStudent(1L, "A question?", Instant.now()), null).actions()).isEmpty();
    }
}
