package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.assistant.AssistantProperties.IntentSettings;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.MessageRepository;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;

import tools.jackson.databind.json.JsonMapper;

/**
 * The engine's stages (design record 3.1) with the guidance flow replaced by a recording one: what the engine decides
 * before any retrieval or model call, and what it hands the flow. The model's wording and retrieval are the
 * conversation integration tests' business.
 */
class AssistantEngineTest {

    private static final Path DATASETS = Path.of("../datasets");

    private final MessageRepository messages = mock(MessageRepository.class);
    private final GuidanceFlow guidance = mock(GuidanceFlow.class);
    private final List<List<String>> embedded = new java.util.ArrayList<>();
    private AssistantEngine engine;
    private final ExplorationFlow exploration = mock(ExplorationFlow.class);
    private final InterviewFlow interview = mock(InterviewFlow.class);
    private JdbcTemplate jdbc;
    private EntityVocabulary vocabulary;
    private StudentContext student;
    private final MemoryStore memory = mock(MemoryStore.class);
    private final com.careerguidance.backend.profile.ProfileService profiles =
            mock(com.careerguidance.backend.profile.ProfileService.class);
    private static final ConversationState NEW = ConversationState.empty();

    @BeforeEach
    void anEngineOnTheRealPhraseFile() {
        JsonMapper json = JsonMapper.builder().build();
        EmbeddingClient embeddings = texts -> {
            embedded.add(texts);
            return texts.stream().map(t -> new float[] {1f, 0f}).toList();
        };
        IntentRules rules = IntentRules.load(DATASETS.resolve("assistant/intent-examples.json"), json);
        // the router has its own encoder, so only the engine's own embedding is recorded; its vote is not under test here
        // (a similarity of 2.0 is never reached), only its keyword rules
        EmbeddingClient silent = texts -> texts.stream().map(t -> new float[] {1f, 0f}).toList();
        IntentRouter router = new IntentRouter(rules, silent, new IntentSettings(true, 2.0, 0.04, "x", false));
        FixedReplies fixed = new FixedReplies(NotCoveredReply.load(DATASETS, json), RetrievalRules.load(DATASETS, json));
        jdbc = mock(JdbcTemplate.class);
        vocabulary = mock(EntityVocabulary.class);
        when(vocabulary.current()).thenReturn(new EntityVocabulary.Snapshot(
                new EntityLinker(List.of(new EntityLinker.Career("C014", "Actuary", List.of())), List.of()),
                java.util.Map.of("C014", "Actuary")));
        AssistantProperties settings = new AssistantProperties(null, new AssistantProperties.EntitySettings(true, "x"),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        student = mock(StudentContext.class);
        AssistantTools tools = new AssistantTools(mock(com.careerguidance.backend.recommendation.RecommendationService.class),
                mock(CareerFacts.class), profiles, jdbc,
                RetrievalRules.load(DATASETS, json));
        AssistantProperties memorySettings = new AssistantProperties(null, null, null, null,
                new AssistantProperties.Memory(true, 80, "off"), null, null, null, null, null, null, null, null, null, null, null);
        engine = new AssistantEngine(new GenerationGuard(1, 1), messages, embeddings, vocabulary, student, router, fixed,
                guidance, tools, new AssistantFlows(new OnboardingFlow(mock(SkillSuggestions.class),
                        mock(com.careerguidance.backend.profile.ProfileService.class), RetrievalRules.load(DATASETS, json)),
                exploration, mock(CvCoachingFlow.class), interview), settings, new MemoryContext(memory, memorySettings),
                mock(RollingSummary.class), new RememberRule(memory, RetrievalRules.load(DATASETS, json), memorySettings), memory);
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(List.of());
        when(guidance.handle(any())).thenReturn(new Reply("From the guidance flow.", new Grounding("v", List.of())));
    }

    @Test
    void aConversationInOnboardingGivesItsMessagesToTheFlowNotToTheGuidanceFlow() {
        ConversationState onboarding = ConversationState.empty().inFlow("onboarding", "PROGRAMME", null);

        Reply reply = engine.run(7L, 1L, onboarding, "BBIT");

        assertThat(reply.meta()).containsEntry("flow", "onboarding");
        assertThat(reply.state().step()).isEqualTo("SKILLS");
        assertThat(reply.text()).endsWith(OnboardingFlow.SKILLS_Q);
        verify(guidance, never()).handle(any());
    }

    @Test
    void aStudentSayingTheyWantASteadyIncomeInExplorationIsAnsweringTheFlowNotAskingAboutPay() {
        ConversationState exploring = ConversationState.empty().inFlow("exploration", "EXPECTATIONS", null);
        when(exploration.ownsPayWords()).thenReturn(true);
        when(exploration.handle(any())).thenReturn(new Reply("Next question.", new Grounding("v", List.of())));

        Reply reply = engine.run(7L, 1L, exploring, "A steady income and a chance to learn");

        assertThat(reply.text()).isEqualTo("Next question.");
        assertThat(reply.text()).doesNotStartWith("The platform has no sourced data on pay");
        verify(exploration).handle(any());
    }

    /**
     * Decision 83(g)(1): the triage ends with "Or tell me in your own words", so a message the flow gives back is routed as any other
     * message would be, in a conversation that has left the flow without finishing it.
     */
    @Test
    void aMessageTheFlowGivesBackIsRoutedAsAnyOtherAndTheConversationLeavesTheFlowUnfinished() {
        ConversationState triage = ConversationState.empty().inFlow("exploration", "TRIAGE", null);
        when(exploration.declines(any())).thenReturn(true);

        Reply reply = engine.run(7L, 1L, triage, "What is the STAR method?");

        assertThat(reply.text()).isEqualTo("From the guidance flow.");
        verify(exploration, never()).handle(any());
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().state().flow()).isEqualTo(ConversationState.GUIDANCE);
        // the conversation is stored as guidance, and remembers no finished exploration: the student never finished one
        assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(reply.state().step()).isNull();
        assertThat(reply.state().endedFlow()).isNull();
    }

