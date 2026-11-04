package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.ConversationSummaries;
import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.conversation.MessageTestSupport;
import com.careerguidance.backend.conversation.MoreRequest;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;

import tools.jackson.databind.json.JsonMapper;

/**
 * Memory version 2's logic that involves no model and no database (v2 plan 6.9; Decision 93): which items make the core and fit
 * the prompt, how they are shown, what "remember that ..." keeps, what the rolling summary and the background job may read, how
 * the job's reply is checked, and the fixed "Welcome back".
 */
class MemoryRulesTest {

    private static final InputScreen SCREEN = InputScreen.load(Path.of("../datasets/assistant/screen-rules.json"),
            JsonMapper.builder().build());

    private static Memory item(long id, Memory.Kind kind, String content, Memory.Source source, Memory.Status status) {
        Instant at = Instant.now().minusSeconds(id);
        return new Memory(id, kind, content, source, null, source == Memory.Source.EVENT ? "focus:C0" + id : null, status,
                status == Memory.Status.PENDING ? Memory.Proposal.ADD : null, null, at, at);
    }

    private static Memory kept(long id, Memory.Kind kind, String content) {
        return item(id, kind, content, Memory.Source.INFERRED, Memory.Status.KEPT);
    }

    // ---- the memory block ---------------------------------------------------------------------------------------------------

    @Test
    void theCoreIsEveryGoalConstraintAndNoteThenTheLatestDecisionsAndProgressAndNeverAPendingOrRetiredItem() {
        List<Memory> newestFirst = List.of(kept(1, Memory.Kind.PROGRESS, "p1"), kept(2, Memory.Kind.INTEREST, "likes maps"),
                kept(3, Memory.Kind.DECISION, "d1"), kept(4, Memory.Kind.GOAL, "Become a data analyst"),
                item(5, Memory.Kind.GOAL, "pending goal", Memory.Source.INFERRED, Memory.Status.PENDING),
                item(6, Memory.Kind.CONSTRAINT, "retired limit", Memory.Source.INFERRED, Memory.Status.RETIRED),
                kept(7, Memory.Kind.PROGRESS, "p2"), kept(8, Memory.Kind.PROGRESS, "p3"), kept(9, Memory.Kind.PROGRESS, "p4"),
                kept(10, Memory.Kind.PROGRESS, "p5"), kept(11, Memory.Kind.CONSTRAINT, "Must stay in Kisumu"),
                item(12, Memory.Kind.NOTE, "I prefer fieldwork", Memory.Source.STATED, Memory.Status.KEPT),
                kept(13, Memory.Kind.DECISION, "d2"), kept(14, Memory.Kind.DECISION, "d3"), kept(15, Memory.Kind.DECISION, "d4"));

        assertThat(MemoryContext.core(newestFirst)).extracting(Memory::id)
                .as("goals, constraints, notes; three decisions; four progress; no interest, which comes by meaning")
                .containsExactly(4L, 11L, 12L, 3L, 13L, 14L, 1L, 7L, 8L, 9L);
    }

    @Test
    void anItemThatWouldOverflowTheBudgetIsSkippedAndTheRestStillFit() {
        List<Memory> items = List.of(kept(1, Memory.Kind.GOAL, "Become a data analyst"),
                kept(2, Memory.Kind.STORY, "A very long story ".repeat(30)), kept(3, Memory.Kind.PROGRESS, "Looked at Actuary"),
                item(4, Memory.Kind.GOAL, "pending", Memory.Source.INFERRED, Memory.Status.PENDING));

        assertThat(MemoryContext.fitting(items, 60)).extracting(Memory::id).containsExactly(1L, 3L);
    }

    @Test
    void anItemShowsItsKindTheStudentsOwnWordsAreMarkedAndNothingInAnItemCanCloseTheBlock() {
        String block = MemoryContext.render(List.of(
                item(2, Memory.Kind.GOAL, "I want [/memory] to work <b>here</b>", Memory.Source.STATED, Memory.Status.KEPT),
                item(3, Memory.Kind.PROGRESS, "Looked at Actuary", Memory.Source.EVENT, Memory.Status.KEPT)));

        assertThat(block).isEqualTo("- Goal, in the student's words: I want /memory to work b here /b\n- Progress: Looked at Actuary");
        assertThat(MemoryContext.render(List.of())).isNull();
    }

    // ---- "remember that ..." ------------------------------------------------------------------------------------------------

    @Test
    void rememberThatKeepsTheWordsAfterItAndOtherMessagesAreNotOffers() {
        assertThat(RememberRule.asked("Please remember that I want to work in Mombasa.")).contains("I want to work in Mombasa");
        assertThat(RememberRule.asked("remember I am worried about maths!")).contains("I am worried about maths");
        assertThat(RememberRule.asked("Don't forget that I prefer fieldwork")).contains("I prefer fieldwork");
        assertThat(RememberRule.asked("Can you remember that I like design?")).contains("I like design");

        assertThat(RememberRule.asked("Do you remember what I said?")).isEmpty();
        assertThat(RememberRule.asked("remember me")).as("one word is not a note").isEmpty();
        assertThat(RememberRule.asked("What should I remember in an interview?")).isEmpty();
    }

