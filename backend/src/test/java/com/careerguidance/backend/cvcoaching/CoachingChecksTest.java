package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The checks coaching makes in code (Decision 97, C1, C2, C3, C5; Decision 98): quotes are found where they claim to come from, a
 * rewrite that adds a fact is refused, the vocabulary treats one thing written two ways as one, and no part may score or speak of
 * hiring or pay.
 */
class CoachingChecksTest {

    private static final CoachingVocabulary VOCABULARY = new CoachingVocabulary(
            List.of(List.of("SQL", "Structured query language SQL", "PostgreSQL"), List.of("JavaScript", "JS"),
                    List.of("Microsoft Excel", "Excel", "spreadsheets"), List.of("C#", ".NET")),
            Set.of("Python", "Tableau", "Economics and Accounting", "C"));

    // ---- quotes (C1, C2) ---------------------------------------------------------------------------------------------------

    @Test
    void aQuoteIsFoundWhereItClaimsToComeFromWhateverItsSpacingCaseAndDashes() {
        String job = "We need someone with\nstrong  SQL skills — and experience of Python.\nNice to have: Tableau.";

        assertThat(CoachingChecks.quotes("strong SQL skills - and experience", job)).isTrue();
        assertThat(CoachingChecks.quotes("STRONG sql skills", job)).isTrue();
        assertThat(CoachingChecks.quotes("• strong SQL skills", job)).isTrue();
        // invented, or too short to prove anything
        assertThat(CoachingChecks.quotes("five years of Java", job)).isFalse();
        assertThat(CoachingChecks.quotes("SQL", job)).isFalse();
        assertThat(CoachingChecks.quotes("", job)).isFalse();
    }

    @Test
    void aSkillsListIsAClaimNotEvidenceOfUse() {
        String cv = "Skills: Python, SQL, Excel, Tableau\nBuilt a Python script that cleaned 4,000 survey records for the county office.";

        assertThat(CoachingChecks.isListOrListItem("Skills: Python, SQL, Excel, Tableau", cv)).isTrue();
        assertThat(CoachingChecks.isListOrListItem("Python, SQL, Excel", cv)).isTrue();
        assertThat(CoachingChecks.isListOrListItem("Built a Python script that cleaned 4,000 survey records", cv)).isFalse();
    }

    @Test
    void aMaskedContactLineIsNeverACvLineToQuote() {
        // found in the real-model pass: "Nairobi | [phone removed] | [email removed]" was quoted as evidence of county knowledge
        String sent = "Wanjiru Example\nNairobi | [phone removed] | [email removed]\nCleaned household survey data for three counties";

        assertThat(CoachingSteps.cvLinesOf(sent, VOCABULARY)).containsExactly("Cleaned household survey data for three counties");
    }

    // ---- rewrites add no fact (C5) -----------------------------------------------------------------------------------------

    @Test
    void aRewriteThatAddsANumberANameOrAToolIsRefused() {
        String original = "Helped the finance team prepare monthly reports using Excel.";

        assertThat(CoachingChecks.addedFacts(original,
                "Prepared monthly finance reports in Excel, cutting preparation time by 30%.", VOCABULARY)).contains("30%");
        assertThat(CoachingChecks.addedFacts(original,
                "Prepared monthly finance reports for Safaricom in Excel.", VOCABULARY)).contains("safaricom");
        assertThat(CoachingChecks.addedFacts(original,
                "Prepared monthly finance reports in Excel and Tableau.", VOCABULARY)).contains("tableau");
        // a tool written in small letters is still a fact
        assertThat(CoachingChecks.addedFacts(original, "Prepared monthly reports with python and Excel.", VOCABULARY))
                .contains("python");
    }