    @Test
    void aPayQuestionTheFlowGivesBackGetsTheFixedReplyBecauseNoFlowOwnsItsWordsAnyMore() {
        ConversationState triage = ConversationState.empty().inFlow("exploration", "TRIAGE", null);
        when(exploration.declines(any())).thenReturn(true);
        when(exploration.ownsPayWords()).thenReturn(true);

        Reply reply = engine.run(7L, 1L, triage, "How much does a data analyst earn?");

        assertThat(reply.text()).startsWith("The platform has no sourced data on pay");
        verify(exploration, never()).handle(any());
    }

    @Test
    void aMessageTheFlowKeepsIsHandledByTheFlowAsBefore() {
        ConversationState triage = ConversationState.empty().inFlow("exploration", "TRIAGE", null);
        when(exploration.declines(any())).thenReturn(false);
        when(exploration.handle(any())).thenReturn(new Reply("The stuck path.", new Grounding("v", List.of())));

        Reply reply = engine.run(7L, 1L, triage, ExplorationFlow.TRIAGE_STUCK);

        assertThat(reply.text()).isEqualTo("The stuck path.");
        verify(guidance, never()).handle(any());
    }

    @Test
    void aMessageInAPracticeInterviewGoesToTheInterviewFlowEvenWhenItSaysSteadySalary() {
        ConversationState interviewing = new ConversationState("C014", List.of(), null, "interview", "ASKING", null);
        when(interview.ownsPayWords()).thenReturn(true);
        when(interview.handle(any())).thenReturn(new Reply("Guidance. Next question: ...", new Grounding("v", List.of())));

        Reply reply = engine.run(7L, 1L, interviewing, "I took the job for a steady salary and learned to plan my time");

        assertThat(reply.text()).startsWith("Guidance.");
        verify(interview).handle(any());
        verify(guidance, never()).handle(any());
    }

    @Test
    void distressInAPracticeInterviewIsStillAnsweredByTheFixedMessageAndTheFlowIsNotCalled() {
        ConversationState interviewing = new ConversationState("C014", List.of(), null, "interview", "ASKING", null);

        Reply reply = engine.run(7L, 1L, interviewing, "I want to end my life");

        assertThat(reply.text()).startsWith("I'm really sorry you're feeling this way");
        verify(interview, never()).handle(any());
    }

    @Test
    void aPayQuestionInAFlowThatDoesNotOwnPayWordsStillGetsTheFixedReply() {
        ConversationState onboarding = ConversationState.empty().inFlow("onboarding", "SKILLS", null);

        Reply reply = engine.run(7L, 1L, onboarding, "How much does a data analyst earn?");

        assertThat(reply.text()).startsWith("The platform has no sourced data on pay");
    }

