package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.InterviewMethods;

/**
 * "Show me a stronger version" (Decision 83(e), (g)(8)): who is offered one, the request's words, and the check that keeps a rewrite to
 * what the student said. All plain text handling, so no model is needed.
 */
class StrongerVersionTest {

    private static final String ANSWER = "In my second year I led a group project where we built a small inventory tracker for a campus "
            + "shop. I split the work between four of us, wrote the data model myself, and presented the finished tool to our lecturer "
            + "at the end of the term.";
    private static final String QUESTION = "Tell me about a time you used Mathematics, one of the skills this career draws on.";
    private static final String TITLE = "Actuary";
    private static final int W = StrongerVersion.wordsAsked(ANSWER);

    private static boolean passes(String rewrite) {
        return StrongerVersion.problem(rewrite, ANSWER, QUESTION, TITLE, W).isEmpty();
    }

    private static String why(String rewrite) {
        return StrongerVersion.problem(rewrite, ANSWER, QUESTION, TITLE, W).orElse("");
    }

    @Test
    void anAnswerOfTwentyWordsOrMoreIsOfferedOneAndAShorterOneOrASkipIsNot() {
        assertThat(StrongerVersion.eligible(ANSWER)).isTrue();
        assertThat(StrongerVersion.eligible("word ".repeat(20))).isTrue();
        assertThat(StrongerVersion.eligible("word ".repeat(19))).isFalse();
        assertThat(StrongerVersion.eligible("Skip this question")).isFalse();
        assertThat(StrongerVersion.eligible(null)).isFalse();
    }

