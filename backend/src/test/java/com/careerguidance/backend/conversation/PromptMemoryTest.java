package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/**
 * Memory in the prompt (items M1 and M3; Decision 80): the memory block and the summary sit right after the student block, in
 * that order, as data; and, because the notes are fixed for the conversation and the summary changes only when the window
 * drops turns, every prompt between two drops still extends the last one (Decision 65).
 */
class PromptMemoryTest {

    private final PromptBuilder carrying = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3));

    @Test
    void theMemoryAndSummarySectionsFollowTheStudentSectionInOrderAndAreAbsentWhenEmpty() {
        String rules = carrying.composeWith("Q?", List.of(PromptCarryTest.passage("a", 1)), List.of(),
                new PromptBuilder.Stable("Programme: BBIT.", "- Looked at Actuary", "The student asked about actuaries."),
                Map.of(), null).messages().get(0).content();

        int student = rules.indexOf("[student]");
        int notes = rules.indexOf("[notes]\n- Looked at Actuary\n[/notes]");
        int summary = rules.indexOf("[summary]\nThe student asked about actuaries.\n[/summary]");
        assertThat(student).isPositive();
        assertThat(notes).isGreaterThan(student);
        assertThat(summary).isGreaterThan(notes);
        assertThat(rules).contains("never use them as a source of facts about a career");

        String plain = carrying.composeWith("Q?", List.of(PromptCarryTest.passage("a", 1)), List.of(),
                new PromptBuilder.Stable("Programme: BBIT.", null, " "), Map.of(), null).messages().get(0).content();
        assertThat(plain).doesNotContain("[notes]").doesNotContain("[summary]");
        assertThat(plain).isEqualTo(carrying.compose("Q?", List.of(PromptCarryTest.passage("a", 1)), List.of(),
                "Programme: BBIT.", Map.of(), null).messages().get(0).content());
    }

    @Test
    void theTurnsDroppedFollowTheSawtoothWithCarryingOnAndTheVerbatimCountWithItOff() {
        assertThat(List.of(0, 1, 6, 7, 8, 9, 10, 12, 13).stream().map(carrying::droppedExchanges).toList())
                .containsExactly(0, 0, 0, 3, 3, 3, 6, 6, 9);

        PromptBuilder verbatim = new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(false, 6, 3));
        assertThat(List.of(0, 1, 2, 3, 5).stream().map(verbatim::droppedExchanges).toList()).containsExactly(0, 0, 0, 1, 3);
    }

    @Test
    void theFirstExchangesOfAConversationThatOpensWithTheAssistantIncludeTheOpening() {
        List<Message> history = new ArrayList<>();
        history.add(Message.fromAssistant(1L, "Opening.", new Grounding("0.3.3", List.of()), Instant.now()));
        for (int i = 1; i <= 3; i++) {
            history.add(Message.fromStudent(1L, "Q" + i, Instant.now()));
            history.add(Message.fromAssistant(1L, "A" + i, new Grounding("0.3.3", List.of()), Instant.now()));
        }

        assertThat(PromptBuilder.firstExchanges(history, 2)).extracting(Message::getContent)
                .containsExactly("Opening.", "Q1", "A1", "Q2", "A2");
    }

    @Test
    void betweenTwoDropsEachPromptWithMemoryAndASummaryStillExtendsTheLast() {
        List<Message> history = new ArrayList<>();
        Map<String, RetrievedPassage> index = new LinkedHashMap<>();
        List<ChatMessage> previous = null;
        for (int turn = 1; turn <= 9; turn++) {
            List<RetrievedPassage> found = List.of(PromptCarryTest.passage("t" + turn, 1));
            found.forEach(p -> index.put(p.passageKey(), p));
            int dropped = carrying.droppedExchanges(history);
            PromptBuilder.Stable stable = new PromptBuilder.Stable("Programme: BBIT.", "- Looked at Actuary",
                    dropped == 0 ? null : "Summary of the first " + dropped + " exchanges.");
            Map<String, RetrievedPassage> carried = new LinkedHashMap<>();
            carrying.carriedPassageKeys(history).forEach(k -> carried.put(k, index.get(k)));
            PromptBuilder.Prompt prompt = carrying.composeWith("Question " + turn + "?", found, history, stable, carried, null);
            List<ChatMessage> messages = prompt.messages();

            boolean drop = turn == 8; // eight turns in: seven earlier exchanges, and the first three leave the prompt
            if (previous != null && !drop) {
                assertThat(messages.subList(0, previous.size())).as("turn " + turn + " extends turn " + (turn - 1))
                        .isEqualTo(previous);
            }
            if (drop) {
                assertThat(messages.get(0).content()).contains("Summary of the first 3 exchanges.");
            }
            history.add(Message.fromStudent(1L, "Question " + turn + "?", Instant.now()));
            Message answer = Message.fromAssistant(1L, "Answer " + turn + ".", Grounding.of(
                    new com.careerguidance.backend.knowledge.RetrievalService.Retrieval(found, "0.3.3")),
                    Map.of(PassageNumbers.FIRST, prompt.firstNumber()), Instant.now());
            history.add(answer);
            previous = new ArrayList<>(messages);
            previous.add(new ChatMessage("assistant", answer.getContent()));
        }
    }
}