    /**
     * Muiyuro's transcript of 2026-10-21, after the exploration: "okay now what?" was refused as not covered, and "what should i
     * do now?" started the four questions again. Both now get the answer built by rule, with no retrieval and no model call, and
     * the conversation stays out of the flow.
     */
    @Test
    void afterTheExplorationAVagueWhatNextGetsTheRuleBuiltAnswerAndNeverTheFlowAgain() {
        ConversationState explored = ConversationState.empty().inFlow(ExplorationFlow.NAME, "LIMITS", null).leaveFlow();
        when(profiles.view(7L)).thenReturn(new com.careerguidance.backend.profile.ProfileView(List.of(), List.of(),
                com.careerguidance.backend.profile.CourseHistory.empty(), List.of()));

        for (String vague : List.of("okay now what?", "what should i do now?")) {
            Reply reply = engine.run(7L, 1L, explored, vague);

            assertThat(reply.text()).as(vague).startsWith(WhatNext.AFTER_EXPLORATION).contains(WhatNext.SET_UP)
                    .doesNotContain("doesn't cover");
            assertThat(reply.meta()).containsEntry("intent", "NEXT_STEP").containsEntry("tool", "next_step");
            assertThat(reply.state().flow()).isEqualTo(ConversationState.GUIDANCE);
            assertThat(reply.state().endedFlow()).isEqualTo(ExplorationFlow.NAME);
        }
        verify(guidance, never()).handle(any());
        verify(exploration, never()).handle(any());
        verify(exploration, never()).begin(any());
    }

    @Test
    void distressInsideAFlowIsStillAnsweredByTheFixedMessage() {
        ConversationState onboarding = ConversationState.empty().inFlow("onboarding", "PROGRAMME", null);

        Reply reply = engine.run(7L, 1L, onboarding, "I want to end my life");

        assertThat(reply.text()).startsWith("I'm really sorry you're feeling this way");
        assertThat(reply.meta()).containsEntry("intent", "DISTRESS");
        verify(guidance, never()).handle(any());
    }

    @Test
    void aQuestionAboutPayGetsTheFixedReplyAndNoRetrievalOrModelCall() {
        Reply reply = engine.run(7L, 1L, NEW, "How much does a data analyst earn?");

        assertThat(reply.text()).startsWith("The platform has no sourced data on pay")
                .contains("preparing a CV").contains("career planning");
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("intent", "PAY_DEMAND").containsEntry("intent_by", "rule");
        verify(guidance, never()).handle(any());
    }

