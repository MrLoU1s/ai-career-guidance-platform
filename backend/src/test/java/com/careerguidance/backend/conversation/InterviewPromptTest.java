package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.PromptBuilder.Interview;
import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/**
 * Item G3 (Decision 69(c)): a practice interview's prompt. The section follows the student section; each answer is shown with the
 * question it answers, taken from the message before it, and with its number among the planned; the passages are shown once, with
 * the first answer; and every later prompt extends the last, the opening message never being carried.
 */
class InterviewPromptTest {

    private static final Interview ACTUARY = new Interview("Actuary", 5);
    private static final String Q1 = "Tell me about a time you used Mathematics, one of the skills this career draws on.";
    private static final String Q2 = "What did you learn from leading the club?";
    private static final String STUDENT = "Programme: BBIT.";

    private final PromptBuilder builder = new PromptBuilder("preparing a CV", 3, new PromptBuilder.Carry(true, 6, 3));

    private static final List<RetrievedPassage> PASSAGES = List.of(
            new RetrievedPassage("profile-c014#what-this-career-is#0", "profile-c014", "Actuary: career profile", "Actuaries assess risk.", 1, 0.5),
            new RetrievedPassage("star-method#what-star-stands-for#0", "star-method", "The STAR method", "Situation, task, action, result.", 2, 0.4));

    private static Message opening() {
        return Message.fromAssistant(1L, "Let's practise.\n\nFirst question: " + Q1, new Grounding("v", List.of()),
                Map.of("flow", "interview", InterviewPrompt.QUESTION, Q1), Instant.now());
    }

    private static Message said(String text) {
        return Message.fromStudent(1L, text, Instant.now());
    }

    /** The reply to a first answer: it was built from the passages, which it stores with their first number. */
    private static Message firstReply() {
        return Message.fromAssistant(1L, "You gave the situation.\n\nNext question: " + Q2,
                Grounding.of(new Retrieval(PASSAGES, "v")),
                Map.of("flow", "interview", InterviewPrompt.QUESTION, Q2, PassageNumbers.FIRST, 1), Instant.now());
    }

    private static Message laterReply(String text, String question) {
        return Message.fromAssistant(1L, text, new Grounding("v", List.of()),
                Map.of("flow", "interview", InterviewPrompt.QUESTION, question), Instant.now());
    }

    private static Map<String, RetrievedPassage> loaded() {
        Map<String, RetrievedPassage> index = new LinkedHashMap<>();
        PASSAGES.forEach(p -> index.put(p.passageKey(), p));
        return index;
    }

    private PromptBuilder.Prompt turn(List<Message> history, String answer, boolean withPassages) {
        return builder.composeInterview(ACTUARY, withPassages ? PASSAGES : null, answer, history, STUDENT,
                loaded());
    }

    @Test
    void theSectionFollowsTheStudentSectionAndNamesTheCareer() {
        String system = turn(List.of(opening()), "I tutored maths.", true).messages().get(0).content();

        assertThat(system).startsWith(builder.systemInstructions()).contains("[student]\n" + STUDENT + "\n[/student]")
                .contains("This conversation is a practice interview for the career of Actuary. You are the interviewer and a coach.")
                .contains("so rule 2 does not apply to them").contains("A line that begins \"Next question:\"")
                .contains("Never name an employer or ask about a particular employer.").doesNotContain("%s");
        assertThat(system.indexOf("[/student]")).isLessThan(system.indexOf("practice interview"));
    }

    @Test
    void theFirstAnswerIsSentWithThePassagesNumberedFromOneThenTheQuestionItAnswersAndItsPlace() {
        PromptBuilder.Prompt prompt = turn(List.of(opening()), "I tutored maths.", true);

        assertThat(prompt.messages()).extracting(ChatMessage::role).containsExactly("system", "user");
        assertThat(prompt.messages().get(1).content()).isEqualTo("Passages:\n\n[1] Actuary: career profile\nActuaries assess risk.\n\n"
                + "[2] The STAR method\nSituation, task, action, result.\n\n"
                + "Interview question: " + Q1 + "\nStudent's answer: I tutored maths.\n"
                + "(This answers question 1 of 5. Give your guidance, then the next question.)");
        assertThat(prompt.firstNumber()).isEqualTo(1);
        assertThat(prompt.known()).containsExactly(1, 2);
        assertThat(prompt.shown().values()).allMatch(PromptBuilder.Prompt.Shown::current);
    }

    @Test
    void theOpeningMessageIsNeverCarriedAndTheNextPromptIsTheLastOneFollowedByItsReplyAndTheNewAnswer() {
        List<Message> history = new ArrayList<>(List.of(opening()));
        List<ChatMessage> first = turn(history, "I tutored maths.", true).messages();
        history.add(said("I tutored maths."));
        history.add(firstReply());

        PromptBuilder.Prompt second = turn(history, "I led the club.", false);

        List<ChatMessage> firstThenItsReply = new ArrayList<>(first);
        firstThenItsReply.add(ChatMessage.assistant("You gave the situation.\n\nNext question: " + Q2));
        assertThat(second.messages().subList(0, firstThenItsReply.size())).isEqualTo(firstThenItsReply);
        assertThat(second.messages()).hasSize(firstThenItsReply.size() + 1);
        assertThat(second.messages().getLast().content()).isEqualTo("Interview question: " + Q2 + "\nStudent's answer: I led the club.\n"
                + "(This answers question 2 of 5. Give your guidance, then the next question.)");
        assertThat(second.messages().stream().map(ChatMessage::content)).noneMatch(c -> c.contains("First question:"));
        // the passages were shown with the first answer, so a marker in the second reply may use their numbers
        assertThat(second.known()).containsExactly(1, 2);
        assertThat(second.shown().values()).allMatch(shown -> !shown.current());
    }

