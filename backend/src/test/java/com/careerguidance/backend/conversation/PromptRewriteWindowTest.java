package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Decision 83(e): a stronger version and its reply are carried with a practice interview, but they are not one of the turns the carried
 * window counts. The window (6 turns, the oldest 3 going together) is sized so that the first answer, which holds the session's passages,
 * never leaves it during a session; a rewrite after every answer would push it out.
 */
class PromptRewriteWindowTest {

    private final PromptBuilder prompts = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3));

    private static Message student(String text, boolean rewrite) {
        return rewrite ? Message.fromStudent(1L, text, Map.of("rewrite", true), Instant.now()) : Message.fromStudent(1L, text, Instant.now());
    }

    private static Message answer(String text, boolean rewrite) {
        return Message.fromAssistant(1L, text, new Grounding("v", List.of()), rewrite ? Map.of("flow", "interview", "rewrite", true)
                : Map.of("flow", "interview"), Instant.now());
    }

    /** The opening, then {@code answers} answers each followed by a stronger version. */
    private static List<Message> sessionWithARewriteAfterEveryAnswer(int answers) {
        List<Message> history = new ArrayList<>(List.of(answer("Opening.", false)));
        for (int i = 1; i <= answers; i++) {
            history.add(student("Answer " + i, false));
            history.add(answer("Guidance " + i, false));
            history.add(student("Show me a stronger version", true));
            history.add(answer("Stronger " + i, true));
        }
        return history;
    }

    @Test
    void fiveAnswersWithARewriteAfterEachAreAllCarriedSoTheFirstAnswerStaysInTheWindow() {
        List<Message> history = sessionWithARewriteAfterEveryAnswer(5);
        history.add(student("Answer 6", false));

        List<Message> carried = prompts.carried(history.subList(0, history.size() - 1));

        // five answers is within the six the window counts, so nothing is dropped, though there are ten exchanges
        assertThat(carried.stream().map(Message::getContent)).contains("Answer 1", "Guidance 1", "Stronger 1", "Answer 5", "Stronger 5");
        assertThat(carried).hasSize(history.size() - 2);
        assertThat(prompts.droppedExchanges(history.subList(0, history.size() - 1))).isZero();
    }

    @Test
    void whenTheWindowDoesDropTurnsItDropsWholeAnswersAndAStrandedRewriteGoesWithItsAnswer() {
        List<Message> history = sessionWithARewriteAfterEveryAnswer(8);

        List<Message> carried = prompts.carried(history.subList(1, history.size()));

        // eight counted turns exceed six: the oldest three go at once, which leaves answers 4 to 8 and their rewrites
        assertThat(carried.getFirst().getContent()).isEqualTo("Answer 4");
        assertThat(carried.stream().map(Message::getContent)).doesNotContain("Stronger 3", "Answer 3");
        assertThat(carried.stream().filter(m -> m.getSender() == Message.Sender.STUDENT).count()).isEqualTo(10);
    }

    @Test
    void aConversationWithNoRewriteIsWindowedExactlyAsBefore() {
        List<Message> history = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            history.add(student("Question " + i, false));
            history.add(answer("Answer " + i, false));
        }

        // 8 turns past a window of 6 with a step of 3: the oldest 3 go, 5 stay
        assertThat(prompts.carried(history)).hasSize(10);
        assertThat(prompts.carried(history).getFirst().getContent()).isEqualTo("Question 4");
        assertThat(prompts.droppedExchanges(history)).isEqualTo(3);
    }
}
