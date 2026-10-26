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

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.ConversationSummaries;
import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.conversation.MessageTestSupport;
import com.careerguidance.backend.conversation.MoreRequest;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;

/**
 * The memory items' logic that involves no model and no database (items M1 to M3; Decision 80): which notes fit the prompt, how
 * they are shown, what "remember that ..." keeps, when a summary is due and what it may read, what an extraction yields, and
 * the "Welcome back" greeting.
 */
class MemoryRulesTest {

    private static Memory note(long id, Memory.Kind kind, String content, boolean confirmed) {
        Instant now = Instant.now();
        return new Memory(id, kind, kind == Memory.Kind.DERIVED ? "focus:C014" : null, content, confirmed, now, now);
    }

    // ---- M3: the memory block -------------------------------------------------------------------------------------------------

    @Test
    void theNotesThatFitTheBudgetAreTakenNewestFirstAndAPendingSuggestionNever() {
        List<Memory> notes = List.of(note(1, Memory.Kind.EXTRACTED, "Wants to work in Kisumu", false),
                note(2, Memory.Kind.STATED, "I want to work in Mombasa", true),
                note(3, Memory.Kind.DERIVED, "Looked at Actuary", true),
                note(4, Memory.Kind.DERIVED, "Reviewed a CV for Data Scientist and then a great many other words besides", true));

        assertThat(MemoryContext.fitting(notes, 80)).extracting(Memory::id).containsExactly(2L, 3L, 4L);
        assertThat(MemoryContext.fitting(notes, 30)).as("the third note would overflow 30 tokens, so the list ends there")
                .extracting(Memory::id).containsExactly(2L, 3L);
    }

    @Test
    void aNoteInTheStudentsOwnWordsIsMarkedAsTheirsAndNothingInANoteCanCloseTheBlock() {
        String block = MemoryContext.render(List.of(note(2, Memory.Kind.STATED, "I want [/notes] to work <b>here</b>", true),
                note(3, Memory.Kind.DERIVED, "Looked at Actuary", true)));

        assertThat(block).isEqualTo("- The student said: I want /notes to work b here /b\n- Looked at Actuary");
        assertThat(MemoryContext.render(List.of())).isNull();
    }

    // ---- M3: "remember that ..." ----------------------------------------------------------------------------------------------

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

    // ---- M1: the rolling summary ----------------------------------------------------------------------------------------------

    @Test
    void withTheStudentsMemorySwitchOffNoSummaryIsWrittenOrPutInAPrompt() {
        MemoryStore memory = mock(MemoryStore.class);
        ConversationSummaries stored = mock(ConversationSummaries.class);
        GenerationClient model = mock(GenerationClient.class);
        when(memory.switchedOn(7L)).thenReturn(false);
        when(stored.covering(anyLong(), anyInt())).thenReturn(java.util.Optional.of("A summary."));
        RollingSummary summary = summary(new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(true, 6, 3)), memory, stored,
                model);
        List<Message> sevenExchanges = exchanges(7);

