package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.GenerationClient.Generation;

/** The sanity check (G-e point 6) and Decision 48(c)'s trim of an answer the cap cut off. */
class AnswerCheckTest {

    private static Generation finished(String content) {
        return new Generation(content, "stop", 100, 40);
    }

    private static Generation capped(String content) {
        return new Generation(content, "length", 100, 180);
    }

    @Test
    void aFinishedAnswerIsKeptWhole() {
        assertThat(AnswerCheck.accept(finished("  A CV lists your education and experience.  ")))
                .isEqualTo("A CV lists your education and experience.");
    }

    @Test
    void aCappedAnswerLosesItsHalfWrittenSentence() {
        assertThat(AnswerCheck.accept(capped("Keep it to two pages. Use a clear font. Put your most recent")))
                .isEqualTo("Keep it to two pages. Use a clear font.");
    }

    @Test
    void aCappedListLosesItsHalfWrittenItem() {
        assertThat(AnswerCheck.accept(capped("Sections to include:\n- Contact details\n- Education\n- Work exp")))
                .isEqualTo("Sections to include:\n- Contact details\n- Education");
    }

    @Test
    void closingQuotesAndEmphasisStayWithTheirSentence() {
        assertThat(AnswerCheck.accept(capped("It is called the \"STAR method.\" It has four parts: situati")))
                .isEqualTo("It is called the \"STAR method.\"");
    }

    @Test
    void aDecimalPointIsNotASentenceEnd() {
        assertThat(AnswerCheck.trimToLastCompleteEnd("Level 7.5 is not a level")).isEmpty();
    }

    @Test
    void aCappedAnswerWithNothingCompleteFailsTheCheck() {
        assertThatThrownBy(() -> AnswerCheck.accept(capped("An actuary analyses financial risk using")))
                .isInstanceOf(AnswerUnavailableException.class);
    }

    @Test
    void anEmptyOrLetterlessAnswerFailsTheCheck() {
        assertThatThrownBy(() -> AnswerCheck.accept(finished("   "))).isInstanceOf(AnswerUnavailableException.class);
        assertThatThrownBy(() -> AnswerCheck.accept(finished(null))).isInstanceOf(AnswerUnavailableException.class);
        assertThatThrownBy(() -> AnswerCheck.accept(finished("... ---"))).isInstanceOf(AnswerUnavailableException.class);
    }
}
