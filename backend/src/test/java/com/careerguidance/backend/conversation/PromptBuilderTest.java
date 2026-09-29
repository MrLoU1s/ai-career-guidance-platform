package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/** The grounded prompt (G-e points 3-5): instructions, the last exchanges, then passages and the question. */
class PromptBuilderTest {

    private final PromptBuilder prompts = new PromptBuilder("preparing a CV, and career planning", 2);

    private static List<Message> exchanges(int count) {
        List<Message> history = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            history.add(Message.fromStudent(1L, "question " + i, Instant.now()));
            history.add(Message.fromAssistant(1L, "answer " + i, new Grounding("0.3.3", List.of()), Instant.now()));
        }
        return history;
    }

    @Test
    void theInstructionsComeFirstAndNameTheCoveredTopicsForTheDecline() {
        List<ChatMessage> messages = prompts.build("Q", List.of(), List.of());

        assertThat(messages.get(0).role()).isEqualTo("system");
        assertThat(messages.get(0).content())
                .contains("Answer only from the passages")
                .contains("Never state or predict pay")
                .contains("say that the platform covers preparing a CV, and career planning.")
                .doesNotContain("%s");
    }

    @Test
    void onlyTheMostRecentExchangesAreCarriedInOrder() {
        List<ChatMessage> messages = prompts.build("Q", List.of(), exchanges(3));

        assertThat(messages).extracting(ChatMessage::role)
                .containsExactly("system", "user", "assistant", "user", "assistant", "user");
        assertThat(messages.subList(1, 5)).extracting(ChatMessage::content)
                .containsExactly("question 2", "answer 2", "question 3", "answer 3");
    }

    @Test
    void theLastMessageHoldsTheRankedPassagesWithTitlesThenTheQuestion() {
        List<RetrievedPassage> passages = List.of(
                new RetrievedPassage("cv-content#a#0", "cv-content", "What goes in a CV", "Contact details first.", 1, 0.8),
                new RetrievedPassage("star-method#b#0", "star-method", "The STAR method", "Situation, task.", 2, 0.7));

        String last = prompts.build("What goes first?", passages, List.of()).getLast().content();

        assertThat(last).startsWith("Passages:")
                .contains("[1] What goes in a CV\nContact details first.")
                .contains("[2] The STAR method\nSituation, task.")
                .endsWith("Student's question: What goes first?");
    }
}
