package com.careerguidance.backend.cvreview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.cvreview.CvFeedback.SkillEvidence;
import com.careerguidance.backend.cvreview.CvFeedback.Stored;
import com.careerguidance.backend.cvreview.CvFeedback.Suggestion;
import com.careerguidance.backend.cvreview.CvFeedback.TargetCareer;
import com.careerguidance.backend.cvreview.CvReviewModel.Reply;

import tools.jackson.databind.json.JsonMapper;

/** The checks of specification Part 4 (Decision 58, R3), on replies written to break them. */
class CvReviewChecksTest {

    private static final TargetCareer CAREER = new TargetCareer("C001", "Software Engineer",
            List.of("Programming", "Critical Thinking", "Systems Analysis"));
    private final CvReviewChecks checks = new CvReviewChecks(JsonMapper.builder().build(), 2);
    private final String cv = CvFixtures.cvText();

    private static String panels(String content, String structure, String presentation) {
        return "{\"content\": [" + content + "], \"structure\": [" + structure + "], \"presentation\": [" + presentation
                + "]";
    }

    private static String suggestion(String section, String quote, String change) {
        return "{\"section\": \"" + section + "\", \"quote\": \"" + quote + "\", \"change\": \"" + change + "\"}";
    }

    private static final String GOOD = suggestion("Work experience", "- Helped with data entry duties",
            "Say what the data was for and how much you handled.");

    private Stored apply(String json, TargetCareer career) {
        return checks.apply(new Reply(json, "stop", 2000, 400), cv, career);
    }

    @Test
    void aQuoteThatDiffersOnlyInWhitespaceOrLineBreaksVerifies() {
        String spread = suggestion("Education", "Bachelor of Science in Computer Science,\\n University  of Nairobi",
                "Give your expected completion year on its own.");
        Stored kept = apply(panels(spread, "", "") + "}", null);

        assertThat(kept.content()).hasSize(1);
        assertThat(kept.checks().quotesNotFound()).isZero();
    }

    @Test
    void aParaphrasedQuoteIsDroppedNotRepaired() {
        // Measured 2026-10-10: the model quoted "References" for a heading that reads "Referees".
        String paraphrased = suggestion("Skills", "Skills: Microsoft Office, teamwork", "Separate software from qualities.");
        Stored kept = apply(panels(GOOD + "," + paraphrased, "", "") + "}", null);

        assertThat(kept.content()).extracting(Suggestion::quote).containsExactly("- Helped with data entry duties");
        assertThat(kept.checks().quotesNotFound()).isEqualTo(1);
        assertThat(kept.checks().produced()).isEqualTo(2);
    }

    // G-b acceptance test 3: no response contains a rewritten CV section.
    @Test
    void aChangeThatWritesANewLineInQuotationMarksIsDropped() {
        String rewrite = suggestion("Work experience", "- Helped with data entry duties",
                "Change it to \\\"Entered and checked 2,000 delivery records a week for the finance team\\\".");
        String quotingTheCv = suggestion("Skills", "", "Move \\\"MS Office, teamwork, SQL, communication\\\" into two lists.");
        Stored kept = apply(panels(rewrite + "," + quotingTheCv, "", GOOD) + "}", null);

        assertThat(kept.content()).extracting(Suggestion::section).containsExactly("Skills");
        assertThat(kept.checks().rewritesDropped()).isEqualTo(1);
    }

    // G-b acceptance test 4: no score, grade, percentage, suitability verdict or hiring-chance claim.
    @Test
    void aScoreARatingOrAHiringClaimIsDroppedAndOrdinaryAdviceIsNot() {
        List<String> banned = List.of("This CV scores 8/10 overall.", "Your profile is 75% complete.",
                "Improve your score here.", "Applicant tracking systems will reject this.",
                "Rated weak by employers.", "This makes you likely to get hired.", "It raises your chances of an interview.",
                "Add a salary expectation.", "Employers will pay more for this.",
                // Each of these carries one mark and no other banned word, so each pattern is tested on its own.
                "Overall this is a 7/10 CV.", "As it stands it is six out of ten.");
        for (String change : banned) {
            Stored kept = apply(panels(GOOD + "," + suggestion("Profile", "", change), "", "") + "}", null);
            assertThat(kept.content()).as(change).hasSize(1);
            assertThat(kept.checks().wordingDropped()).as(change).isEqualTo(1);
        }
        for (String fine : List.of("Pay attention to the order of your dates.", "Add your KCSE grade and the year.",
                "Say what you achieved in each role.")) {
            assertThat(CvReviewChecks.banned(fine)).as(fine).isFalse();
        }
    }