    @Test
    void aRewriteThatOnlyRewordsAndLeavesPlaceholdersIsKept() {
        String original = "helped the finance team prepare monthly reports using excel for 12 departments";

        assertThat(CoachingChecks.addedFacts(original,
                "Prepared monthly finance reports in Microsoft Excel for 12 departments, saving [add the number] hours a month.",
                VOCABULARY)).isEmpty();
        assertThat(CoachingChecks.addedFacts(original,
                "Prepared the monthly reports of [add the name] using spreadsheets for 12 departments.", VOCABULARY)).isEmpty();
    }

    @Test
    void numbersAreComparedWithoutTheirThousandsMarks() {
        assertThat(CoachingChecks.addedFacts("Cleaned 4000 survey records", "Cleaned 4,000 survey records in Python",
                VOCABULARY)).containsExactly("python");
        assertThat(CoachingChecks.addedFacts("Cleaned 4,000 survey records", "Cleaned and checked 4000 survey records",
                VOCABULARY)).isEmpty();
    }

    // ---- one vocabulary (C3) -------------------------------------------------------------------------------------------------

    @Test
    void oneThingWrittenTwoWaysIsOneTermAndASingleLetterIsNeverMatchedAlone() {
        assertThat(VOCABULARY.termsIn("Wrote PostgreSQL queries and JS for the dashboard")).containsExactlyInAnyOrder("sql",
                "javascript");
        assertThat(VOCABULARY.names("Kept the budget in spreadsheets", "Microsoft Excel")).isTrue();
        assertThat(VOCABULARY.names("Built an API in .NET", "C#")).isTrue();
        // "C" is a career's tool, but a grade of C is not it
        assertThat(VOCABULARY.termsIn("KCSE mean grade C plain")).isEmpty();
        assertThat(VOCABULARY.names("Wrote Java services", "JavaScript")).isFalse();
    }

    // ---- wording (FR-05's non-outputs, kept) -----------------------------------------------------------------------------

    @Test
    void noPartMayScoreTheCvOrSpeakOfHiringPayOrChances() {
        assertThat(CoachingChecks.usesBannedWording("Your CV scores 7/10 for this role.")).isTrue();
        assertThat(CoachingChecks.usesBannedWording("This would make you more employable.")).isTrue();
        assertThat(CoachingChecks.usesBannedWording("You have a good chance of being hired.")).isTrue();
        assertThat(CoachingChecks.usesBannedWording("The salary for this role is high.")).isTrue();
        assertThat(CoachingChecks.usesBannedWording("Your readiness for this job is clear.")).isTrue();
        assertThat(CoachingChecks.usesBannedWording("Pay close attention to the order of your sections.")).isFalse();
        assertThat(CoachingChecks.usesBannedWording("Add your KCSE grade under Education.")).isFalse();
    }

    @Test
    void aReplyThatQuotesWordsTheCvDoesNotHoldIsWritingTheCv() {
        String cv = "Built a Python script that cleaned survey records.";

        assertThat(CoachingChecks.writesTheCv("Try: \"Led a team of five analysts to automate reporting\"", cv)).isTrue();
        assertThat(CoachingChecks.writesTheCv("Your line \"Built a Python script that cleaned survey records\" is clear.", cv))
                .isFalse();
    }

    @Test
    void aLineWrittenAsTheStudentsOwnMayCarryAPercentageButStillNoScoreOrHiringClaim() {
        // Decision 100(e): realistic figures in a CV line; Decision 106: a percentage of an achievement is not a match percentage
        assertThat(CoachingChecks.usesBannedOwnLineWording("Cut reporting errors by 40% across 47 counties.")).isFalse();
        assertThat(CoachingChecks.usesBannedWording("Cut reporting errors by 40% across 47 counties.")).isTrue();
        assertThat(CoachingChecks.usesBannedOwnLineWording("Rated 8/10 by the panel.")).isTrue();
        assertThat(CoachingChecks.usesBannedOwnLineWording("A 90% match score for the role.")).isTrue();
        assertThat(CoachingChecks.usesBannedOwnLineWording("Built a dashboard that will get you hired.")).isTrue();
    }
}
