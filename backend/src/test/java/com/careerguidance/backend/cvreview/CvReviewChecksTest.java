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

    // ===== Decision 59(a): a section is a short label, or the suggestion is dropped (never tidied) ===============

    @Test
    void aSectionThatIsNotAShortLabelIsDroppedCountedAndNeverTidied() {
        List<String> notLabels = List.of(
                "The introduction should summarise who you are and what you hope to do",
                "Personal statement and profile summary", // five words
                "Skills: tools and languages", // a colon
                "Add your dates.", "Is this clear?", "Education; skills",
                "GENERAL_PRESENTATION_AND_LAYOUT_ISSUES", // five words, joined by underscores
                "X".repeat(CvReviewChecks.MAX_LABEL_CHARS + 1));
        for (String section : notLabels) {
            Stored kept = apply(panels(GOOD + "," + suggestion(section, "", "Say more."), "", "") + "}", null);
            assertThat(kept.content()).as(section).extracting(Suggestion::section).containsExactly("Work experience");
            assertThat(kept.checks().labelsDropped()).as(section).isEqualTo(1);
            assertThat(kept.checks().produced()).as(section).isEqualTo(2);
        }
    }

    @Test
    void aShortLabelIsKeptExactlyAsTheModelWroteIt() {
        // One to four words, at most 40 characters. Capitals are the prompt's business: the check neither judges nor
        // changes them, so a label in capitals or with an underscore comes through unchanged.
        List<String> labels = List.of("Education", "Personal statement", "CV summary", "Work experience (internship)",
                "Skills & interests", "Impact/Achievement", "PERSONAL STATEMENT", "GENERAL_STRUCTURE",
                "X".repeat(CvReviewChecks.MAX_LABEL_CHARS));
        for (String section : labels) {
            Stored kept = apply(panels(suggestion(section, "", "Say more."), "", "") + "}", null);
            assertThat(kept.content()).as(section).extracting(Suggestion::section).containsExactly(section);
            assertThat(kept.checks().labelsDropped()).as(section).isZero();
        }
    }

    @Test
    void aReplyWhoseEverySectionIsASentenceIsRejectedAsNoReview() {
        String sentence = suggestion("Write a short introduction that says who you are and what you want", "", "Add it.");
        assertThatThrownBy(() -> apply(panels(sentence, sentence, sentence) + "}", null))
                .isInstanceOf(CvReviewChecks.Rejected.class);
    }

    @Test
    void theLabelCounterCountsOnlyWhatTheEarlierChecksLetThrough() {
        // A bad label that also has a quote not in the CV is counted as a missing quote, as it always was.
        String both = suggestion("This label is far too long to be one", "Not a line of this CV", "Change it.");
        Stored kept = apply(panels(GOOD + "," + both, "", "") + "}", null);

        assertThat(kept.checks().quotesNotFound()).isEqualTo(1);
        assertThat(kept.checks().labelsDropped()).isZero();
    }

    @Test
    void aReviewStoredBeforeTheLabelCounterExistedReadsItAsZero() throws Exception {
        String old = "{\"produced\":4,\"kept\":3,\"quotesNotFound\":1,\"rewritesDropped\":0,\"wordingDropped\":0,"
                + "\"skillsDowngraded\":2}";
        assertThat(JsonMapper.builder().build().readValue(old, CvFeedback.Checks.class))
                .isEqualTo(new CvFeedback.Checks(4, 3, 1, 0, 0, 2, 0));
    }

    // ===== Decision 59(b): a list is three or more short pieces; a sentence with commas is not ================

    private static final String LIST_CV = String.join("\n",
            "- We built the app, tested it with users, and fixed the bugs they found.",
            "Backend: Java 21, Spring Boot, PostgreSQL, Docker",
            "- Raised 200,000 and 150,000 shillings",
            "• Led the team, ran the tests",
            "Skills: MS Office, teamwork, SQL, communication, Python");

    @Test
    void aPlainSentenceWithThreeCommasIsNotAList() {
        assertThat(CvReviewChecks.isListOrListItem(
                "We built the app, tested it with users, and fixed the bugs they found.", LIST_CV)).isFalse();
        // The sentence from conformance row 53, in made-up words: four pieces, and the first is eight words long.
        String sentence = "Designed a secured booking system with login checks, staff permissions, card payments, "
                + "and order tracking.";
        assertThat(CvReviewChecks.isListOrListItem(sentence, sentence)).isFalse();
        assertThat(CvReviewChecks.isListOrListItem("staff permissions", sentence)).isFalse();
    }

    @Test
    void aToolsLineIsAListAndEachOfItsItemsIsAListItem() {
        assertThat(CvReviewChecks.isListOrListItem("Backend: Java 21, Spring Boot, PostgreSQL, Docker", LIST_CV)).isTrue();
        assertThat(CvReviewChecks.isListOrListItem("Spring Boot", LIST_CV)).isTrue();
        assertThat(CvReviewChecks.isListOrListItem("Java 21", LIST_CV)).isTrue();
        assertThat(CvReviewChecks.isListOrListItem("Backend: Java 21", LIST_CV)).isTrue();
        assertThat(CvReviewChecks.isListOrListItem("Python", LIST_CV)).isTrue();
        // A heading that is longer than a label is still a heading of the list, not an item of it.
        assertThat(CvReviewChecks.isList("Programming languages and frameworks: Java, Python, Go")).isTrue();
    }

    @Test
    void aThousandsCommaIsNotASeparator() {
        // Split on every comma, "200,000 and 150,000" would be three short pieces and a list.
        assertThat(CvReviewChecks.isList("Raised 200,000 and 150,000 shillings")).isFalse();
        assertThat(CvReviewChecks.isListOrListItem("Raised 200,000 and 150,000 shillings", LIST_CV)).isFalse();
        assertThat(CvReviewChecks.isListOrListItem("Raised 200,000 shillings", "- Raised 200,000 shillings")).isFalse();
        // Digits that do not form a group of three are still separated.
        assertThat(CvReviewChecks.isList("Years 2020,2021,2022")).isTrue();
    }

    @Test
    void aLeadingBulletIsNotASeparator() {
        // With the bullet counted, "• Led the team, ran the tests" would be three short pieces and a list.
        assertThat(CvReviewChecks.isList("• Led the team, ran the tests")).isFalse();
        assertThat(CvReviewChecks.isListOrListItem("• Led the team, ran the tests", LIST_CV)).isFalse();
        assertThat(CvReviewChecks.isListOrListItem("Led the team, ran the tests", LIST_CV)).isFalse();
        for (String bullet : List.of("-", "–", "*", "·", "•")) {
            assertThat(CvReviewChecks.isList(bullet + " Led the team, ran the tests")).as(bullet).isFalse();
        }
        // A dash bullet is not a separator but is not part of the first item either: "Java" is an item of this line.
        assertThat(CvReviewChecks.isList("- Java, Python, Go, SQL")).isTrue();
        assertThat(CvReviewChecks.isListOrListItem("Java", "- Java, Python, Go, SQL")).isTrue();
        // A bullet mark between items still separates them.
        assertThat(CvReviewChecks.isList("Java • Python • Go")).isTrue();
    }

    @Test
    void aPieceOfSixWordsIsLongAndAPieceOfFiveIsShort() {
        assertThat(CvReviewChecks.isList("one two three four five, six seven eight nine ten, "
                + "eleven twelve thirteen fourteen fifteen")).isTrue();
        assertThat(CvReviewChecks.isList("one two three four five, six seven eight nine ten, "
                + "eleven twelve thirteen fourteen fifteen sixteen")).isFalse();
        assertThat(CvReviewChecks.MAX_PIECE_WORDS).isEqualTo(5);
        // Two pieces are never a list.
        assertThat(CvReviewChecks.isList("Java, Python")).isFalse();
    }

    @Test
    void aSkillQuotedFromASentenceStandsAndOneQuotedFromAToolsLineDoesNot() {
        String cvLines = "- Designed a secured booking system with login checks, staff permissions, card payments, "
                + "and order tracking.\nTools: Git, Docker, Linux, Figma, Postman";
        String relevance = ", \"relevance\": {"
                + "\"Programming\": {\"shown\": true, \"quote\": \"Tools: Git, Docker, Linux, Figma, Postman\"},"
                + "\"Critical Thinking\": {\"shown\": false, \"quote\": \"\"},"
                + "\"Systems Analysis\": {\"shown\": true, \"quote\": \"- Designed a secured booking system with login "
                + "checks, staff permissions, card payments, and order tracking.\"}}}";
        String anySuggestion = suggestion("Skills", "", "Say what each tool was used for.");
        Stored kept = checks.apply(new Reply(panels("", "", anySuggestion) + relevance, "stop", 2000, 400), cvLines,
                CAREER);

        assertThat(kept.relevance()).extracting(SkillEvidence::shown).containsExactly(false, false, true);
        assertThat(kept.checks().skillsDowngraded()).isEqualTo(1);
    }

    @Test
    void aSuggestionWithoutASectionOrAChangeIsDropped() {
        Stored kept = apply(panels(GOOD + "," + suggestion("", "", "Something.") + "," + suggestion("Profile", "", ""),
                "", "") + "}", null);

        assertThat(kept.content()).hasSize(1);
        assertThat(kept.checks().kept()).isEqualTo(1);
    }
}
