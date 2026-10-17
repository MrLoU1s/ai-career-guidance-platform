package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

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

    // --- Decision 66(d): passage markers ---------------------------------------------------------------------

    private static final Set<Integer> KNOWN = Set.of(3, 4, 6);

    private static AnswerCheck.Checked check(String content) {
        return AnswerCheck.check(finished(content), KNOWN);
    }

    @Test
    void markersTheTrimmedAnswerUsesAreKeptAndListedOnceInOrderOfAppearance() {
        AnswerCheck.Checked checked = check("An actuary studies risk [4]. It needs mathematics [6][4]. Pass exams [3].");

        assertThat(checked.text()).isEqualTo("An actuary studies risk [4]. It needs mathematics [6][4]. Pass exams [3].");
        assertThat(checked.cited()).containsExactly(4, 6, 3);
        assertThat(checked.removed()).isZero();
    }

    @Test
    void aMarkerOfTheFormNCommaMIsReadAndWrittenAsTwo() {
        AnswerCheck.Checked checked = check("It needs mathematics and statistics [4, 6].");

        assertThat(checked.text()).isEqualTo("It needs mathematics and statistics [4][6].");
        assertThat(checked.cited()).containsExactly(4, 6);
    }

    @Test
    void anUnknownNumberIsRemovedAndTheSpaceLeftBehindIsTidied() {
        AnswerCheck.Checked checked = check("It pays well [9]. It needs a degree [4] [12]. See also [7]\nNext line.");

        assertThat(checked.text()).isEqualTo("It pays well. It needs a degree [4]. See also\nNext line.");
        assertThat(checked.cited()).containsExactly(4);
        assertThat(checked.removed()).isEqualTo(3);
    }

    @Test
    void aRunWithAnUnknownNumberKeepsTheKnownOnesAndMergesRepeats() {
        AnswerCheck.Checked checked = check("It needs mathematics [4][9][4, 4] and more.");

        assertThat(checked.text()).isEqualTo("It needs mathematics [4] and more.");
        assertThat(checked.removed()).isEqualTo(1);
    }

    @Test
    void markersAreCheckedAfterTheCapTrimSoAMarkerAfterTheLastFullStopIsLostWithTheHalfSentence() {
        AnswerCheck.Checked checked = AnswerCheck.check(capped("Keep it short [4]. Use a clear font [6]. Put the [3"), KNOWN);

        assertThat(checked.text()).isEqualTo("Keep it short [4]. Use a clear font [6].");
        assertThat(checked.cited()).containsExactly(4, 6);
    }

    @Test
    void anAnswerWithoutMarkersIsNeverFailedForThat() {
        AnswerCheck.Checked checked = check("The platform covers CVs and interviews.");

        assertThat(checked.text()).isEqualTo("The platform covers CVs and interviews.");
        assertThat(checked.cited()).isEmpty();
        assertThat(check("A text with [bracketed words] and a [year 2026] is left alone.").text())
                .isEqualTo("A text with [bracketed words] and a [year 2026] is left alone.");
    }

    @Test
    void withCitationsOffEveryMarkerGoes() {
        AnswerCheck.Checked checked = AnswerCheck.check(finished("A fact [4]. Another [6]."), Set.of());

        assertThat(checked.text()).isEqualTo("A fact. Another.");
        assertThat(checked.cited()).isEmpty();
    }

    @Test
    void anAnswerThatIsOnlyMarkersStillFailsTheSanityCheck() {
        assertThatThrownBy(() -> check("[4][9]")).isInstanceOf(AnswerUnavailableException.class);
    }

    @Test
    void anEmptyOrLetterlessAnswerFailsTheCheck() {
        assertThatThrownBy(() -> AnswerCheck.accept(finished("   "))).isInstanceOf(AnswerUnavailableException.class);
        assertThatThrownBy(() -> AnswerCheck.accept(finished(null))).isInstanceOf(AnswerUnavailableException.class);
        assertThatThrownBy(() -> AnswerCheck.accept(finished("... ---"))).isInstanceOf(AnswerUnavailableException.class);
    }
}