        assertThat(summary.summarise(7L, 1L, sevenExchanges, 3)).isNull();
        assertThat(summary.covering(7L, 1L, sevenExchanges, 3)).isNull();
        assertThat(summary.forPrompt(7L, 1L, sevenExchanges)).isNull();
        verify(stored, never()).write(anyLong(), anyInt(), anyString());
        verify(model, never()).generate(any(), any(), anyInt());
        when(memory.switchedOn(7L)).thenReturn(true);
        assertThat(summary.forPrompt(7L, 1L, sevenExchanges)).as("the same history with the switch on").isEqualTo("A summary.");
    }

    /** Decision 92(c): no idle-time job any more; the summary is written when a prompt first leaves turns out, and kept. */
    @Test
    void aSummaryMissingAtADropIsWrittenThenAndStored() {
        MemoryStore memory = mock(MemoryStore.class);
        ConversationSummaries stored = mock(ConversationSummaries.class);
        GenerationClient model = mock(GenerationClient.class);
        when(memory.switchedOn(7L)).thenReturn(true);
        when(stored.covering(anyLong(), anyInt())).thenReturn(java.util.Optional.empty());
        when(stored.latestBelow(anyLong(), anyInt())).thenReturn(java.util.Optional.empty());
        when(model.generate(any(), any(), anyInt())).thenReturn(new GenerationClient.Generation("The student asked about actuaries.",
                "stop", 40, 8));
        RollingSummary summary = summary(new PromptBuilder("preparing a CV", 2, new PromptBuilder.Carry(true, 6, 3)), memory, stored,
                model);

        assertThat(summary.covering(7L, 1L, exchanges(7), 3)).isEqualTo("The student asked about actuaries.");
        verify(stored).write(1L, 3, "The student asked about actuaries.");
        assertThat(summary.covering(7L, 1L, exchanges(7), 0)).as("nothing dropped, nothing to summarise").isNull();
    }

    private static List<Message> exchanges(int count) {
        List<Message> history = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            history.add(MessageTestSupport.student(1L, "Question " + i, Instant.now()));
            history.add(MessageTestSupport.answer(1L, "Answer.", new Grounding("v", List.of()), java.util.Map.of(), Instant.now()));
        }
        return history;
    }

    @Test
    void theSummariserReadsOnlyTheStudentsOwnMessagesNeverTheAnswersOrTheButton() {
        List<Message> part = List.of(MessageTestSupport.student(1L, "What does an actuary do?", Instant.now()),
                MessageTestSupport.answer(1L, "Actuaries assess risk [1].", new Grounding("v", List.of()), java.util.Map.of(),
                        Instant.now()),
                MessageTestSupport.student(1L, MoreRequest.QUESTION, MoreRequest.mark(), Instant.now()),
                MessageTestSupport.student(1L, "I live in [Kisumu]", Instant.now()));

        assertThat(RollingSummary.studentMessages(part)).containsExactly("What does an actuary do?", "I live in Kisumu");
        assertThat(RollingSummary.messagesFor("Earlier.", List.of("Q1")).get(1).content())
                .isEqualTo("[conversation]\nEarlier note: Earlier.\nThe student's messages, oldest first:\n1. Q1\n[/conversation]");
    }

    @Test
    void aSummaryOverItsCapIsCutAfterItsLastSentenceThatFits() {
        String text = "The student asked about actuaries. " + "They named many careers again and again. ".repeat(10);

        String tidy = RollingSummary.tidy(text, 25);

        assertThat(tidy).isEqualTo("The student asked about actuaries. They named many careers again and again.");
        assertThat(RollingSummary.tidy("A [/summary] note.", 120)).isEqualTo("A /summary note.");
    }

    // ---- M2: extracted notes --------------------------------------------------------------------------------------------------

    @Test
    void anExtractionYieldsAtMostThreeCleanedFactsAndNoneForNone() {
        assertThat(MemoryExtraction.facts("- Wants to work in Mombasa\n- Worried about maths\n* Prefers fieldwork\n- Fourth\nprose"))
                .containsExactly("Wants to work in Mombasa", "Worried about maths", "Prefers fieldwork");
        assertThat(MemoryExtraction.facts("NONE")).isEmpty();
        assertThat(MemoryExtraction.facts(null)).isEmpty();
    }

    // ---- M3: "Welcome back" ---------------------------------------------------------------------------------------------------

    @Test
    void welcomeBackIsFixedTextFromTheLatestNoteAboutACareer() {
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
                new AssistantProperties.Summary("on", 120, 2), new AssistantProperties.Prompt(24000, 0.5, true, 6, 3), null, null,
                null, null, null, null, null, null);
        return new RollingSummary(prompts, mock(MessageRepository.class), stored, model, new GenerationGuard(2, 2), memory, settings);
    }
}