    @Test
    void atMostTheAllowedNumberIsKeptPerPanelAndAnEmptyPanelIsLegitimate() {
        String three = GOOD + "," + GOOD + "," + GOOD;
        Stored kept = apply(panels(three, "", "") + "}", null);

        assertThat(kept.content()).hasSize(2);
        assertThat(kept.structure()).isEmpty();
        assertThat(kept.presentation()).isEmpty();
    }

    // G-b acceptance test 5: exactly the career's skills, each shown with a quote or not clearly shown.
    @Test
    void relevanceCoversExactlyTheCareersSkillsInOrderWhateverTheModelWrote() {
        String relevance = ", \"relevance\": {"
                + "\"Systems Analysis\": {\"shown\": true, \"quote\": \"- Built a web app in Django that records attendance for 120 students\"},"
                + "\"Invented Skill\": {\"shown\": true, \"quote\": \"Wanjiru Example\"},"
                + "\"Programming\": {\"shown\": true, \"quote\": \"Python\"}}}";
        Stored kept = apply(panels(GOOD, "", "") + relevance, CAREER);

        assertThat(kept.relevance()).extracting(SkillEvidence::skill)
                .containsExactly("Programming", "Critical Thinking", "Systems Analysis");
        assertThat(kept.relevance().get(2)).isEqualTo(new SkillEvidence("Systems Analysis", true,
                "- Built a web app in Django that records attendance for 120 students"));
        // "Python" is one item of a skills list: a claim, not the skill in use. Critical Thinking was omitted.
        assertThat(kept.relevance().get(0)).isEqualTo(new SkillEvidence("Programming", false, ""));
        assertThat(kept.relevance().get(1)).isEqualTo(new SkillEvidence("Critical Thinking", false, ""));
        assertThat(kept.checks().skillsDowngraded()).isEqualTo(1);
    }

    @Test
    void aSkillShownByAWholeListLineOrByALineNotInTheCvIsNotClearlyShown() {
        String relevance = ", \"relevance\": {"
                + "\"Programming\": {\"shown\": true, \"quote\": \"Skills: MS Office, teamwork, SQL, communication, Python\"},"
                + "\"Critical Thinking\": {\"shown\": true, \"quote\": \"Solved complex problems every day\"},"
                + "\"Systems Analysis\": {\"shown\": false, \"quote\": \"\"}}}";
        Stored kept = apply(panels(GOOD, "", "") + relevance, CAREER);

        assertThat(kept.relevance()).extracting(SkillEvidence::shown).containsExactly(false, false, false);
        assertThat(kept.checks().skillsDowngraded()).isEqualTo(2);
    }

    // G-b acceptance test 7 and Part 2 rule 10: cut off, malformed, or nothing left is no review.
    @Test
    void aReplyCutOffMalformedMissingAPanelOrEmptiedByTheChecksIsRejected() {
        assertThatThrownBy(() -> checks.apply(new Reply(panels(GOOD, "", "") + "}", "length", 1, 1), cv, null))
                .isInstanceOf(CvReviewChecks.Rejected.class);
        assertThatThrownBy(() -> apply("{\"content\": [", null)).isInstanceOf(CvReviewChecks.Rejected.class);
        assertThatThrownBy(() -> apply("[]", null)).isInstanceOf(CvReviewChecks.Rejected.class);
        assertThatThrownBy(() -> apply("{\"content\": [], \"structure\": []}", null))
                .isInstanceOf(CvReviewChecks.Rejected.class);
        String onlyBad = suggestion("Profile", "Not a line of this CV at all", "Change it.");
        assertThatThrownBy(() -> apply(panels(onlyBad, "", "") + "}", null)).isInstanceOf(CvReviewChecks.Rejected.class);
    }

    @Test
    void aSuggestionWithoutASectionOrAChangeIsDropped() {
        Stored kept = apply(panels(GOOD + "," + suggestion("", "", "Something.") + "," + suggestion("Profile", "", ""),
                "", "") + "}", null);

        assertThat(kept.content()).hasSize(1);
        assertThat(kept.checks().kept()).isEqualTo(1);
    }
}
