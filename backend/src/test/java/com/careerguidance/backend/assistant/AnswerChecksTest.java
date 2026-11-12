package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.conversation.AnswerUnavailableException;

/** The check of a guidance answer (Decision 92(f), (h), (i)): model-free, so every rule is shown on plain text. */
class AnswerChecksTest {

    private static final Set<Integer> PASSAGES = Set.of(1, 2);
    private static final Set<Integer> WEB = Set.of(1);
    private static final Set<String> URLS = Set.of("https://www.kuccps.net/weights");

    private static AnswerChecks.Checked check(String text) {
        return AnswerChecks.check(text, false, PASSAGES, WEB, URLS, false);
    }

    @Test
    void theClosingFollowUpQuestionsBecomeButtonsAndLeaveTheText() {
        AnswerChecks.Checked checked = check("A CV lists your education [1].\n\n**Follow-up questions:**\n- What goes first?\n"
                + "- How long should it be?\n- See https://x.example [2]\n- One?\n- Two?\n- Three?");

        assertThat(checked.text()).isEqualTo("A CV lists your education [1].");
        assertThat(checked.followUps()).containsExactly("What goes first?", "How long should it be?", "One?");
    }

    @Test
    void aMarkerMustNameASourceTheConversationShowedAndNoAnswerFailsOverOne() {
        AnswerChecks.Checked checked = check("Weights change [W1]. Made up [W7]. A fact [2]. Invented [9].");

        assertThat(checked.text()).isEqualTo("From the web\nWeights change [W1]. Made up. A fact [2]. Invented.");
        assertThat(checked.citedWeb()).containsExactly(1);
        assertThat(checked.citedPassages()).containsExactly(2);
        assertThat(checked.removed()).containsEntry("markers", 2);
    }

    @Test
    void aWebAddressThatIsNotASourceIsRemoved() {
        AnswerChecks.Checked checked = check("Read https://www.kuccps.net/weights and www.evil.example/a, then apply [W1].");

        assertThat(checked.text()).contains("https://www.kuccps.net/weights").doesNotContain("evil.example");
        assertThat(checked.removed()).containsEntry("links", 1);
    }

    @Test
    void aSentenceThatScoresTheStudentWithANumberIsRemovedAndReasoningInWordsStays() {
        // Decision 143: words about what suits the student stay; a number for it goes
        AnswerChecks.Checked checked = check("Nursing needs patience [1]. You are a strong fit for nursing. It is a 90% match for you.");

        assertThat(checked.text()).isEqualTo("Nursing needs patience [1]. You are a strong fit for nursing.");
        assertThat(checked.removed()).containsEntry("fit_labels", 1);
        assertThat(check("Your fit score is 8 out of 10 for teaching.").removed()).containsEntry("fit_labels", 1);
    }

    @Test
    void aKenyaSpecificFigureIsKeptWithItsSourceAndLeftOutWithout() {
        assertThat(check("The fee is KSh 120,000 a year [W1].").text()).isEqualTo("From the web\nThe fee is KSh 120,000 a year [W1].");

        AnswerChecks.Checked unsourced = check("You need a mean grade of B+ and cluster points of 40. Ask the faculty.");
        assertThat(unsourced.text()).isEqualTo("Ask the faculty.\n\n" + AnswerChecks.LEFT_OUT);
        assertThat(unsourced.removed()).containsEntry("unsourced_figures", 1);
    }

    @Test
    void predictionsOfDemandOrChancesGoOnlyFromAnAnswerToAPayQuestion() {
        String text = "Data analysts are in high demand. Build a portfolio.";

        assertThat(check(text).text()).as("not a pay question: the rules, not this net, apply").isEqualTo(text);
        assertThat(AnswerChecks.check(text, false, PASSAGES, WEB, URLS, true).text()).isEqualTo("Build a portfolio.");
    }

    @Test
    void anAnswerThatWasNothingButForbiddenClaimsIsEmptyForTheCallerToReplaceAndBlankFails() {
        AnswerChecks.Checked checked = AnswerChecks.check("Analysts are well paid.", false, PASSAGES, WEB, URLS, true);
        assertThat(checked.text()).isEmpty();
        assertThat(checked.removed()).containsEntry("pay_predictions", 1);

        assertThatThrownBy(() -> check("   ")).isInstanceOf(AnswerUnavailableException.class);
    }

    @Test
    void anAnswerTheCapCutOffEndsAtItsLastWholeSentence() {
        assertThat(AnswerChecks.check("Keep it short. Use headings. Put your", true, PASSAGES, WEB, URLS, false).text())
                .isEqualTo("Keep it short. Use headings.");
    }

    /** Found in the real-model look: web facts written above the heading. The check moves the label up, or adds one. */
    @Test
    void noWebFactSitsAboveItsLabel() {
        assertThat(check("I could not find the list.\n\nKUCCPS lists it under cluster 13 [W1].\n\nFrom the web\nThis is not "
                + "from the platform's checked knowledge base.").text())
                .isEqualTo("I could not find the list.\n\nFrom the web\nKUCCPS lists it under cluster 13 [W1].\n\nThis is not "
                        + "from the platform's checked knowledge base.");
        assertThat(check("KUCCPS lists it under cluster 13 [W1].").text()).isEqualTo("From the web\nKUCCPS lists it under cluster 13 [W1].");
        String labelled = "A fact [1].\n\n**From the web:**\nKUCCPS lists it [W1].";
        assertThat(check(labelled).text()).as("already in place").isEqualTo(labelled);
    }

    @Test
    void aListItemWhoseOnlySentenceGoesLeavesNoBulletAndTheOthersKeepTheirs() {
        AnswerChecks.Checked checked = check("Options:\n- You are a 95% match for law.\n- Read the Advocates Act [1].");

        assertThat(checked.text()).isEqualTo("Options:\n- Read the Advocates Act [1].");
    }
}