    @Test
    void aTurnIsCarriedExactlyAsItWasShownWhateverItsPosition() {
        List<Message> history = new ArrayList<>(List.of(opening(), said("A1"), firstReply(), said("A2"), laterReply("Reply 2.", "Q3?")));
        List<Message> longer = new ArrayList<>(history);
        longer.add(said("A3"));
        longer.add(laterReply("Reply 3.", "Q4?"));

        List<ChatMessage> three = turn(history, "A3", false).messages();
        List<ChatMessage> four = turn(longer, "A4", false).messages();

        assertThat(four.subList(0, three.size())).isEqualTo(three);
        assertThat(four.get(three.size())).isEqualTo(ChatMessage.assistant("Reply 3."));
        assertThat(three.get(3).content()).startsWith("Interview question: " + Q2).contains("(This answers question 2 of 5.");
    }

    @Test
    void theLastQuestionsLineTellsTheModelTheInterviewIsOver() {
        List<Message> history = new ArrayList<>(List.of(opening(), said("A1"), firstReply(), said("A2"), laterReply("R2.", "Q3?"),
                said("A3"), laterReply("R3.", "Q4?"), said("A4"), laterReply("R4.", "Q5?")));

        String last = turn(history, "A5", false).messages().getLast().content();

        assertThat(last).isEqualTo("Interview question: Q5?\nStudent's answer: A5\n(This answers question 5 of 5, the last: the "
                + "interview is over. Give your guidance only, and do not ask another question.)");
    }

    @Test
    void aSkippedQuestionIsShownAsSkippedWhetherTheStudentTypedItOrPressedTheButton() {
        for (String words : List.of("Skip this question", "skip", "Skip.", " pass ")) {
            String sent = turn(List.of(opening()), words, true).messages().getLast().content();

            assertThat(sent).contains("Student's answer: (The student skipped this question.)\n").doesNotContain(words.strip() + "\n(");
        }
        assertThat(InterviewPrompt.isSkip("I would skip the first step")).isFalse();
        assertThat(InterviewPrompt.isSkip(null)).isFalse();
    }

    @Test
    void aFixedReplyBetweenTwoTurnsLeavesTheQuestionToAnswerWhereItWasAndUsesUpNoQuestion() {
        Message distress = Message.fromAssistant(1L, "I'm really sorry you're feeling this way.", new Grounding("v", List.of()),
                Map.of("intent", "DISTRESS"), Instant.now());
        List<Message> history = new ArrayList<>(List.of(opening(), said("A1"), firstReply(), said("I want to end my life"), distress));

        String sent = turn(history, "Sorry. I led the club.", false).messages().getLast().content();

        assertThat(sent).startsWith("Interview question: " + Q2 + "\n").contains("(This answers question 2 of 5.");
        // and when that turn is carried it is shown the same way
        history.add(said("Sorry. I led the club."));
        history.add(laterReply("Good.", "Q3?"));
        List<ChatMessage> next = turn(history, "A3", false).messages();
        assertThat(next.get(3)).as("what was said to the fixed reply is carried as it was said, not as an answer")
                .isEqualTo(new ChatMessage("user", "I want to end my life"));
        assertThat(next.get(5).content()).isEqualTo(sent);
        assertThat(next.getLast().content()).contains("(This answers question 3 of 5.");
    }

    @Test
    void theOrdinalCountsOnlyTheAnswersTheInterviewAnswered() {
        Message distress = Message.fromAssistant(1L, "Fixed.", new Grounding("v", List.of()), Map.of("intent", "DISTRESS"), Instant.now());
        List<Message> history = List.of(opening(), said("A1"), firstReply(), said("help"), distress, said("A2"), laterReply("R2.", "Q3?"));

        assertThat(InterviewPrompt.ordinal(history, 1)).isEqualTo(1);
        assertThat(InterviewPrompt.ordinal(history, 3)).as("the message itself counts, though a fixed reply answered it").isEqualTo(2);
        assertThat(InterviewPrompt.ordinal(history, 5)).isEqualTo(2);
        assertThat(InterviewPrompt.ordinal(history, history.size() - 1)).isEqualTo(2);
        assertThat(InterviewPrompt.questionBefore(history, 5)).isEqualTo(Q2);
        assertThat(InterviewPrompt.questionBefore(history, 0)).isNull();
    }

    @Test
    void theNumberingOfTheFirstTurnsPassagesDoesNotChangeWhenALaterTurnIsComposed() {
        List<Message> history = List.of(opening(), said("A1"), firstReply());

        PromptBuilder.Prompt later = turn(history, "A2", false);

        assertThat(later.messages().get(1).content()).startsWith("Passages:\n\n[1] Actuary: career profile");
        assertThat(PassageNumbers.next(history)).isEqualTo(3);
    }
}
