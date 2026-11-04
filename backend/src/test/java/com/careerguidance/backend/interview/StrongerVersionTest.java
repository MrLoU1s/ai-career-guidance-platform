package com.careerguidance.backend.interview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * "Show me a stronger version" (Decision 83(e), (g)(8); relaxed by M-31, Decision 99): who is offered one, how long a rewrite may be,
 * the check that refuses a rewrite (quotation marks, brackets, length, wording), and, since Decision 100(e), what a rewrite adds beyond
 * the answer, which marks it and no longer refuses it. All plain text handling, so no model is needed.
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

    /** What the rewrite adds beyond the answer, the question and the title; empty when nothing. */
    private static String adds(String rewrite) {
        return StrongerVersion.beyond(rewrite, ANSWER, QUESTION, TITLE).orElse("");
    }

    @Test
    void anAnswerOfTwentyWordsOrMoreIsOfferedOneAndAShorterOneOrASkipIsNot() {
        assertThat(StrongerVersion.eligible(ANSWER)).isTrue();
        assertThat(StrongerVersion.eligible("word ".repeat(20))).isTrue();
        assertThat(StrongerVersion.eligible("word ".repeat(19))).isFalse();
        assertThat(StrongerVersion.eligible(null)).isFalse();
    }

    @Test
    void theWordsAskedForAreTheAnswersLengthPlusSixtyUpToSixHundred() {
        assertThat(StrongerVersion.wordsAsked("word ".repeat(20))).isEqualTo(80);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(200))).isEqualTo(260);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(539))).isEqualTo(599);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(540))).isEqualTo(600);
        assertThat(StrongerVersion.wordsAsked("word ".repeat(900))).isEqualTo(600);
    }

    /** A long answer of 175 words, the size at which the old ceiling of 150 words refused a rewrite (Decision 87's case). */
    private static final String FULL_ANSWER = ("I tutored first-year students in Mathematics every week, and I kept a notebook of the questions they found hardest "
            + "so that I could prepare a short example for each of them before the next session. ").repeat(5).strip();

    @Test
    void aFullLengthAnswerIsAskedForMoreWordsThanItHasAndItsRewriteOfTheSameLengthPasses() {
        int words = StrongerVersion.wordsAsked(FULL_ANSWER);
        assertThat(StrongerVersion.wordCount(FULL_ANSWER)).isEqualTo(175);
        assertThat(words).isEqualTo(StrongerVersion.wordCount(FULL_ANSWER) + 60);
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
    void theFixedWordsAreDecision83sAndTheRefusalNoLongerSpeaksOfTheNextMessage() {
        assertThat(StrongerVersion.HEADING).isEqualTo("A stronger version of your answer, using only what you said:");
        assertThat(StrongerVersion.FAILED).isEqualTo("I couldn't write a stronger version this time. The feedback above shows which "
                + "parts to add next time.");
        assertThat(StrongerVersion.HEADING_BEYOND).isEqualTo("A stronger version of your answer:");
        assertThat(StrongerVersion.NOTICE).contains("Make sure you understand everything in it");
    }

    @Test
    void aRewriteThatUsesOnlyWhatTheStudentSaidPassesWithBracketedPromptsForTheMissingPart() {
        assertThat(passes("In my second year I led a group project where we built a small inventory tracker for a campus shop. I split "
                + "the work between four of us and wrote the data model myself. [Add what the result was]")).isTrue();
    }

    @Test
    void aNumberTheAnswerDoesNotContainIsNoLongerRefusedButMarksTheVersionAsGoingBeyond() {
        // Decision 100(e): a stronger version is never refused for adding a fact; it is marked, and the screen says so
        assertThat(passes("I led a group of 12 students on the project.")).isTrue();
        assertThat(adds("I led a group of 12 students on the project.")).contains("12");
        assertThat(adds("I led a group of twelve students on the project.")).contains("12");
        assertThat(adds("I improved the stock count for 30 customers of the shop.")).contains("30");
        // the answer says "four", so "4" and "four" add nothing, and "twenty-five" is the same number as "25"
        assertThat(adds("The four of us built a small inventory tracker.")).isEmpty();
        assertThat(adds("We were 4 people on the project.")).isEmpty();
        assertThat(StrongerVersion.beyond("I looked after twenty-five customers.", "I looked after 25 customers every day at the shop "
                + "and I kept notes about each of them so that the next shift could continue the work without any delay.", QUESTION,
                TITLE)).isEmpty();
    }

    @Test
    void aNumberInsideSquareBracketsIsAnInstructionAndIsNotChecked() {
        assertThat(passes("I led a group project. [Add the number of users and what the result was]")).isTrue();
        assertThat(adds("I led a group project. [Add the number of users and what the result was]")).isEmpty();
    }

    @Test
    void aCapitalisedWordThatIsInNeitherTheAnswerTheQuestionNorTheTitleMarksTheVersionAndIsNotRefused() {
        assertThat(adds("I led a group project for a campus shop in Kisumu.")).contains("Kisumu");
        assertThat(adds("I presented the tool to Otieno at the end of the term.")).contains("Otieno");
        assertThat(adds("I built the tracker with Python for the campus shop.")).contains("Python");
        assertThat(passes("I built the tracker with Python for the campus shop.")).isTrue();
        // the question's words and the career's title add nothing
        assertThat(adds("I used Mathematics to plan the stock for the campus shop.")).isEmpty();
        assertThat(adds("I wanted to become an Actuary and led a group project.")).isEmpty();
    }

    @Test
    void theWordIAndItsContractionsAndTheStartOfASentenceAreNotNames() {
        assertThat(adds("I led a group project. I'm proud of the tool. I've kept it. Then we presented it.")).isEmpty();
        assertThat(adds("We built a tracker!\nThe shop used it. Why? Because it saved time.")).isEmpty();
        // but a capitalised word in the middle of a sentence is read as a name even after a comma or a colon
        assertThat(adds("I led a project, Logistics planning.")).contains("Logistics");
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
        // Decision 83(e) states it: the check is lexical; CV coaching's fact check beside it (InterviewCoachTest) catches more
        assertThat(passes("I led a team of volunteers and won the best project award from the dean.")).isTrue();
    }

    @Test
    void numbersAreReadInDigitsAndWordsAsTheSameValue() {
        assertThat(StrongerVersion.numbersIn("We were four, then 12, then twenty-five and 1,000 and two hundred."))
                .contains(4L, 12L, 25L, 1000L, 2L, 100L);
        assertThat(StrongerVersion.numbersIn("No numbers here at all.")).isEqualTo(Set.of());
    }
}