    @Test
    void anOrdinaryQuestionGoesToTheGuidanceFlowWithItsVectorAndItsIntent() {
        Reply reply = engine.run(7L, 1L, NEW, "What is the STAR method?");

        assertThat(reply.text()).isEqualTo("From the guidance flow.");
        assertThat(reply.meta()).containsEntry("intent", "ASK").containsEntry("intent_by", "fallback");
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().userId()).isEqualTo(7L);
        assertThat(turn.getValue().searchVectors()).hasSize(1);
        assertThat(embedded).containsExactly(List.of("What is the STAR method?"));
    }

    @Test
    void aFollowUpEmbedsTheQuestionAndTheJoinedSearchTogetherInOneCall() {
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(List.of(
                com.careerguidance.backend.conversation.MessageTestSupport.student(1L, "What does an actuary do?",
                        Instant.now())));

        engine.run(7L, 1L, NEW, "What should I study to become one?");

        assertThat(embedded).containsExactly(List.of("What should I study to become one?",
                "What does an actuary do? What should I study to become one?"));
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().searchVectors()).hasSize(2);
    }

    @Test
    void aCareerNamedInAMessageTakesTheFocusAndIsRecorded() {
        Reply reply = engine.run(7L, 1L, NEW, "What does an actuary do?");

        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
        assertThat(reply.state().lastIntent()).isEqualTo("ASK");
        assertThat(reply.meta()).containsEntry("focus", "C014");
        assertThat(embedded).as("it names the career, so no extra search is added")
                .containsExactly(List.of("What does an actuary do?"));
    }

    @Test
    void aFollowUpInAConversationAboutACareerIsAlsoSearchedWithTheCareersTitleInFront() {
        ConversationState about = new ConversationState("C014", List.of(), null, null, null, "ASK");

        Reply reply = engine.run(7L, 1L, about, "What should I study for it?");

        assertThat(embedded).containsExactly(List.of("What should I study for it?", "Actuary What should I study for it?"));
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().searchVectors()).hasSize(2);
        assertThat(reply.state().focusCareerId()).as("the focus stays").isEqualTo("C014");
    }

    @Test
    void aPlaceWordIsSearchedAsTheCareerItPointsAt() {
        ConversationState listed = new ConversationState(null, List.of("C001", "C014"), null, null, null, "RECOMMEND");

        Reply reply = engine.run(7L, 1L, listed, "Tell me about the second one");

        assertThat(embedded).containsExactly(List.of("Tell me about the second one", "Actuary Tell me about the second one"));
        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
    }

    @Test
    void theStudentBlockIsReadForTheCallerOnlyAndHandedToTheFlow() {
        when(student.blockFor(7L)).thenReturn("Programme: BBIT.");

        engine.run(7L, 1L, NEW, "What is the STAR method?");

        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().studentBlock()).isEqualTo("Programme: BBIT.");
        verify(student).blockFor(7L);
        verify(student, never()).blockFor(8L);
    }

    @Test
    void aListenerIsToldEachStepOfATurnInOrderAndOnlyTheStepsTheTurnReaches() {
        when(student.enabled()).thenReturn(true);
        List<TurnListener.Step> steps = new java.util.ArrayList<>();
        TurnListener listener = new TurnListener() {
            @Override
            public void status(Step step) {
                steps.add(step);
            }
        };

        engine.run(7L, 1L, NEW, "What is the STAR method?", listener);
        assertThat(steps).containsExactly(TurnListener.Step.UNDERSTANDING, TurnListener.Step.READING_PROFILE,
                TurnListener.Step.SEARCHING);

        steps.clear();
        engine.run(7L, 1L, NEW, "How much does a data analyst earn?", listener);
        assertThat(steps).as("a fixed reply never searches or writes")
                .containsExactly(TurnListener.Step.UNDERSTANDING, TurnListener.Step.READING_PROFILE);

        steps.clear();
        when(student.enabled()).thenReturn(false);
        engine.run(7L, 1L, NEW, "What is the STAR method?", listener);
        assertThat(steps).as("no profile step when the block is off")
                .containsExactly(TurnListener.Step.UNDERSTANDING, TurnListener.Step.SEARCHING);
    }

    @Test
    void aStudentInDistressGetsTheFixedMessageWithNoRetrievalAndNoModelCall() {
        Reply reply = engine.run(7L, 1L, NEW, "I feel hopeless about my future");

        assertThat(reply.text()).startsWith("I'm really sorry you're feeling this way")
                .contains("counselling service").doesNotContainPattern("\\d{4,}");
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(reply.meta()).containsEntry("intent", "DISTRESS").containsEntry("intent_by", "rule");
        verify(guidance, never()).handle(any());
    }

    // --- Item X2 / Decision 66(g): "Tell me more" ------------------------------------------------------------

    private static Grounding fromPassages() {
        return new Grounding("v", List.of(new Grounding.Passage("p#0", "doc", 1, 0.8)));
    }

    private static List<com.careerguidance.backend.conversation.Message> anAnswerFromPassages() {
        return List.of(com.careerguidance.backend.conversation.MessageTestSupport.student(1L, "What does an actuary do?",
                Instant.now()),
                com.careerguidance.backend.conversation.MessageTestSupport.answer(1L, "An answer [1].", fromPassages(),
                        java.util.Map.of("covered", true), Instant.now()));
    }

    @Test
    void anAnswerBuiltFromPassagesOffersTellMeMoreAndAFixedReplyDoesNot() {
        when(guidance.handle(any())).thenReturn(new Reply("From passages [1].", fromPassages(),
                java.util.Map.of("covered", true), null));

        Reply answered = engine.run(7L, 1L, NEW, "What is the STAR method?");
        assertThat(answered.meta().get("actions")).isEqualTo(List.of(java.util.Map.of("kind", "MORE", "target", "MORE",
                "label", "Tell me more")));

        assertThat(engine.run(7L, 1L, NEW, "How much does a data analyst earn?").meta()).doesNotContainKey("actions");

        when(guidance.handle(any())).thenReturn(new Reply("The passages do not answer this question.", fromPassages(),
                java.util.Map.of("covered", true, "citations", List.of()), null));
        assertThat(engine.run(7L, 1L, NEW, "What is the STAR method?").meta())
                .as("a decline kept no marker (Decision 67)").doesNotContainKey("actions");

        when(guidance.handle(any())).thenReturn(new Reply("A fact [1].", fromPassages(), java.util.Map.of("covered", true,
                "citations", List.of(java.util.Map.of("n", 1, "passage", "p#0", "from", "current"))), null));
        assertThat(engine.run(7L, 1L, NEW, "What is the STAR method?").meta()).containsKey("actions");

        when(guidance.handle(any())).thenReturn(new Reply("Longer.", fromPassages(), java.util.Map.of("more", true), null));
        assertThat(engine.run(7L, 1L, NEW, "What is the STAR method?").meta())
                .as("not under a Tell me more answer").doesNotContainKey("actions");
    }

    @Test
    void tellMeMoreMakesNoEmbeddingNoIntentVoteAndNoRetrievalAndLeavesTheState() {
        List<com.careerguidance.backend.conversation.Message> history = anAnswerFromPassages();
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(history);
        when(student.blockFor(7L)).thenReturn("Programme: BBIT.");
        when(guidance.more(anyLong(), any(), any(), any())).thenReturn(new Reply("A fuller answer [1].",
                fromPassages(), java.util.Map.of("covered", true, "more", true), null));
        ConversationState about = new ConversationState("C014", List.of(), null, null, null, "ASK");

        Reply reply = engine.runMore(7L, 1L, about, TurnListener.NONE);

        assertThat(reply.text()).isEqualTo("A fuller answer [1].");
        assertThat(reply.meta()).containsEntry("more", true).containsEntry("focus", "C014")
                .doesNotContainKeys("intent", "intent_by");
        assertThat(reply.meta().get("actions")).as("no second Tell me more; the career's CV and interview buttons stay")
                .isEqualTo(List.of(java.util.Map.of("kind", "OPEN", "target", "CV_REVIEW",
                        "label", "Review my CV for Actuary", "career_id", "C014"),
                        java.util.Map.of("kind", "OPEN", "target", "INTERVIEW",
                                "label", "Practise an interview for Actuary", "career_id", "C014")));
        assertThat(reply.state()).as("the conversation's state is left as it was").isNull();
        assertThat(embedded).isEmpty();
        verify(guidance, never()).handle(any());
        verify(guidance).more(7L, history, new com.careerguidance.backend.conversation.PromptBuilder.Stable("Programme: BBIT.", null, null),
                TurnListener.NONE);
    }

    @Test
    void tellMeMoreIsRefusedWhereTheButtonIsNeverShownAndNothingIsGenerated() {
        // an empty conversation, a fixed reply, and a reply that was itself a Tell me more
        for (List<com.careerguidance.backend.conversation.Message> history : List.of(List.<com.careerguidance.backend.conversation.Message>of(),
                List.of(com.careerguidance.backend.conversation.MessageTestSupport.student(1L, "Hi", Instant.now()),
                        com.careerguidance.backend.conversation.MessageTestSupport.answer(1L, "Fixed.", new Grounding("v",
                                List.of()), java.util.Map.of(), Instant.now())),
                List.of(com.careerguidance.backend.conversation.MessageTestSupport.student(1L, "Why?", Instant.now()),
                        com.careerguidance.backend.conversation.MessageTestSupport.answer(1L, "The passages do not answer this.",
                                fromPassages(), java.util.Map.of("citations", List.of()), Instant.now())),
                List.of(com.careerguidance.backend.conversation.MessageTestSupport.student(1L, "Tell me more", Instant.now()),
                        com.careerguidance.backend.conversation.MessageTestSupport.answer(1L, "More.", fromPassages(),
                                java.util.Map.of("more", true), Instant.now())))) {
            when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(history);

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> engine.runMore(7L, 1L, NEW, TurnListener.NONE))
                    .isInstanceOf(com.careerguidance.backend.conversation.MoreNotAvailableException.class);
        }
        verify(guidance, never()).more(anyLong(), any(), any(), any());
    }

    @Test
    void tellMeMoreWhoseSourcePassagesAreGoneGetsAFixedReplyWithNoModelCall() {
        when(messages.findByConversationIdOrderByIdAsc(1L)).thenReturn(anAnswerFromPassages());
        when(guidance.more(anyLong(), any(), any(), any())).thenReturn(null);

        Reply reply = engine.runMore(7L, 1L, NEW, TurnListener.NONE);

        assertThat(reply.text()).startsWith("I can't add to that answer now");
        assertThat(reply.grounding().passages()).isEmpty();
    }

    @Test
    void theButtonsForTheTurnAreStoredWithItsNotes() {
        Reply reply = engine.run(7L, 1L, NEW, "What does an actuary do?");

        assertThat(reply.meta()).containsKey("actions");
        assertThat(reply.meta().get("actions")).isEqualTo(List.of(java.util.Map.of("kind", "OPEN", "target", "CV_REVIEW",
                "label", "Review my CV for Actuary", "career_id", "C014"),
                java.util.Map.of("kind", "OPEN", "target", "INTERVIEW",
                        "label", "Practise an interview for Actuary", "career_id", "C014")));
        assertThat(engine.run(7L, 1L, NEW, "What is the STAR method?").meta()).doesNotContainKey("actions");
    }

    // ---- memory (items M1 and M3; Decision 80) --------------------------------------------------------------------------------

    @Test
    void rememberThatIsOfferedBackAsACardWithNoModelCallAndNothingIsKeptUntilTheClick() {
        when(memory.enabled(7L)).thenReturn(true);

        Reply reply = engine.run(7L, 1L, NEW, "Please remember that I want to work in Mombasa.");

        assertThat(reply.text()).isEqualTo(RememberRule.OFFER);
        assertThat(reply.meta().get("cards")).isEqualTo(List.of(java.util.Map.of("type", "CONFIRM", "action", "REMEMBER",
                "note", "I want to work in Mombasa", "prompt", "Remember \u201cI want to work in Mombasa\u201d?")));
        verify(guidance, never()).handle(any());
        verify(memory, never()).remember(anyLong(), any());
    }

    @Test
    void rememberThatWithMemorySwitchedOffSaysSoAndOffersTheProfile() {
        when(memory.enabled(7L)).thenReturn(false);

        Reply reply = engine.run(7L, 1L, NEW, "remember that I am worried about maths");

        assertThat(reply.text()).isEqualTo(RememberRule.SWITCHED_OFF);
        assertThat(reply.meta()).doesNotContainKey("cards");
        verify(guidance, never()).handle(any());
    }

    @Test
    void theNotesAreChosenAtTheFirstTurnForTheCallerOnlyAndKeptInTheStateAfterwards() {
        when(memory.enabled(7L)).thenReturn(true);
        Instant now = Instant.now();
        Memory looked = new Memory(11L, Memory.Kind.DERIVED, "focus:C014", "Looked at Actuary", true, now, now);
        Memory said = new Memory(12L, Memory.Kind.STATED, null, "I want to work in Mombasa", true, now, now);
        when(memory.usable(7L)).thenReturn(List.of(said, looked));
        when(memory.usableByIds(7L, List.of(12L, 11L))).thenReturn(List.of(said, looked));

        Reply reply = engine.run(7L, 1L, NEW, "What is the STAR method?");

        assertThat(reply.state().memoryIds()).containsExactly(12L, 11L);
        ArgumentCaptor<TurnContext> turn = ArgumentCaptor.forClass(TurnContext.class);
        verify(guidance).handle(turn.capture());
        assertThat(turn.getValue().memoryBlock())
                .isEqualTo("- The student said: I want to work in Mombasa\n- Looked at Actuary");
        verify(memory, never()).usable(8L);

        // a later turn renders the chosen notes and never chooses again, so the prompt's start does not change
        engine.run(7L, 1L, reply.state(), "And the CAR method?");
        verify(memory, org.mockito.Mockito.times(1)).usable(7L);
    }

    @Test
    void aCareerThatTakesTheFocusIsRememberedOnceForTheCaller() {
        engine.run(7L, 1L, NEW, "What does an actuary do?");
        engine.run(7L, 1L, new ConversationState("C014", List.of(), null, null, null, "ASK"), "What should I study for it?");

        verify(memory, org.mockito.Mockito.times(1)).noteCareer(7L, MemoryStore.Topic.LOOKED_AT, "C014");
    }
}
