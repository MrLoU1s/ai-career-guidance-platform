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
 * Decision 65: earlier turns are carried with the passages they were answered from, shown exactly as they were shown then,
 * so each prompt extends the last and Ollama (whose Gemma 4 reuses only a prompt's extension) reads only what is new.
 * The property that matters is tested directly: the messages of turn N's prompt, then its answer, are the first messages
 * of turn N+1's.
 */
class PromptCarryTest {

    private final PromptBuilder carrying = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3));

    private static RetrievedPassage passage(String key, int rank) {
        return new RetrievedPassage(key, "doc", "Doc title", "Text of " + key + ".", rank, 0.9 - rank / 100.0);
    }

    /** What a conversation holds after {@code turns} turns, built the way the engine stores it. */
    private static final class Conversation {
        final List<Message> history = new ArrayList<>();
        final Map<String, RetrievedPassage> index = new LinkedHashMap<>();
        final List<ChatMessage> lastPrompt = new ArrayList<>();

        List<ChatMessage> ask(PromptBuilder builder, int turn) {
            List<RetrievedPassage> found = List.of(passage("t" + turn + "a", 1), passage("t" + turn + "b", 2));
            found.forEach(p -> index.put(p.passageKey(), p));
            String question = "Question " + turn + "?";
            List<ChatMessage> prompt = builder.build(question, found, history, "Programme: BBIT.",
                    index(builder.carriedPassageKeys(history)));
            lastPrompt.clear();
            lastPrompt.addAll(prompt);
            history.add(Message.fromStudent(1L, question, Instant.now()));
            history.add(Message.fromAssistant(1L, "Answer " + turn + ".", Grounding.of(
                    new com.careerguidance.backend.knowledge.RetrievalService.Retrieval(found, "0.3.3")), Instant.now()));
            return prompt;
        }

        Map<String, RetrievedPassage> index(List<String> keys) {
            Map<String, RetrievedPassage> loaded = new LinkedHashMap<>();
            keys.forEach(k -> {
                if (index.containsKey(k)) {
                    loaded.put(k, index.get(k));
                }
            });
            return loaded;
        }
    }

    @Test
    void eachPromptIsTheLastOneFollowedByItsAnswerAndTheNewQuestion() {
        Conversation c = new Conversation();
        List<ChatMessage> first = c.ask(carrying, 1);
        List<ChatMessage> second = c.ask(carrying, 2);
        List<ChatMessage> third = c.ask(carrying, 3);

        List<ChatMessage> firstThenItsAnswer = new ArrayList<>(first);
        firstThenItsAnswer.add(ChatMessage.assistant("Answer 1."));
        assertThat(second.subList(0, firstThenItsAnswer.size())).isEqualTo(firstThenItsAnswer);
        assertThat(second).hasSize(firstThenItsAnswer.size() + 1);

        List<ChatMessage> secondThenItsAnswer = new ArrayList<>(second);
        secondThenItsAnswer.add(ChatMessage.assistant("Answer 2."));
        assertThat(third.subList(0, secondThenItsAnswer.size())).isEqualTo(secondThenItsAnswer);
        // the earlier questions are shown with their passages, as they were
        assertThat(third.get(1).content()).contains("[1] Doc title\nText of t1a.").endsWith("Student's question: Question 1?");
    }

    @Test
    void theWindowDropsTheOldestThreeTogetherThenGrowsAgain() {
        PromptBuilder.Carry carry = new PromptBuilder.Carry(true, 6, 3);

        List<Integer> kept = new ArrayList<>();
        for (int exchanges = 0; exchanges <= 12; exchanges++) {
            kept.add(carry.keep(exchanges));
        }

        assertThat(kept).containsExactly(0, 1, 2, 3, 4, 5, 6, 4, 5, 6, 4, 5, 6);
    }

    @Test
    void theStartOfThePromptChangesOnlyWhenTheWindowDrops() {
        Conversation c = new Conversation();
        List<List<ChatMessage>> prompts = new ArrayList<>();
        for (int turn = 1; turn <= 10; turn++) {
            prompts.add(c.ask(carrying, turn));
        }

        // turn 8 follows 7 exchanges, so three went; turns 9 and 10 extend turn 8's prompt
        assertThat(prompts.get(8).subList(0, prompts.get(7).size())).isEqualTo(prompts.get(7));
        assertThat(prompts.get(9).subList(0, prompts.get(8).size())).isEqualTo(prompts.get(8));
        assertThat(prompts.get(7).get(1).content()).endsWith("Question 4?");
        assertThat(prompts.get(6).get(1).content()).endsWith("Question 1?");
        assertThat(prompts.get(7).subList(0, 2)).isNotEqualTo(prompts.get(6).subList(0, 2));
    }

    @Test
    void aTurnWhosePassagesCannotBeLoadedIsCarriedAsItsQuestionAlone() {
        Conversation c = new Conversation();
        c.ask(carrying, 1);
        c.index.clear();

        List<ChatMessage> prompt = carrying.build("Question 2?", List.of(passage("t2a", 1)), c.history, null, Map.of());

        assertThat(prompt.get(1).content()).isEqualTo("Question 1?");
        assertThat(prompt.get(2).content()).isEqualTo("Answer 1.");
    }

    @Test
    void withCarryingOffTheLastExchangesAreCarriedAsPlainQuestionsAndAnswers() {
        PromptBuilder plain = new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(false, 6, 3));
        Conversation c = new Conversation();
        for (int turn = 1; turn <= 3; turn++) {
            c.ask(plain, turn);
        }

        List<ChatMessage> prompt = plain.build("Question 4?", List.of(), c.history, null, Map.of());

        assertThat(prompt).extracting(ChatMessage::content).containsExactly(plain.systemInstructions(), "Question 2?",
                "Answer 2.", "Question 3?", "Answer 3.", "Passages:\n\nStudent's question: Question 4?");
        assertThat(plain.carriedPassageKeys(c.history)).isEmpty();
    }
}