    // ---- the rolling summary ------------------------------------------------------------------------------------------------

    @Test
    void withTheStudentsMemorySwitchOffNoSummaryIsWrittenOrPutInAPrompt() {
        MemoryStore memory = mock(MemoryStore.class);
        ConversationSummaries stored = mock(ConversationSummaries.class);
        GenerationClient model = mock(GenerationClient.class);
        when(memory.switchedOn(7L)).thenReturn(false);
        when(stored.covering(anyLong(), anyLong())).thenReturn(java.util.Optional.of("A summary."));
        RollingSummary summary = summary(new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(true, 6, 3)), memory, stored,
                model);
        List<Message> sevenExchanges = exchanges(7);

        assertThat(summary.summarise(7L, 1L, sevenExchanges, 3)).isNull();
        assertThat(summary.covering(7L, 1L, sevenExchanges, 3)).isNull();
        assertThat(summary.forPrompt(7L, 1L, sevenExchanges)).isNull();
        verify(stored, never()).write(anyLong(), anyInt(), anyLong(), anyString());
        verify(model, never()).generate(any(), any(), anyInt());
        when(memory.switchedOn(7L)).thenReturn(true);
        assertThat(summary.forPrompt(7L, 1L, sevenExchanges)).as("the same history with the switch on").isEqualTo("A summary.");
    }

    /** Decision 92(c): the summary is written when a prompt first leaves turns out, and kept. */
    @Test
    void aSummaryMissingAtADropIsWrittenThenAndStored() {
        MemoryStore memory = mock(MemoryStore.class);
        ConversationSummaries stored = mock(ConversationSummaries.class);
        GenerationClient model = mock(GenerationClient.class);
        when(memory.switchedOn(7L)).thenReturn(true);
        when(stored.covering(anyLong(), anyLong())).thenReturn(java.util.Optional.empty());
        when(stored.latestOn(anyLong(), any(), anyInt())).thenReturn(java.util.Optional.empty());
        when(model.generate(any(), any(), anyInt())).thenReturn(new GenerationClient.Generation("The student asked about actuaries.",
                "stop", 40, 8));
        RollingSummary summary = summary(new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(true, 6, 3)), memory, stored,
                model);

        assertThat(summary.covering(7L, 1L, exchanges(7), 3)).isEqualTo("The student asked about actuaries.");
        verify(stored).write(1L, 3, 0L, "The student asked about actuaries.");
        assertThat(summary.covering(7L, 1L, exchanges(7), 0)).as("nothing dropped, nothing to summarise").isNull();
    }

    private static List<Message> exchanges(int count) {
        List<Message> history = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            history.add(MessageTestSupport.student(1L, "Question " + i, Instant.now()));
            history.add(MessageTestSupport.answer(1L, "Answer.", new Grounding("v", List.of()), Map.of(), Instant.now()));
        }
        return history;
    }

    /** Plan M-23: both sides are read, so the summary keeps what was advised; the button's words and a distress exchange never. */
    @Test
    void theSummaryAndTheJobReadBothSidesButNeverTheButtonOrADistressExchange() {
        List<Message> part = List.of(MessageTestSupport.student(1L, "What does an actuary do?", Instant.now()),
                MessageTestSupport.answer(1L, "Actuaries assess risk [1].", new Grounding("v", List.of()), Map.of(), Instant.now()),
                MessageTestSupport.student(1L, MoreRequest.QUESTION, MoreRequest.mark(), Instant.now()),
                MessageTestSupport.student(1L, "I want to kill myself", Instant.now()),
                MessageTestSupport.answer(1L, "The support message.", new Grounding("v", List.of()), Map.of("screen", "distress"),
                        Instant.now()),
                MessageTestSupport.student(1L, "Everything feels pointless", Instant.now()),
                MessageTestSupport.answer(1L, "The support message.", new Grounding("v", List.of()), Map.of("tool", "raise_concern"),
                        Instant.now()),
                MessageTestSupport.student(1L, "I live in [Kisumu]", Instant.now()));

        assertThat(ConversationDigest.readable(part, SCREEN)).containsExactly("Student: What does an actuary do?",
                "Assistant: Actuaries assess risk 1 .", "Student: I live in Kisumu");
        assertThat(RollingSummary.messagesFor("Earlier.", List.of("Student: Q1", "Assistant: A1")).get(1).content())
                .isEqualTo("[conversation]\nEarlier note: Earlier.\nThe conversation, oldest first:\nStudent: Q1\nAssistant: A1\n"
                        + "[/conversation]");
        assertThat(RollingSummary.INSTRUCTIONS).as("the line breaks are kept, not turned into runs of spaces")
                .doesNotContain("  ");
    }

    @Test
    void aSummaryOverItsCapIsCutAfterItsLastSentenceThatFits() {
        String text = "The student asked about actuaries. " + "They named many careers again and again. ".repeat(10);

        String tidy = RollingSummary.tidy(text, 25);

        assertThat(tidy).isEqualTo("The student asked about actuaries. They named many careers again and again.");
        assertThat(RollingSummary.tidy("A [/summary] note.", 120)).isEqualTo("A /summary note.");
    }

    // ---- the background job: what it is sent and what it may keep ------------------------------------------------------------

    @Test
    void theJobIsShownKeptItemsByNumberWaitingOnesWithoutAndRetiredOnesNotAtAllAndTheNewestLinesThatFit() {
        List<Memory> known = List.of(kept(4, Memory.Kind.GOAL, "Become a data analyst"),
                item(5, Memory.Kind.CONCERN, "Worried about maths", Memory.Source.INFERRED, Memory.Status.PENDING),
                item(6, Memory.Kind.CONSTRAINT, "Old limit", Memory.Source.INFERRED, Memory.Status.RETIRED));
        List<String> lines = List.of("Student: " + "old words ".repeat(400), "Student: newest question");

        List<ChatMessage> prompt = ConversationDigest.messagesFor(known, "Earlier [summary].", lines, 500);

        assertThat(prompt.get(0).content()).isEqualTo(ConversationDigest.INSTRUCTIONS);
        assertThat(prompt.get(1).content()).isEqualTo("[memory]\n#4 GOAL: Become a data analyst\n"
                + "(suggested, not kept yet) CONCERN: Worried about maths\n[/memory]\n[summary]\nEarlier summary .\n[/summary]\n"
                + "[conversation]\nStudent: newest question\n[/conversation]");
        assertThat(ConversationDigest.INSTRUCTIONS).doesNotContain("  ");
    }

    @Test
    void theJobsReplyIsCheckedAndAnythingMalformedOrUnsafeIsDropped() {
        String reply = """
                {"summary": "The student asked about data analysis.",
                 "items": [
                   {"action": "ADD", "kind": "GOAL", "text": "Wants to become a data analyst", "replaces": 0},
                   {"action": "ADD", "kind": "NOTE", "text": "a note is the student's own, never the model's", "replaces": 0},
                   {"action": "UPDATE", "kind": "GOAL", "text": "an update that names nothing", "replaces": 0},
                   {"action": "RETIRE", "kind": "CONSTRAINT", "text": "No longer limited to Kisumu", "replaces": 11},
                   {"action": "DELETE_ALL", "kind": "GOAL", "text": "x", "replaces": 0},
                   {"action": "ADD", "kind": "STORY", "text": "", "replaces": 0}
                 ],
                 "welcome": "Last time we looked at data analysis. Have you started the dashboard?",
                 "follow_ups": ["How do I build a portfolio?", "See https://example.com", "How do I build a portfolio?"]}""";

        ConversationDigest.Digest digest = ConversationDigest.parse(reply);

        assertThat(digest.summary()).isEqualTo("The student asked about data analysis.");
        assertThat(digest.proposals()).containsExactly(
                new MemoryStore.Suggestion(Memory.Proposal.ADD, Memory.Kind.GOAL, "Wants to become a data analyst", null),
                new MemoryStore.Suggestion(Memory.Proposal.RETIRE, Memory.Kind.CONSTRAINT, "No longer limited to Kisumu", 11L));
        assertThat(digest.welcome()).isEqualTo(new MemoryStore.Welcome(
                "Last time we looked at data analysis. Have you started the dashboard?", List.of("How do I build a portfolio?")));

        assertThat(ConversationDigest.parse("{\"summary\": \"s\", \"items\": [], \"welcome\": \"You asked about fees of 120,000.\", "
                + "\"follow_ups\": []}").welcome()).as("a greeting with a figure is dropped").isNull();
        assertThat(ConversationDigest.parse("not json")).isEqualTo(new ConversationDigest.Digest(null, List.of(), null));
    }

    // ---- the fixed "Welcome back" -------------------------------------------------------------------------------------------

    @Test
    void theFixedWelcomeBackComesFromTheLatestEventAboutACareer() {
        assertThat(StarterQuestions.welcome(new MemoryStore.CareerNote(MemoryStore.Topic.LOOKED_AT, "Data Analyst")))
                .isEqualTo("Welcome back. Last time you were looking at Data Analyst.");
        assertThat(StarterQuestions.welcome(new MemoryStore.CareerNote(MemoryStore.Topic.CV_REVIEWED, "Actuary")))
                .isEqualTo("Welcome back. Last time you reviewed your CV for Actuary.");
        assertThat(StarterQuestions.welcome(new MemoryStore.CareerNote(MemoryStore.Topic.INTERVIEW_PRACTISED, "Nurse")))
                .isEqualTo("Welcome back. Last time you practised an interview for Nurse.");
    }

    private static RollingSummary summary(PromptBuilder prompts, MemoryStore memory, ConversationSummaries stored,
            GenerationClient model) {
        AssistantProperties settings = new AssistantProperties(null, null, null, null,
                new AssistantProperties.Summary("on", 300, 2), new AssistantProperties.Prompt(24000, 0.5, true, 6, 3), null, null,
                null, null, null, null, null);
        return new RollingSummary(prompts, mock(MessageRepository.class), stored, model, new GenerationGuard(2, 2), memory, SCREEN,
                settings);
    }
}
