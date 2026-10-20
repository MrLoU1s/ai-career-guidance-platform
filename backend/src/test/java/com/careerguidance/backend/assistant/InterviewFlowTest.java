package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.conversation.Grounding;
import com.careerguidance.backend.conversation.Message;
import com.careerguidance.backend.conversation.MessageTestSupport;
import com.careerguidance.backend.conversation.PromptBuilder;
import com.careerguidance.backend.knowledge.KnowledgeBaseUnavailableException;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.knowledge.RetrievalService;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

import tools.jackson.databind.json.JsonMapper;

/**
 * Item G3 (FR-06; Decision 69(c)): the practice interview's steps. The model is a stub whose reply each test sets; the index and
 * the database are stood in for. What is tested is what the platform does around the model: the fixed opening, the passages shown
 * once, the split of the reply and its two fallbacks, the checks on the guidance, the closing and the stop, and FR-06's
 * exceptions (no career, an answer too long, a model that fails, a session that has finished).
 */
class InterviewFlowTest {

    private static final long STUDENT = 7L;
    private static final long CONVERSATION = 1L;
    /** What the first answer of an example-only session reads: the career and the common questions, then the STAR method's passages. */
    private static final List<String> SECTIONS = List.of("profile-c014#what-this-career-is", "profile-c014#skills-the-work-draws-on",
            "common-interview-questions#questions-about-your-work-history",
            "common-interview-questions#questions-about-your-strengths",
            "star-method#what-star-stands-for", "star-method#how-to-use-it");
    private static final List<String> STAR = List.of("star-method#what-star-stands-for", "star-method#how-to-use-it");
    private static final List<String> CAR = List.of("car-method#what-the-three-parts-mean", "car-method#choosing-and-shaping-examples");
    private static final List<String> PPF = List.of("present-past-future-method#the-three-parts",
            "present-past-future-method#length-and-delivery");
    private static final List<String> STRENGTHS = List.of("strengths-question-method#the-three-steps",
            "strengths-question-method#mistakes-to-avoid");

    /** A model that says what the test told it to, and remembers what it was asked and under which cap. */
    static final class Stub implements GenerationClient {
        final List<List<ChatMessage>> asked = new ArrayList<>();
        final List<Integer> caps = new ArrayList<>();
        String reply = "";
        String doneReason = "stop";
        RuntimeException fails;

        @Override
        public Generation generate(List<ChatMessage> messages) {
            asked.add(messages);
            if (fails != null) {
                throw fails;
            }
            return new Generation(reply, doneReason, 100, 50);
        }

