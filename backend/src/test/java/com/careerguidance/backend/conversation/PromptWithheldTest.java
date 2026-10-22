package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;

/**
 * Decision 83(c): the student's interest result never reaches the language model. The exploration's say-back names the kinds of work
 * the result found, so it is marked {@link PromptBuilder#WITHHELD} and no later prompt of the conversation carries it, nor the message
 * of the student's that it answers.
 */
class PromptWithheldTest {

    private final PromptBuilder prompts = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3));

    private static Message student(String text) {
        return Message.fromStudent(1L, text, Instant.now());
    }

    private static Message answer(String text, Map<String, Object> meta) {
        return Message.fromAssistant(1L, text, new Grounding("0.3.3", List.of()), meta, Instant.now());
    }

    private static final String SAY_BACK = "The kinds of work you lean towards most are investigating and organising.";

    private List<Message> explored() {
        return List.of(student("What is the STAR method?"), answer("It is a way to structure an answer.", Map.of("covered", true)),
                student("I must stay in Nairobi"), answer(SAY_BACK, Map.of("flow", "exploration", PromptBuilder.WITHHELD, true)));
    }

    @Test
    void theWithheldAnswerAndTheStudentsMessageItAnswersAreNotCarriedIntoALaterPrompt() {
        List<ChatMessage> messages = prompts.compose("What does an actuary do?", List.of(), explored(), null, Map.of()).messages();

        assertThat(messages).extracting(ChatMessage::content).noneMatch(content -> content.contains("investigating"))
                .noneMatch(content -> content.contains("I must stay in Nairobi"));
        // the earlier, ordinary turn is carried as before, and the roles still alternate: system, user, assistant, user
        assertThat(messages).extracting(ChatMessage::role).containsExactly("system", "user", "assistant", "user");
        assertThat(messages.get(1).content()).contains("What is the STAR method?");
        assertThat(messages.get(3).content()).endsWith("What does an actuary do?");
    }

    @Test
    void anAnswerThatIsNotMarkedIsCarriedAsItAlwaysWas() {
        List<Message> history = List.of(student("I must stay in Nairobi"), answer(SAY_BACK, Map.of("flow", "exploration")));

        List<ChatMessage> messages = prompts.compose("What does an actuary do?", List.of(), history, null, Map.of()).messages();

        assertThat(messages).extracting(ChatMessage::content).anyMatch(content -> content.contains("investigating"));
    }
}