    @Test
    void theWordsAskedForAreTheAnswersLengthPlusFortyUpToTwoHundredAndForty() {
        assertThat(StrongerVersion.wordsAsked("word ".repeat(20))).isEqualTo(60);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(110))).isEqualTo(150);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(199))).isEqualTo(239);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(200))).isEqualTo(240);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(400))).isEqualTo(240);
    }

    /** A long answer of 175 words, the size at which the old ceiling of 150 words refused a rewrite (Decision 87's case). */
    private static final String FULL_ANSWER = ("I tutored first-year students in Mathematics every week, and I kept a notebook of the questions they found hardest "
            + "so that I could prepare a short example for each of them before the next session. ").repeat(5).strip();

    @Test
    void aFullLengthAnswerIsAskedForMoreWordsThanItHasAndItsRewriteOfTheSameLengthPasses() {
        int words = StrongerVersion.wordsAsked(FULL_ANSWER);
        assertThat(FULL_ANSWER.length()).isLessThanOrEqualTo(1200);
        assertThat(StrongerVersion.wordCount(FULL_ANSWER)).isEqualTo(175);
        assertThat(words).isEqualTo(Math.min(240, StrongerVersion.wordCount(FULL_ANSWER) + 40));
        assertThat(words).isGreaterThan(StrongerVersion.wordCount(FULL_ANSWER));

        // a rewrite that keeps the whole answer and adds one instruction is within what was asked, and within the slack
        String same = FULL_ANSWER + " [Add what the result was]";
        assertThat(StrongerVersion.problem(same, FULL_ANSWER, QUESTION, TITLE, words)).isEmpty();
        // 170 words is where the old limit refused a rewrite of an answer of this size; one of that length now passes
        assertThat(StrongerVersion.problem("I tutored ".repeat(85), FULL_ANSWER, QUESTION, TITLE, words)).isEmpty();
    }

    @Test
    void anOvershootBeyondTheRequestPlusTheSlackIsStillRefusedForAFullLengthAnswer() {
        int words = StrongerVersion.wordsAsked(FULL_ANSWER);
        String atTheEdge = "word ".repeat(words + 20).strip();
        assertThat(StrongerVersion.problem(atTheEdge, FULL_ANSWER, QUESTION, TITLE, words)).isEmpty();
        assertThat(StrongerVersion.problem(atTheEdge + " more", FULL_ANSWER, QUESTION, TITLE, words).orElse("")).contains("longer than");
    }

    @Test
    void theRequestIsDecision83sWordsForTheMethodOfTheQuestion() {
        assertThat(StrongerVersion.request(2, InterviewMethods.Method.STAR, 87)).isEqualTo(
                "(Write a stronger version of the student's answer to question 2, as the student would say it, in the first person. "
                        + "Use only what the student's answer says: add no event, person, place, organisation, number, skill or result "
                        + "that it does not mention. Arrange it by the STAR method: situation, task, action, result. Where the answer "
                        + "left out a part, put a short instruction in square brackets in its place, such as [Add what the result "
                        + "was], and do not fill it in. Keep the student's own words where you can, in no more than 87 words. Write "
                        + "only the stronger version: no guidance, no next question, no quotation marks and no passage numbers.)");
        assertThat(StrongerVersion.request(1, InterviewMethods.Method.PRESENT_PAST_FUTURE, 60))
                .contains("by the Present, Past, Future method: present, past, future.");
        assertThat(StrongerVersion.request(3, InterviewMethods.Method.CAR, 60)).contains("by the CAR method: context, action, result.");
        assertThat(StrongerVersion.request(4, InterviewMethods.Method.STRENGTH_EVIDENCE_VALUE, 60))
                .contains("by the strength, evidence, value method: strength, evidence, value.");
    }

    @Test
    void theFixedWordsAreDecision83sAndTheRefusalEndsWithDecision87sSentence() {
        assertThat(StrongerVersion.HEADING).isEqualTo("A stronger version of your answer, using only what you said:");
        assertThat(StrongerVersion.FAILED).isEqualTo("I couldn't write a stronger version using only what you said. The guidance above "
                + "shows which parts to add next time. Whatever you type next is taken as your answer to the question above.");
        assertThat(StrongerVersion.MAX_TOKENS).isEqualTo(360);
    }

    @Test
    void aRewriteThatUsesOnlyWhatTheStudentSaidPassesWithBracketedPromptsForTheMissingPart() {
        assertThat(passes("In my second year I led a group project where we built a small inventory tracker for a campus shop. I split "
                + "the work between four of us and wrote the data model myself. [Add what the result was]")).isTrue();
    }

    @Test
    void aNumberTheAnswerDoesNotContainIsRefusedInDigitsOrInWords() {
        assertThat(why("I led a group of 12 students on the project.")).contains("12");
        assertThat(why("I led a group of twelve students on the project.")).contains("12");
        assertThat(why("I improved the stock count for 30 customers of the shop.")).contains("30");
        // the answer says "four", so "4" and "four" are both fine, and "twenty-five" is the same number as "25"
        assertThat(passes("The four of us built a small inventory tracker.")).isTrue();
        assertThat(passes("We were 4 people on the project.")).isTrue();
        assertThat(StrongerVersion.problem("I looked after twenty-five customers.", "I looked after 25 customers every day at the shop "
                + "and I kept notes about each of them so that the next shift could continue the work without any delay.", QUESTION,
                TITLE, 80)).isEmpty();
    }

    @Test
    void aNumberInsideSquareBracketsIsAnInstructionAndIsNotChecked() {
        assertThat(passes("I led a group project. [Add the number of users and what the result was]")).isTrue();
    }

    @Test
    void aCapitalisedWordThatIsInNeitherTheAnswerTheQuestionNorTheTitleIsRefused() {
        assertThat(why("I led a group project for a campus shop in Kisumu.")).contains("Kisumu");
        assertThat(why("I presented the tool to Otieno at the end of the term.")).contains("Otieno");
        assertThat(why("I built the tracker with Python for the campus shop.")).contains("Python");
        // the question's words and the career's title are allowed
        assertThat(passes("I used Mathematics to plan the stock for the campus shop.")).isTrue();
        assertThat(StrongerVersion.problem("I wanted to become an Actuary and led a group project.", ANSWER, QUESTION, TITLE, W)).isEmpty();
    }

    @Test
    void theWordIAndItsContractionsAndTheStartOfASentenceAreNotNames() {
        assertThat(passes("I led a group project. I'm proud of the tool. I've kept it. Then we presented it.")).isTrue();
        assertThat(passes("We built a tracker!\nThe shop used it. Why? Because it saved time.")).isTrue();
        // but a capitalised word in the middle of a sentence is checked even after a comma or a colon
        assertThat(why("I led a project, Logistics planning.")).contains("Logistics");
    }

    @Test
    void quotationMarksAreRefusedOfEveryKind() {
        assertThat(why("I told the lecturer \"it works\".")).contains("quotation marks");
        assertThat(why("I told the lecturer “it works”.")).contains("quotation marks");
        assertThat(passes("I wasn't sure, but I kept the shop's notes.")).as("apostrophes are not quotation marks").isTrue();
    }

    @Test
    void aBracketedInstructionIsAtMostFifteenWordsAndEveryBracketIsClosed() {
        assertThat(passes("I led a group project. [Add what the result was and what you learned]")).isTrue();
        // fifteen words pass, sixteen do not (Decision 87(b); the limit was ten)
        assertThat(passes("I led a group project. [Add what the result was, what you learned from it, who it helped and why]")).isTrue();
        assertThat(why("I led a group project. [Add exactly what the result was, what you learned from it, who it helped and why]"))
                .contains("bracketed instruction").contains("15");
        assertThat(why("I led a group project. [Add what the result was")).contains("bracket");
        assertThat(why("I led a group project. Add what the result was]")).contains("bracket");
    }

    @Test
    void aRewriteLongerThanTheRequestPlusTwentyWordsIsRefused() {
        String atTheEdge = "word ".repeat(W + 20).strip();
        assertThat(StrongerVersion.problem(atTheEdge, ANSWER, QUESTION, TITLE, W)).isEmpty();
        assertThat(why(atTheEdge + " more")).contains("longer than");
    }

    @Test
    void wordingTheGuidanceMayNotUseIsRefusedHere() {
        assertThat(why("I led a group project and I am ready for the interview.")).contains("wording");
        assertThat(why("I led a group project and would score highly.")).contains("wording");
        assertThat(why("I led a group project and I was rated highly.")).contains("wording");
        assertThat(why("I led a group project, 8/10 for effort.")).contains("wording");
    }

    @Test
    void aFactInventedInLowerCaseIsNotCaughtAndTheLimitIsKnown() {
        // Decision 83(e) states it: the check is lexical, and an embedding check is not built because its threshold needs a measurement
        assertThat(passes("I led a team of volunteers and won the best project award from the dean.")).isTrue();
    }

    @Test
    void numbersAreReadInDigitsAndWordsAsTheSameValue() {
        assertThat(StrongerVersion.numbersIn("We were four, then 12, then twenty-five and 1,000 and two hundred."))
                .contains(4L, 12L, 25L, 1000L, 2L, 100L);
        assertThat(StrongerVersion.numbersIn("No numbers here at all.")).isEqualTo(Set.of());
    }
}