        @Override
        public Generation generate(List<ChatMessage> messages, Consumer<String> onDelta, int maxTokens) {
            caps.add(maxTokens);
            return generate(messages, onDelta);
        }
    }

    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final CareerFacts careers = mock(CareerFacts.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Stub model = new Stub();
    private final PromptBuilder prompts = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3),
            id -> id.equals("star-method") ? "UK guidance" : null);
    private InterviewFlow flow;

    /** A flow whose session asks the given kinds of question in order; null is the setting's own starting plan. */
    private InterviewFlow flowWithPlan(List<String> plan) {
        AssistantProperties settings = new AssistantProperties(null, null, null, null, null, null,
                new AssistantProperties.Prompt(7000, true, 6, 3), null, null, new AssistantProperties.Citations(true), null, null,
                null, null, null, null, new AssistantProperties.Interview(5, 240, 1200, null, plan, null));
        GuidanceFlow guidance = new GuidanceFlow(retrieval, mock(NotCoveredReplies.class), prompts, model, new GenerationGuard(1, 1),
                settings);
        RetrievalRules rules = RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build());
        return new InterviewFlow(guidance, prompts, retrieval, careers, jdbc, settings, rules);
    }

    @BeforeEach
    void aFlowOverAFakeIndexAndAStubModel() {
        // most tests below are about what every session does, so they ask examples only, as every session did before Decision 74
        flow = flowWithPlan(List.of("EXAMPLE"));

        // the fake index answers for the sections asked, one passage each, titled by its place in the question, as the real one would
        Map<String, RetrievedPassage> index = new LinkedHashMap<>();
        when(retrieval.passagesOfSections(any(), any())).thenAnswer(call -> {
            List<String> asked = call.getArgument(0);
            List<RetrievedPassage> found = new ArrayList<>();
            for (int i = 0; i < asked.size(); i++) {
                String key = asked.get(i) + "#0";
                RetrievedPassage passage = new RetrievedPassage(key, key.substring(0, key.indexOf('#')), "Title " + (i + 1),
                        "Text " + (i + 1) + ".", i + 1, 0.5 - i / 100.0);
                found.add(passage);
                index.putIfAbsent(key, passage);
            }
            return found;
        });
        when(retrieval.passagesByKey(any())).thenAnswer(call -> {
            Map<String, RetrievedPassage> found = new LinkedHashMap<>();
            for (Object key : (java.util.Collection<?>) call.getArgument(0)) {
                if (index.containsKey(key)) {
                    found.put((String) key, index.get(key));
                }
            }
            return found;
        });
        when(careers.of("C014")).thenReturn(Optional.of(Map.of("careerId", "C014", "title", "Actuary",
                "requiredSkills", List.of("Mathematics", "Statistics"))));
        when(jdbc.queryForList(startsWith("SELECT career_id FROM conversations"), eq(String.class), eq(CONVERSATION), eq(STUDENT)))
                .thenReturn(List.of("C014"));
        when(jdbc.queryForList(startsWith("SELECT title FROM career_records"), eq(String.class), eq("C014")))
                .thenReturn(List.of("Actuary"));
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------

    private static Message stored(Reply reply) {
        return MessageTestSupport.answer(CONVERSATION, reply.text(), reply.grounding(), reply.meta(), Instant.now());
    }

    private static Message said(String text) {
        return MessageTestSupport.student(CONVERSATION, text, Instant.now());
    }

    private TurnContext turn(String said, List<Message> history, ConversationState state) {
        return new TurnContext(STUDENT, CONVERSATION, said, history, state, List.of(new float[] {1f}), Detection.rule(Intent.ASK),
                Entities.NONE, "Programme: BBIT.", Map.of("C014", "Actuary"), TurnListener.NONE);
    }

    private TurnContext turn(String said, List<Message> history) {
        return turn(said, history, new ConversationState("C014", List.of(), null, "interview", "ASKING", null));
    }

    /** The session after its opening and the given answers, each answered by the model with {@code replyText}. */
    private List<Message> after(int answers, String replyText) {
        List<Message> history = new ArrayList<>(List.of(stored(flow.begin("C014"))));
        model.reply = replyText;
        for (int i = 1; i <= answers; i++) {
            Reply reply = flow.handle(turn("Answer " + i, new ArrayList<>(history)));
            history.add(said("Answer " + i));
            history.add(stored(reply));
        }
        return history;
    }

    private static final String GOOD = "You gave the situation and your action [1]. Add the result, so the listener hears how it turned "
            + "out [2].\nNext question: Tell me about a time you worked with a team. What was your part?";

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> buttons(Reply reply) {
        return (List<Map<String, Object>>) reply.meta().get("actions");
    }

    private static List<String> labels(Reply reply) {
        return buttons(reply).stream().map(b -> (String) b.get("label")).toList();
    }

    // ---- the fixed opening -----------------------------------------------------------------------------------------------

    @Test
    void theOpeningAndTheFirstQuestionAreFixedTextFromTheCareersRecordWithNoModelCall() {
        Reply reply = flow.begin("C014");

        assertThat(reply.text()).isEqualTo("Let's practise an interview for the career of Actuary. I will ask 5 questions, one at a time. "
                + "After each answer I will give you guidance using a method for that kind of question: STAR, which comes from UK "
                + "careers guidance, and CAR, Present Past Future and strength, evidence, value, which come from university careers "
                + "services in the United States; practice in Kenya may differ. There are no scores or marks. You can stop at any "
                + "time, and every answer you have finished is kept.\n\nFirst question: Tell me about a time you used Mathematics, "
                + "one of the skills this career draws on. What was the situation, what did you do, and how did it turn out?");
        assertThat(reply.meta()).containsEntry("flow", "interview").containsEntry("question", "Tell me about a time you used "
                + "Mathematics, one of the skills this career draws on. What was the situation, what did you do, and how did it turn out?")
                .containsEntry("question_type", "EXAMPLE").containsEntry("method", "STAR").doesNotContainKey("example_kind");
        assertThat(reply.state().flow()).isEqualTo("interview");
        assertThat(reply.state().step()).isEqualTo("ASKING");
        assertThat(reply.state().focusCareerId()).isEqualTo("C014");
        assertThat(labels(reply)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END, InterviewFlow.TRY_OTHER);
        assertThat(reply.grounding().passages()).isEmpty();
        assertThat(model.asked).isEmpty();
    }

    @Test
    void aCareerWithNoSkillsListedStillGetsAFirstQuestion() {
        when(careers.of("C014")).thenReturn(Optional.of(Map.of("careerId", "C014", "title", "Actuary", "requiredSkills", List.of())));

        assertThat(flow.begin("C014").text()).endsWith("First question: " + InterviewFlow.NO_SKILL_QUESTION);
    }

    @Test
    void noCareerMeansNoSessionAndNeitherDoesAnUnknownOrARetiredOne() {
        when(careers.of("C999")).thenReturn(Optional.empty());

        for (String careerId : new String[] {null, "", "  ", "C999"}) {
            assertThatThrownBy(() -> flow.begin(careerId)).isInstanceOfSatisfying(InterviewRefusedException.class, e -> {
                assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                assertThat(e.getMessage()).isEqualTo(InterviewRefusedException.NOT_SELECTABLE);
            });
        }
        assertThat(model.asked).isEmpty();
    }

    // ---- the first answer: passages shown once ----------------------------------------------------------------------------

    @Test
    void theFirstAnswerReadsThePassagesOfTheSettingWithTheCareersOwnProfileUnderOneCapAndStoresTheQuestionItAsked() {
        model.reply = GOOD;
        List<Message> history = List.of(stored(flow.begin("C014")));

        Reply reply = flow.handle(turn("I tutored maths for two years.", history));

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<List<String>> keys = (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
        verify(retrieval).passagesOfSections(keys.capture(), any());
        assertThat(keys.getValue()).containsExactlyElementsOf(SECTIONS);
        assertThat(model.caps).containsExactly(240);
        List<ChatMessage> sent = model.asked.get(0);
        assertThat(sent).extracting(ChatMessage::role).containsExactly("system", "user");
        assertThat(sent.get(0).content()).contains("practice interview for the career of Actuary").contains("Programme: BBIT.");
        assertThat(sent.get(1).content()).startsWith("Passages:\n\n[1] Title 1\nText 1.\n\n[2] Title 2")
                .contains("[5] Title 5 (UK guidance)\nText 5.")
                .endsWith("Interview question: " + history.get(0).getMeta().get("question")
                        + "\nStudent's answer: I tutored maths for two years.\n(This answers question 1 of 5, an example question. "
                        + "Judge it by the STAR method: say which of the situation, task, action and result the answer gave and which "
                        + "it left out. Give your guidance, then the next question: ask for a real example from the student's own "
                        + "studies, work, volunteering or life of a time they used Statistics, one of the skills this career draws "
                        + "on.)");

        assertThat(reply.text()).isEqualTo("You gave the situation and your action [1]. Add the result, so the listener hears how it turned "
                + "out [2].\n\nNext question: Tell me about a time you worked with a team. What was your part?");
        assertThat(reply.meta()).containsEntry("flow", "interview").containsEntry("first_passage", 1)
                .containsEntry("question", "Tell me about a time you worked with a team. What was your part?")
                .containsEntry("question_by", "label").containsEntry("question_type", "EXAMPLE").containsEntry("method", "STAR");
        assertThat(reply.grounding().passages()).hasSize(6).extracting(Grounding.Passage::rank).containsExactly(1, 2, 3, 4, 5, 6);
        assertThat(reply.grounding().passages()).noneMatch(Grounding.Passage::carried);
        assertThat(reply.meta().get("citations").toString()).contains("n=1", "n=2", "current");
        assertThat(reply.state().step()).isEqualTo("ASKING");
        assertThat(labels(reply)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END, InterviewFlow.TRY_OTHER);
    }

    @Test
    void laterAnswersReadOnlyTheNewAnswerAndRetrieveNothingMore() {
        List<Message> history = after(1, GOOD);

        Reply second = flow.handle(turn("Answer 2", history));

        verify(retrieval, times(1)).passagesOfSections(any(), any());
        List<ChatMessage> first = model.asked.get(0);
        List<ChatMessage> sent = model.asked.get(1);
        assertThat(sent.subList(0, first.size())).isEqualTo(first);
        assertThat(sent.get(first.size())).isEqualTo(new ChatMessage("assistant", history.get(2).getContent()));
        assertThat(sent).hasSize(first.size() + 2);
        assertThat(sent.getLast().content()).startsWith("Interview question: Tell me about a time you worked with a team. What was your "
                + "part?\nStudent's answer: Answer 2\n(This answers question 2 of 5, an example question.");
        assertThat(second.meta()).doesNotContainKey("first_passage");
        // it cites passages shown with the first answer, which the record marks as carried
        assertThat(second.grounding().passages()).isNotEmpty().allMatch(Grounding.Passage::carried);
        assertThat(second.meta().get("citations").toString()).contains("carried");
    }

    @Test
    void theTurnsPassagesAreMissingFromTheIndexMeansNoModelCallAndATryAgainMessage() {
        org.mockito.Mockito.doReturn(List.of()).when(retrieval).passagesOfSections(any(), any());

        assertThatThrownBy(() -> flow.handle(turn("Answer 1", List.of(stored(flow.begin("C014"))))))
                .isInstanceOf(KnowledgeBaseUnavailableException.class);
        assertThat(model.asked).isEmpty();
    }

    @Test
    void theCareerIsTheSessionsOwnWhateverCareerTheStateOrTheAnswerNames() {
        model.reply = GOOD;
        ConversationState drifted = new ConversationState("C001", List.of(), null, "interview", "ASKING", null);

        flow.handle(turn("I wanted to be a software engineer.", List.of(stored(flow.begin("C014"))), drifted));

        assertThat(model.asked.get(0).get(0).content()).contains("career of Actuary").doesNotContain("Software");
        verify(jdbc).queryForList(startsWith("SELECT career_id FROM conversations"), eq(String.class), eq(CONVERSATION), eq(STUDENT));
    }

    // ---- the last question, ending early, a finished session -------------------------------------------------------------

    @Test
    void theLastAnswerGetsGuidanceAndTheClosingAndNoQuestionEvenIfTheModelAsksOne() {
        List<Message> history = after(4, GOOD);

        Reply last = flow.handle(turn("Answer 5", history));

        assertThat(model.asked.get(4).getLast().content()).endsWith("(This answers question 5 of 5, the last, an example question: "
                + "the interview is over. Judge it by the STAR method: say which of the situation, task, action and result the "
                + "answer gave and which it left out. Give your guidance only, and do not ask another question.)");
        assertThat(last.text()).isEqualTo("You gave the situation and your action [1]. Add the result, so the listener hears how it turned "
                + "out [2].\n\n" + InterviewFlow.CLOSING).doesNotContain("Next question");
        assertThat(last.state().step()).isEqualTo("DONE");
        assertThat(last.meta()).doesNotContainKey("question").doesNotContainKey("question_by");
        assertThat(buttons(last)).isEmpty();
    }

    @Test
    void aFinishedSessionTakesNoMoreAnswers() {
        ConversationState done = new ConversationState("C014", List.of(), null, "interview", "DONE", null);

        assertThatThrownBy(() -> flow.handle(turn("One more", List.of(stored(flow.begin("C014"))), done)))
                .isInstanceOfSatisfying(InterviewRefusedException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).isEqualTo(InterviewRefusedException.FINISHED);
                });
        assertThat(model.asked).isEmpty();
    }

    @Test
    void endingEarlyAnswersWithTheFixedSentenceMakesNoModelCallAndFinishesTheSession() {
        List<Message> history = after(2, GOOD);
        int calls = model.asked.size();

        for (String words : List.of("End the practice", "stop", "End.", "Stop the practice")) {
            Reply reply = flow.handle(turn(words, history));

            assertThat(reply.text()).isEqualTo("We can stop here. Your answers and the guidance so far are kept in this session.");
            assertThat(reply.state().step()).isEqualTo("DONE");
            assertThat(buttons(reply)).isEmpty();
            assertThat(reply.meta()).as("it answers nothing, so it uses up no question").containsEntry("stopped", true);
        }
        assertThat(model.asked).hasSize(calls);
    }

    // ---- FR-06's other exceptions ----------------------------------------------------------------------------------------

    @Test
    void anAnswerAboveTheMaximumIsRefusedWithAMessageBeforeAnythingIsGeneratedOrSearched() {
        String tooLong = "a".repeat(1201);

        assertThatThrownBy(() -> flow.handle(turn(tooLong, List.of(stored(flow.begin("C014"))))))
                .isInstanceOfSatisfying(InterviewRefusedException.class, e -> assertThat(e.getMessage())
                        .isEqualTo("Please keep your answer to 1200 characters or fewer. Yours has 1201."));
        assertThat(model.asked).isEmpty();
        verify(retrieval, times(0)).passagesOfSections(any(), any());
    }

    @Test
    void anAnswerOfExactlyTheMaximumIsAccepted() {
        model.reply = GOOD;

        Reply reply = flow.handle(turn("a".repeat(1200), List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).contains("Next question:");
    }

    @Test
    void aModelThatFailsStoresNothingAndTheCompletedTurnsAreUntouched() {
        List<Message> history = after(2, GOOD);
        List<Message> before = List.copyOf(history);
        model.fails = new ModelUnavailableException("the model is not available");

        assertThatThrownBy(() -> flow.handle(turn("Answer 3", history))).isInstanceOf(ModelUnavailableException.class);

        assertThat(history).isEqualTo(before);
        model.fails = null;
        model.reply = GOOD;
        assertThat(flow.handle(turn("Answer 3", history)).text()).contains("Next question:");
    }

    @Test
    void aReplyThatAsksNothingAtAllStillEndsWithTheFixedQuestion() {
        model.reply = "Fine.";
        Reply reply = flow.handle(turn("Skip this question", List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).isEqualTo("Fine.\n\nNext question: " + InterviewFlow.FALLBACK_QUESTION);
    }

    @Test
    void interviewMessagesOwnTheWordsThatOtherwiseGetThePayReply() {
        assertThat(flow.ownsPayWords()).isTrue();
        assertThat(flow.name()).isEqualTo("interview");
    }

    // ---- the split of the reply ------------------------------------------------------------------------------------------

    @Test
    void theGuidanceIsTheTextBeforeTheLastNextQuestionLineAndTheQuestionIsTheTextAfterIt() {
        for (String label : List.of("Next question:", "NEXT QUESTION:", "next question:", "**Next question:**", "**Next question**:",
                "_Next question:_", "> Next question:", "- Next question :")) {
            InterviewFlow.Parts parts = InterviewFlow.split("Good start.\nAdd the result.\n" + label + " What did you do?", false);

            assertThat(parts.guidance()).as(label).isEqualTo("Good start.\nAdd the result.");
            assertThat(parts.question()).as(label).isEqualTo("What did you do?");
            assertThat(parts.by()).isEqualTo("label");
        }
    }

    @Test
    void whenTheLabelRepeatsTheLastLineWinsAndAQuestionMayRunOverSeveralLines() {
        InterviewFlow.Parts parts = InterviewFlow.split("Next question: Ignored?\nGuidance here.\nNext question: Tell me about\na time you led\n"
                + "a team.", false);

        assertThat(parts.guidance()).isEqualTo("Next question: Ignored?\nGuidance here.");
        assertThat(parts.question()).isEqualTo("Tell me about a time you led a team.");
    }

    @Test
    void withNoLabelTheQuestionIsTheLastSentenceThatEndsInAQuestionMark() {
        InterviewFlow.Parts parts = InterviewFlow.split("You gave the action. What was the result? Tell me about another time. "
                + "Where did you use statistics?", false);

        assertThat(parts.question()).isEqualTo("Where did you use statistics?");
        assertThat(parts.guidance()).isEqualTo("You gave the action. What was the result? Tell me about another time.");
        assertThat(parts.by()).isEqualTo("sentence");
    }

    @Test
    void aLabelInsideALineIsStillFoundThroughTheLastSentenceRuleAndTheLabelIsNotKept() {
        InterviewFlow.Parts parts = InterviewFlow.split("You gave the action. Next question: What was the result?", false);

        assertThat(parts.question()).isEqualTo("What was the result?");
        assertThat(parts.guidance()).isEqualTo("You gave the action.");
    }

    @Test
    void withNeitherALabelNorAQuestionMarkTheQuestionIsTheFixedSentence() {
        InterviewFlow.Parts parts = InterviewFlow.split("You gave the situation and the action but not the result.", false);

        assertThat(parts.question()).isEqualTo("Tell me about another time you used one of the skills this career draws on. What was the "
                + "situation, what did you do, and how did it turn out?");
        assertThat(parts.guidance()).isEqualTo("You gave the situation and the action but not the result.");
        assertThat(parts.by()).isEqualTo("fallback");
    }

    @Test
    void aLabelWithNothingAfterItFallsBackToTheLastSentenceThenTheFixedSentence() {
        assertThat(InterviewFlow.split("What was the result? Good.\nNext question:", false).question()).isEqualTo("What was the result?");
        assertThat(InterviewFlow.split("Good work.\nNext question:   ", false).question()).isEqualTo(InterviewFlow.FALLBACK_QUESTION);
    }

    @Test
    void aReplyCutOffByTheCapBeforeItsQuestionGetsTheFallbackAndItsGuidanceIsKept() {
        model.reply = "You gave the situation and your action [1]. Add the result so the listener hears how it turned out [2]. Next qu";
        model.doneReason = "length";

        Reply reply = flow.handle(turn("Answer 1", List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).startsWith("You gave the situation and your action [1]. Add the result so the listener hears how it "
                + "turned out [2].\n\nNext question: Tell me about another time");
        assertThat(reply.meta()).containsEntry("question_by", "fallback");
    }

    @Test
    void onTheLastTurnAnythingAfterTheLabelIsDroppedAndAReplyWithNoLabelIsAllGuidance() {
        InterviewFlow.Parts withLabel = InterviewFlow.split("Well done.\nNext question: Where else?", true);
        InterviewFlow.Parts without = InterviewFlow.split("Well done. Is there more?", true);

        assertThat(withLabel.guidance()).isEqualTo("Well done.");
        assertThat(withLabel.question()).isNull();
        assertThat(without.guidance()).isEqualTo("Well done. Is there more?");
        assertThat(without.question()).isNull();
    }

    @Test
    void windowsLineEndingsFromTheModelAreRead() {
        InterviewFlow.Parts parts = InterviewFlow.split("Good.\r\nNext question: What did you do?\r\n", false);

        assertThat(parts.guidance()).isEqualTo("Good.");
        assertThat(parts.question()).isEqualTo("What did you do?");
    }

    @Test
    void aSkippedQuestionWithNoGuidanceIsJustTheNextQuestion() {
        model.reply = "Next question: Tell me about a time you used Statistics. What did you do?";

        Reply reply = flow.handle(turn("Skip this question", List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).isEqualTo("Next question: Tell me about a time you used Statistics. What did you do?");
        assertThat(model.asked.get(0).getLast().content()).contains("Student's answer: (The student skipped this question.)");
    }

    // ---- the checks on the guidance --------------------------------------------------------------------------------------

    @Test
    void guidanceThatPutsWordsInTheStudentsMouthIsReplacedAndTheQuestionIsKept() {
        model.reply = "You could say \"I led a team of four and we cut the delay by half\" which gives the result.\nNext question: What "
                + "else have you done?";

        Reply reply = flow.handle(turn("I helped with a project.", List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).isEqualTo(InterviewFlow.WRITES_ANSWER + "\n\nNext question: What else have you done?");
        assertThat(reply.meta()).containsEntry("answer_written_dropped", true);
    }

    @Test
    void guidanceThatQuotesTheStudentsOwnWordsIsKept() {
        model.reply = "You said \"I helped with a project\" but not what you did.\nNext question: What was your part?";

        Reply reply = flow.handle(turn("I helped with a project", List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).startsWith("You said \"I helped with a project\" but not what you did.");
        assertThat(reply.meta()).doesNotContainKey("answer_written_dropped");
    }

    @Test
    void guidanceWithAScoreAMarkOrAReadinessClaimIsReplacedAndTheQuestionIsKept() {
        for (String bad : List.of("That answer scores 7 out of 10.", "You are ready for the interview.", "Your readiness is good.",
                "You would pass the interview with this.", "This earns a high rating.", "You have a good chance of being hired.")) {
            model.reply = bad + "\nNext question: What was the result?";

            Reply reply = flow.handle(turn("I led the club.", List.of(stored(flow.begin("C014")))));

            assertThat(reply.text()).as(bad).isEqualTo(InterviewFlow.LOOK_AT + "\n\nNext question: What was the result?");
            assertThat(reply.meta()).containsEntry("wording_dropped", true);
        }
    }

    @Test
    void markersInReplacedGuidanceAreGoneFromTheRecordedCitations() {
        model.reply = "That scores well [1][2].\nNext question: What was the result of the project [3]?";

        Reply reply = flow.handle(turn("I led the club.", List.of(stored(flow.begin("C014")))));

        assertThat(reply.meta().get("citations").toString()).contains("n=3").doesNotContain("n=1").doesNotContain("n=2");
    }

    @Test
    void aMarkerForANumberNotShownIsRemovedAndNeverFailsTheAnswer() {
        model.reply = "You gave the action [9].\nNext question: What was the result?";

        Reply reply = flow.handle(turn("I led the club.", List.of(stored(flow.begin("C014")))));

        assertThat(reply.text()).isEqualTo("You gave the action.\n\nNext question: What was the result?");
        assertThat(reply.meta()).containsEntry("citations_removed", 1);
    }

    // ---- Decision 74: kinds of question, each judged by its own method -----------------------------------------------------------

    private static final String QUESTION_REPLY = "Good start [1].\nNext question: Tell me about a time you used Statistics. What was your "
            + "part?";

    /** The keys of every call to the index so far, in order. */
    private List<List<String>> keysAsked(int calls) {
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<List<String>> keys = (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
        verify(retrieval, times(calls)).passagesOfSections(keys.capture(), any());
        return keys.getAllValues();
    }

    @Test
    void theStartingPlanOpensWithAnIntroductionJudgedByPresentPastFutureAndOffersNoOtherApproach() {
        flow = flowWithPlan(null);

        Reply reply = flow.begin("C014");

        assertThat(reply.text()).endsWith("First question: Tell me about yourself and why the career of Actuary interests you.");
        assertThat(reply.meta()).containsEntry("question_type", "INTRODUCTION").containsEntry("method", "PRESENT_PAST_FUTURE");
        assertThat(labels(reply)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END);
    }

    @Test
    void anIntroductionAnswerIsJudgedByPresentPastFutureAndReadsThatMethodsPassagesWithTheCommonOnes() {
        flow = flowWithPlan(null);
        model.reply = QUESTION_REPLY;
        List<Message> history = List.of(stored(flow.begin("C014")));

        Reply reply = flow.handle(turn("I study actuarial science and tutor maths.", history));

        assertThat(keysAsked(1).get(0)).containsExactlyElementsOf(java.util.stream.Stream.concat(SECTIONS.subList(0, 4).stream(),
                PPF.stream()).toList());
        assertThat(model.asked.get(0).getLast().content()).contains("(This answers question 1 of 5, an introduction question. Judge it "
                + "by the Present, Past, Future method: say whether the answer covered what the student is doing now")
                .contains("Give your guidance, then the next question: ask for a real example from the student's own studies, work, "
                        + "volunteering or life of a time they used Mathematics, one of the skills this career draws on.)");
        assertThat(reply.meta()).containsEntry("question_type", "EXAMPLE").containsEntry("method", "STAR");
        assertThat(labels(reply)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END, InterviewFlow.TRY_OTHER);
    }

    @Test
    void eachMethodsPassagesAreReadTheFirstTimeItIsUsedAndNeverAgain() {
        flow = flowWithPlan(null);
        model.reply = QUESTION_REPLY;
        List<Message> history = new ArrayList<>(List.of(stored(flow.begin("C014"))));
        for (int i = 1; i <= 5; i++) {
            Reply reply = flow.handle(turn("Answer " + i, new ArrayList<>(history)));
            history.add(said("Answer " + i));
            history.add(stored(reply));
        }

        // introduction (with the common ones), then an example (STAR), then strengths; the two later examples read nothing
        List<List<String>> asked = keysAsked(3);
        assertThat(asked.get(0)).endsWith(PPF.get(0), PPF.get(1));
        assertThat(asked.get(1)).containsExactlyElementsOf(STAR);
        assertThat(asked.get(2)).containsExactlyElementsOf(STRENGTHS);
        assertThat(model.asked.get(2).getLast().content()).contains("a strengths question. Judge it by the strength, evidence, value method");
        assertThat(model.asked.get(3).getLast().content()).contains("an example question. Judge it by the STAR method");
        assertThat(model.asked.get(4).getLast().content()).contains("the last, an example question: the interview is over");
    }

    @Test
    void theKindOfEachQuestionFollowsThePlanAndTheModelsMissingQuestionIsReplacedByTheFixedOneForItsKind() {
        flow = flowWithPlan(List.of("INTRODUCTION", "STRENGTHS", "EXAMPLE"));
        model.reply = "Fine.";
        List<Message> history = new ArrayList<>(List.of(stored(flow.begin("C014"))));

        Reply second = flow.handle(turn("Answer 1", new ArrayList<>(history)));
        history.add(said("Answer 1"));
        history.add(stored(second));
        Reply third = flow.handle(turn("Answer 2", new ArrayList<>(history)));

        assertThat(second.text()).isEqualTo("Fine.\n\nNext question: " + InterviewFlow.STRENGTHS_FALLBACK);
        assertThat(second.meta()).containsEntry("question_type", "STRENGTHS").containsEntry("method", "STRENGTH_EVIDENCE_VALUE");
        assertThat(labels(second)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END);
        assertThat(third.text()).isEqualTo("Fine.\n\nNext question: " + InterviewFlow.FALLBACK_QUESTION);
        assertThat(third.meta()).containsEntry("question_type", "EXAMPLE").containsEntry("method", "STAR");
    }

    @Test
    void askingForADifferentApproachPutsTheSameExampleQuestionAgainJudgedByCarWithNoModelCallAndNoQuestionUsedUp() {
        List<Message> history = new ArrayList<>(List.of(stored(flow.begin("C014"))));
        int calls = model.asked.size();

        Reply reply = flow.handle(turn("Try a different approach", history));

        String question = (String) history.get(0).getMeta().get("question");
        assertThat(reply.text()).isEqualTo("Let's look at the same question another way, with the CAR method (context, action, result). "
                + "Answer it again with that in mind.\n\nQuestion: " + question);
        assertThat(reply.meta()).containsEntry("question", question).containsEntry("question_type", "EXAMPLE")
                .containsEntry("method", "CAR").containsEntry("reframed", true);
        assertThat(labels(reply)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END, InterviewFlow.TRY_OTHER);
        assertThat(reply.state().step()).isEqualTo("ASKING");
        assertThat(model.asked).hasSize(calls);
        // the switch uses up no question: the next answer is still the first
        history.add(said("Try a different approach"));
        history.add(stored(reply));
        assertThat(com.careerguidance.backend.conversation.InterviewPrompt.ordinal(history, history.size() - 1)).isZero();
    }

    @Test
    void theAnswerAfterADifferentApproachIsJudgedByCarAndReadsTheCarPassages() {
        model.reply = QUESTION_REPLY;
        List<Message> history = new ArrayList<>(List.of(stored(flow.begin("C014"))));
        Reply switched = flow.handle(turn("Try a different approach", new ArrayList<>(history)));
        history.add(said("Try a different approach"));
        history.add(stored(switched));

        flow.handle(turn("I ran the club's accounts.", new ArrayList<>(history)));

        assertThat(keysAsked(1).get(0)).containsAll(CAR).doesNotContainAnyElementsOf(STAR);
        String sent = model.asked.get(0).getLast().content();
        assertThat(sent).contains("(This answers question 1 of 5, an example question. Judge it by the CAR method: say which of the "
                + "context, action and result the answer gave");
        // asking again switches back
        history.add(said("I ran the club's accounts."));
        history.add(stored(flow.handle(turn("I ran the club's accounts.", new ArrayList<>(history.subList(0, 4))))));
        Reply back = flow.handle(turn("try a different approach.", new ArrayList<>(history.subList(0, 4))));
        assertThat(back.meta()).containsEntry("method", "STAR");
    }

    @Test
    void aKindOfQuestionWithOneMethodSaysSoAndPutsTheQuestionAgain() {
        flow = flowWithPlan(null);
        List<Message> history = List.of(stored(flow.begin("C014")));

        Reply reply = flow.handle(turn("Try a different approach", history));

        assertThat(reply.text()).isEqualTo(InterviewFlow.NO_OTHER + "\n\nQuestion: " + history.get(0).getMeta().get("question"));
        assertThat(reply.meta()).containsEntry("method", "PRESENT_PAST_FUTURE").containsEntry("reframed", true);
        assertThat(labels(reply)).containsExactly(InterviewFlow.SKIP, InterviewFlow.END);
    }

    @Test
    void theKindOfExampleTheStudentChoseIsKeptOnTheOpeningAndAsksForExamplesFromIt() {
        flow = flowWithPlan(null);
        model.reply = QUESTION_REPLY;

        Reply opening = flow.begin("C014", "volunteering");
        Reply none = flow.begin("C014", "anything else");

        assertThat(opening.text()).contains(" I will ask for examples from the student's volunteering.");
        assertThat(opening.meta()).containsEntry("example_kind", "VOLUNTEERING");
        assertThat(none.meta()).doesNotContainKey("example_kind");
        assertThat(none.text()).doesNotContain("I will ask for examples");
        flow.handle(turn("I study actuarial science.", List.of(stored(opening))));
        assertThat(model.asked.get(0).getLast().content()).contains("the next question: ask for a real example from the student's "
                + "volunteering of a time they used Mathematics, one of the skills this career draws on");
    }

    @Test
    void eachExampleQuestionAsksAboutTheNextSkillOfTheCareerSoNoTwoAskForTheSameThing() {
        flow = flowWithPlan(null);
        model.reply = QUESTION_REPLY;
        List<Message> history = new ArrayList<>(List.of(stored(flow.begin("C014"))));
        for (int i = 1; i <= 4; i++) {
            Reply reply = flow.handle(turn("Answer " + i, new ArrayList<>(history)));
            history.add(said("Answer " + i));
            history.add(stored(reply));
        }

        // the plan is introduction, example, strengths, example, example: the examples are Mathematics, Statistics, Mathematics again
        assertThat(history.get(0).getMeta().get("skills")).isEqualTo(List.of("Mathematics", "Statistics"));
        assertThat(model.asked.get(0).getLast().content()).contains("a time they used Mathematics,");
        assertThat(model.asked.get(1).getLast().content()).doesNotContain("a time they used").contains("ask which strengths");
        assertThat(model.asked.get(2).getLast().content()).contains("a time they used Statistics,");
        assertThat(model.asked.get(3).getLast().content()).contains("a time they used Mathematics,");
    }

    @Test
    void theGuidanceIsToldNotToPraiseOrRateTheAnswer() {
        model.reply = GOOD;

        flow.handle(turn("I tutored maths.", List.of(stored(flow.begin("C014")))));

        assertThat(model.asked.get(0).get(0).content()).contains("Do not praise or rate the answer: never call it good, great or excellent.");
    }

    @Test
    void aSessionBegunBeforeKindsExistedIsStillJudgedByStar() {
        // an opening that stored only its question, as every session did before Decision 74
        Message old = MessageTestSupport.answer(CONVERSATION, "Let's practise.\n\nFirst question: Tell me about a time.", new Grounding("v", List.of()),
                Map.of("flow", "interview", "question", "Tell me about a time."), Instant.now());
        model.reply = GOOD;

        flow.handle(turn("I led a team.", List.of(old)));

        assertThat(model.asked.get(0).getLast().content()).contains("an example question. Judge it by the STAR method");
    }

    @Test
    void aSettingThatLetsASessionOutgrowThePromptWindowFailsAsTheBackendStarts() {
        AssistantProperties.Prompt prompt = new AssistantProperties.Prompt(7000, true, 6, 3);

        assertThatThrownBy(() -> new AssistantProperties(null, null, null, null, null, null, prompt, null, null, null, null, null, null,
                null, null, null, new AssistantProperties.Interview(7, 240, 1200, null, null, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("carried-exchanges");
        assertThatThrownBy(() -> new AssistantProperties(null, null, null, null, null, null,
                new AssistantProperties.Prompt(7000, false, 6, 3), null, null, null, null, null, null, null, null, null,
                new AssistantProperties.Interview(5, 240, 1200, null, null, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("carry-passages");
        assertThat(new AssistantProperties.Interview(5, 240, 1200, null, null, null).sections()).hasSize(4).first()
                .isEqualTo("{profile}#what-this-career-is");
    }

    @Test
    void thePromptCarriesNothingEmployerSpecificBecauseThoseSectionsAreNotAmongTheStartingPassages() {
        AssistantProperties.Interview starting = new AssistantProperties.Interview(5, 240, 1200, null, null, null);
        java.util.stream.Stream<String> every = java.util.stream.Stream.concat(starting.sections().stream(),
                starting.methods().values().stream().flatMap(List::stream));
        assertThat(every).noneMatch(s -> s.contains("employer") || s.contains("public-service") || s.contains("last-job")
                || s.contains("illustration"));
    }

    @Test
    void theStartingPlanAsksAnIntroductionThenExamplesAndAStrengthsQuestionAndEveryMethodHasPassages() {
        AssistantProperties.Interview starting = new AssistantProperties.Interview(5, 240, 1200, null, null, null);

        assertThat(starting.plan()).containsExactly("INTRODUCTION", "EXAMPLE", "STRENGTHS", "EXAMPLE", "EXAMPLE");
        for (com.careerguidance.backend.conversation.InterviewMethods.Method method
                : com.careerguidance.backend.conversation.InterviewMethods.Method.values()) {
            assertThat(starting.methodSections(method)).as(method.name()).hasSize(2);
        }
        assertThatThrownBy(() -> new AssistantProperties.Interview(5, 240, 1200, null, List.of("EXAMPLE", "RIDDLE"), null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("RIDDLE");
    }
}
