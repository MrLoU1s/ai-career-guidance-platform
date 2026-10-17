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
 * of turn N+1's. Decision 66 numbers the passages once across the conversation, so a carried turn keeps its numbers;
 * "Tell me more" is a fixed request after the conversation.
 */
class PromptCarryTest {

    private final PromptBuilder carrying = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3));

    static RetrievedPassage passage(String key, int rank) {
        return new RetrievedPassage(key, "doc", "Doc title", "Text of " + key + ".", rank, 0.9 - rank / 100.0);
    }

    /** What a conversation holds after {@code turns} turns, built the way the engine stores it. */
    static final class Conversation {
        final List<Message> history = new ArrayList<>();
        final Map<String, RetrievedPassage> index = new LinkedHashMap<>();
        final List<ChatMessage> lastPrompt = new ArrayList<>();

        List<ChatMessage> ask(PromptBuilder builder, int turn) {
            return prompt(builder, turn).messages();
        }

        PromptBuilder.Prompt prompt(PromptBuilder builder, int turn) {
            List<RetrievedPassage> found = List.of(passage("t" + turn + "a", 1), passage("t" + turn + "b", 2));
            found.forEach(p -> index.put(p.passageKey(), p));
            String question = "Question " + turn + "?";
            PromptBuilder.Prompt prompt = builder.compose(question, found, history, "Programme: BBIT.",
                    index(builder.carriedPassageKeys(history)));
            lastPrompt.clear();
            lastPrompt.addAll(prompt.messages());
            history.add(Message.fromStudent(1L, question, Instant.now()));
            // stored the way the guidance flow stores it: the number of the answer's first passage goes in its notes
            history.add(Message.fromAssistant(1L, "Answer " + turn + ".", Grounding.of(
                    new com.careerguidance.backend.knowledge.RetrievalService.Retrieval(found, "0.3.3")),
                    Map.of(PassageNumbers.FIRST, prompt.firstNumber()), Instant.now()));
            return prompt;
        }

        /** The button: the fixed request after the conversation, stored the way the engine stores it. */
        PromptBuilder.Prompt askMore(PromptBuilder builder) {
            PromptBuilder.Prompt prompt = builder.composeMore(history, "Programme: BBIT.",
                    index(builder.moreSourceKeys(history)));
            Grounding previous = history.getLast().getGrounding();
            history.add(Message.fromStudent(1L, MoreRequest.QUESTION, MoreRequest.mark(), Instant.now()));
            history.add(Message.fromAssistant(1L, "A fuller answer.", new Grounding("0.3.3", previous.retrieved()),
                    MoreRequest.mark(), Instant.now()));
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

    // --- Decision 66(a): passages are numbered once across the conversation ----------------------------------

    @Test
    void passagesAreNumberedOnceAcrossTheConversationAndACarriedTurnKeepsItsNumbers() {
        Conversation c = new Conversation();
        PromptBuilder.Prompt first = c.prompt(carrying, 1);
        PromptBuilder.Prompt second = c.prompt(carrying, 2);

        assertThat(first.firstNumber()).isEqualTo(1);
        assertThat(second.firstNumber()).isEqualTo(3);
        assertThat(second.messages().get(1).content()).contains("[1] Doc title\nText of t1a.")
                .contains("[2] Doc title\nText of t1b.").doesNotContain("[3]");
        assertThat(second.messages().getLast().content()).contains("[3] Doc title\nText of t2a.")
                .contains("[4] Doc title\nText of t2b.");
        // the markers the answer may use are exactly the numbers in this prompt, and each stands for its passage
        assertThat(second.known()).containsExactlyInAnyOrder(1, 2, 3, 4);
        assertThat(second.shown().get(2).passage().passageId()).isEqualTo("t1b");
        assertThat(second.shown().get(2).current()).isFalse();
        assertThat(second.shown().get(3).passage().passageId()).isEqualTo("t2a");
        assertThat(second.shown().get(3).current()).isTrue();
    }

    @Test
    void theWindowDroppingTheOldestTurnsDoesNotRenumberTheOthersOrReuseTheirNumbers() {
        Conversation c = new Conversation();
        PromptBuilder.Prompt last = null;
        for (int turn = 1; turn <= 8; turn++) {
            last = c.prompt(carrying, turn);
        }

        // turn 8 follows seven turns, so the oldest three went; its first number is still the next after turn 7's
        assertThat(last.firstNumber()).isEqualTo(15);
        assertThat(last.known()).doesNotContain(1, 2, 3, 4, 5, 6).contains(7, 8, 13, 14, 15, 16);
        assertThat(last.messages().get(1).content()).contains("[7] Doc title\nText of t4a.");
    }

    @Test
    void aMessageStoredBeforeNumberingIsShownFromOneAndTheNextTurnStartsAfterIt() {
        List<Message> history = List.of(
                Message.fromStudent(1L, "Old question?", Instant.now()),
                Message.fromAssistant(1L, "Old answer.", Grounding.of(new com.careerguidance.backend.knowledge
                        .RetrievalService.Retrieval(List.of(passage("old1", 1), passage("old2", 2), passage("old3", 3)),
                                "0.3.3")), Instant.now()));
        Map<String, RetrievedPassage> loaded = Map.of("old1", passage("old1", 1), "old2", passage("old2", 2),
                "old3", passage("old3", 3));

        PromptBuilder.Prompt prompt = carrying.compose("Next?", List.of(passage("new1", 1)), history, null, loaded);

        assertThat(prompt.messages().get(1).content()).contains("[1] Doc title\nText of old1.")
                .contains("[3] Doc title\nText of old3.");
        assertThat(prompt.firstNumber()).isEqualTo(4);
        assertThat(prompt.messages().getLast().content()).contains("[4] Doc title\nText of new1.");
    }

    @Test
    void aTurnCarriedAsItsQuestionAloneShowsNoNumbersSoItsNumbersAreNotKnown() {
        Conversation c = new Conversation();
        c.prompt(carrying, 1);
        c.index.clear();

        PromptBuilder.Prompt second = carrying.compose("Question 2?", List.of(passage("t2a", 1)), c.history, null,
                Map.of());

        assertThat(second.known()).containsExactly(3);
        assertThat(second.firstNumber()).as("the numbers are still not reused").isEqualTo(3);
    }

    // --- Decision 66(g): "Tell me more" ------------------------------------------------------------------------

    @Test
    void tellMeMoreSendsTheFixedRequestAfterTheConversationAndShowsNoNewPassages() {
        Conversation c = new Conversation();
        c.prompt(carrying, 1);
        List<ChatMessage> previous = new ArrayList<>(c.lastPrompt);
        previous.add(ChatMessage.assistant("Answer 1."));

        PromptBuilder.Prompt more = c.askMore(carrying);

        assertThat(more.messages().subList(0, previous.size())).as("it extends the last prompt").isEqualTo(previous);
        assertThat(more.messages().getLast().content()).isEqualTo("Student's request: Tell me more.\n"
                + "(Answer the previous question more fully, in about 200 words, using the numbered passages already "
                + "given in this conversation. Add what your last answer left out instead of repeating it. Every rule "
                + "above still applies.)");
        assertThat(more.known()).containsExactlyInAnyOrder(1, 2);
        assertThat(more.shown().values()).allMatch(PromptBuilder.Prompt.Shown::current);
    }

    @Test
    void aCarriedTellMeMoreIsRenderedWithTheSameFixedTextAndTheNextTurnNumbersAfterTheLastNewPassages() {
        Conversation c = new Conversation();
        c.prompt(carrying, 1);
        PromptBuilder.Prompt more = c.askMore(carrying);

        PromptBuilder.Prompt next = c.prompt(carrying, 2);

        assertThat(next.messages().get(3).content()).isEqualTo(more.messages().getLast().content());
        assertThat(next.messages().get(4).content()).isEqualTo("A fuller answer.");
        assertThat(next.firstNumber()).as("the fuller answer showed no new passages").isEqualTo(3);
    }

    @Test
    void withCarryingOffTellMeMoreResendsThePreviousPassagesUnderTheirNumbers() {
        PromptBuilder plain = new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(false, 6, 3));
        Conversation c = new Conversation();
        c.prompt(plain, 1);
        c.prompt(plain, 2);

        PromptBuilder.Prompt more = plain.composeMore(c.history, null, c.index(plain.moreSourceKeys(c.history)));

        assertThat(more.messages().getLast().content()).startsWith("Passages:\n\n[3] Doc title\nText of t2a.")
                .contains("[4] Doc title\nText of t2b.").endsWith("Every rule above still applies.)");
        assertThat(more.messages().get(more.messages().size() - 2).content()).isEqualTo("Answer 2.");
        assertThat(more.known()).containsExactlyInAnyOrder(3, 4);
    }

    @Test
    void tellMeMoreIsRefusedAfterAFixedReplyAfterAnotherTellMeMoreAndWhenThePassagesAreGone() {
        Conversation c = new Conversation();
        c.prompt(carrying, 1);
        assertThat(MoreRequest.canFollow(c.history)).isTrue();

        Map<String, RetrievedPassage> kept = new LinkedHashMap<>(c.index);
        c.index.clear();
        assertThat(carrying.composeMore(c.history, null, c.index(carrying.moreSourceKeys(c.history))))
                .as("the passages it would answer from are no longer in the index").isNull();

        c.index.putAll(kept);
        c.askMore(carrying);
        assertThat(MoreRequest.canFollow(c.history)).as("not under a Tell me more answer").isFalse();
        assertThat(carrying.composeMore(c.history, null, c.index(carrying.moreSourceKeys(c.history)))).isNull();

        List<Message> fixed = List.of(Message.fromStudent(1L, "Hi", Instant.now()),
                Message.fromAssistant(1L, "Fixed.", new Grounding("0.3.3", List.of()), Instant.now()));
        assertThat(MoreRequest.canFollow(fixed)).as("not under a reply built from no passage").isFalse();
        assertThat(MoreRequest.canFollow(List.of())).isFalse();
    }

    // --- Decision 66(e): a cited carried passage -----------------------------------------------------------------

    @Test
    void aCarriedPassageAnAnswerCitedIsListedAsCarriedAndIsNotRenderedAgainAsPartOfThatTurn() {
        Conversation c = new Conversation();
        c.prompt(carrying, 1);
        Grounding.Passage cited = c.history.getLast().getGrounding().passages().get(0);
        Grounding withCarried = new Grounding("0.3.3", List.of(new Grounding.Passage("t2a", "doc", 1, 0.89)))
                .withCarried(List.of(cited));
        c.history.add(Message.fromStudent(1L, "Question 2?", Instant.now()));
        c.history.add(Message.fromAssistant(1L, "Answer 2.", withCarried, Map.of(PassageNumbers.FIRST, 3), Instant.now()));
        c.index.put("t2a", passage("t2a", 1));

        assertThat(withCarried.passages()).extracting(Grounding.Passage::carried).containsExactly(false, true);
        assertThat(withCarried.retrieved()).extracting(Grounding.Passage::passageId).containsExactly("t2a");
        assertThat(carrying.carriedPassageKeys(c.history)).containsExactly("t1a", "t1b", "t2a");
        PromptBuilder.Prompt third = carrying.compose("Q3?", List.of(passage("t3a", 1)), c.history, null,
                c.index(carrying.carriedPassageKeys(c.history)));
        assertThat(third.messages().get(3).content()).contains("[3] Doc title\nText of t2a.").doesNotContain("[1]");
        assertThat(third.firstNumber()).isEqualTo(4);
    }

    // --- Decision 67: the button needs a kept marker -----------------------------------------------------------

    private static List<Message> answered(Map<String, Object> notes) {
        return List.of(Message.fromStudent(1L, "Question?", Instant.now()), Message.fromAssistant(1L, "Answer.",
                new Grounding("0.3.3", List.of(new Grounding.Passage("t1a", "doc", 1, 0.9))), notes, Instant.now()));
    }

    @Test
    void tellMeMoreNeedsAKeptMarkerWhereMarkersAreRecordedAndFallsBackToPassagesWhereTheyAreNot() {
        Map<String, Object> kept = Map.of(MoreRequest.CITATIONS, List.of(Map.of("n", 1, "passage", "t1a", "from", "current")));

        assertThat(MoreRequest.canFollow(answered(kept))).as("a marker was kept").isTrue();
        assertThat(MoreRequest.canFollow(answered(Map.of(MoreRequest.CITATIONS, List.of()))))
                .as("a decline: passages were retrieved but none was used").isFalse();
        assertThat(MoreRequest.canFollow(answered(Map.of("covered", true)))).as("no markers recorded: Decision 66(g)").isTrue();
        assertThat(MoreRequest.canFollow(answered(Map.of()))).isTrue();

        Grounding fromPassages = new Grounding("0.3.3", List.of(new Grounding.Passage("t1a", "doc", 1, 0.9)));
        assertThat(MoreRequest.canFollow(fromPassages, kept)).isTrue();
        assertThat(MoreRequest.canFollow(fromPassages, Map.of(MoreRequest.CITATIONS, List.of()))).isFalse();
        assertThat(MoreRequest.canFollow(fromPassages, Map.of())).isTrue();
        assertThat(MoreRequest.canFollow(fromPassages, Map.of(MoreRequest.CITATIONS, List.of("x"), MoreRequest.MARK, true)))
                .as("never under a Tell me more answer").isFalse();
    }

    @Test
    void aDeclineIsNotExtendedEvenThoughItsPassagesAreStillInTheIndex() {
        List<Message> decline = answered(Map.of(MoreRequest.CITATIONS, List.of()));

        assertThat(carrying.composeMore(decline, null, Map.of("t1a", passage("t1a", 1)))).isNull();
    }
}
