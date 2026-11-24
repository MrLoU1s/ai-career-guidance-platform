package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.cvcoaching.CvAnalysis.Check;
import com.careerguidance.backend.cvcoaching.CvAnalysis.Result;

/**
 * Item D1 (W3 plan; Decision 75): what is read off a CV's text with no model. The CVs are invented, in the shapes real ones come in
 * (a plain one, one in the shape of the W3 CV with its contact details joined by dots, one that names its sections differently, one
 * with slips in its dates and bullets, and one that is nearly empty), never a real student's. What is held: a finding is a check on
 * the text and not a verdict, the CV's own line is quoted, advice appears only for a check that did not pass, and nothing reads as a
 * score.
 */
class CvAnalysisTest {

    private static final String PLAIN = """
            Amina Wanjiru
            Nairobi, Kenya · +254 712 345 678 · amina.wanjiru@example.com
            linkedin.com/in/aminawanjiru · github.com/aminaw

            PROFILE
            Final-year Bachelor of Science in Statistics student who has built dashboards for a student society and tutored
            first-year mathematics. Looking for a graduate data analyst role.

            EDUCATION
            Bachelor of Science in Statistics, Example University — 2022 – 2026
            Kenya Certificate of Secondary Education, Example High School — 2018 – 2021

            WORK EXPERIENCE
            Data Intern — Example Analytics Ltd
            June 2025 – August 2025
            • Cleaned and merged survey data from 12 branches using Python.
            • Built a weekly dashboard that the operations team used in meetings.
            • Presented findings to the branch managers.

            Mathematics Tutor — Example University
            January 2024 – May 2025
            • Tutored 15 first-year students each semester.
            • Wrote practice sheets for weekly sessions.

            SKILLS
            Python, SQL, Excel, Tableau, statistics

            REFERENCES
            Available on request.
            """;

    /** The shape of the W3 CV: contact details joined by dots, headings in capitals, no link to a professional network. */
    private static final String JOINED = """
            WANJIKU MWANGI
            Mombasa, Kenya · +254 700 111 222 · wanjiku.mwangi@example.com
            github.com/wanjikum · wanjiku.netlify.app
            PROFILE
            Front-end developer and Computer Science diploma holder with experience building responsive web applications.
            TECHNICAL SKILLS
            Languages: JavaScript (ES6+), HTML5, CSS3, Java, C
            Platforms: Git/GitHub, Netlify (deployment), VS Code
            WORK EXPERIENCE
            Technical Operator — Example Clothing Company
            August 2026 – September 2026
            • Operated printing machinery to produce custom apparel graphics.
            • Designed digital mockups for client orders.
            • Consulted directly with clients on design specifications.
            EDUCATION
            Diploma in Computer Science, Example College — 2023 – 2025
            """;

    private static final String OTHER_WORDS = """
            Brian Otieno
            0722 333 444 | brian.otieno@example.com | linkedin.com/in/brianotieno
            Personal Statement
            Second-year accounting student looking for an internship.
            Academic Background
            Bachelor of Commerce (Accounting), Example University, 2024 - present
            Industrial Attachment
            Accounts Clerk, Example Traders
            03/2025 - 05/2025
            - Reconciled the weekly cash book.
            Date of Birth: 12 March 2004
            Marital Status: Single
            Referees
            Jane Doe, Lecturer, jane.doe@example.com, 0733 444 555
            """;

    private static final String SLIPS = """
            Carol Njeri
            Kisumu · 0711 222 333 · carol.njeri@example.com · linkedin.com/in/carolnjeri
            PROFILE
            Student.
            EDUCATION
            Bachelor of Arts, Example University, 2021
            EXPERIENCE
            Shop Assistant, Example Shop
            June 2021 – August 2021
            • Served customers.
            Sales Assistant, Another Shop
            Aug 2025 – Jan 2024
            - Counted stock.
            Cashier, Third Shop
            03/2026 – 09/2026
            """;

    private static final String SPARSE = """
            Peter Otieno
            I am a hardworking student looking for any job.
            Call me on 0712345678.
            """;

    private static List<String> findings(Result result) {
        return result.lookAt().stream().map(Check::finding).toList();
    }

    @Test
    void aPlainCvWithEverythingGetsNoChecksAndAListOfWhatItShows() {
        Result result = CvAnalysis.analyse(PLAIN);

        assertThat(result.lookAt()).isEmpty();
        assertThat(result.shows()).contains(
                "Near the top of your CV I found an email address, a phone number, 2 links.",
                "Dates: I found 4 date ranges.",
                "Bullet points: 5 under your experience; 5 start with an action verb and 2 contain a number.");
        assertThat(result.shows().get(0)).startsWith("Sections I recognised by their headings: Introduction (your heading \"PROFILE\"); "
                + "Education (your heading \"EDUCATION\"); Work experience (your heading \"WORK EXPERIENCE\"); Skills (your heading "
                + "\"SKILLS\"); References (your heading \"REFERENCES\").");
        assertThat(result.shows()).anyMatch(s -> s.startsWith("Length: ") && s.endsWith(" words."));
    }

    @Test
    void aCvShapedLikeTheW3OneIsNotToldToMoveItsProfileOrToCheckAnyLineAndOnlyTheMissingLinkAndTheMissingResultAreRaised() {
        Result result = CvAnalysis.analyse(JOINED);

        assertThat(findings(result)).containsExactly("I could not find a link to a professional network profile, such as LinkedIn.",
                "I could not find what came of it in this entry: a number or a word that points to a result.");
        Check only = result.lookAt().get(0);
        assertThat(only.advice()).isEqualTo("A link to a professional network profile is worth adding if you have one.");
        Check noResult = result.lookAt().get(1);
        assertThat(noResult.quotes()).containsExactly("Technical Operator — Example Clothing Company");
        assertThat(noResult.advice()).isEqualTo("What counts is the result, so for each experience note what you did and what came of it.");
        assertThat(result.shows()).contains("Near the top of your CV I found an email address, a phone number, 2 links.");
        // headings are read as the CV's own: "TECHNICAL SKILLS" is Skills
        assertThat(result.shows().get(0)).contains("Skills (your heading \"TECHNICAL SKILLS\")");
    }

    @Test
    void anEntryIsReadForANumberOrAWordThatPointsToAResultAndOnlyAnEntryWithNoneIsNamed() {
        String cv = """
                Lucy Wambui
                lucy@example.com · 0712 000 111 · linkedin.com/in/lucyw
                PROFILE
                A student.
                EDUCATION
                BCom, Example University, 2022 – 2026
                EXPERIENCE
                Shop Assistant — Example Shop
                June 2025 – August 2025
                • Served customers at the till.
                • Arranged shelves.
                Club Treasurer — Example Society
                2024 – 2025
                • Reduced late payments by agreeing a reminder routine.
                Intern — Example Bank
                2023
                Worked in the records office and filed the daily returns for the branch in date order.
                """;

        Result result = CvAnalysis.analyse(cv);

        assertThat(result.lookAt().stream().filter(c -> c.finding().contains("what came of it")).flatMap(c -> c.quotes().stream()).toList())
                .containsExactly("Shop Assistant — Example Shop", "Intern — Example Bank");
        assertThat(result.shows()).contains("I found a number or a word pointing to a result in: \"Club Treasurer — Example Society\".");
    }

    @Test
    void atMostFourEntriesAreNamedForTheirMissingResult() {
        StringBuilder cv = new StringBuilder("Name Surname\nname@example.com · 0712 000 111\nEXPERIENCE\n");
        for (int i = 1; i <= 6; i++) {
            cv.append("Job ").append(i).append("\n• Answered the phone.\n");
        }

        Result result = CvAnalysis.analyse(cv.toString());

        assertThat(result.lookAt().stream().filter(c -> c.finding().contains("what came of it"))).hasSize(4);
    }

    @Test
    void sectionsAreFoundByTheCvsOwnHeadingWhateverItIsCalled() {
        Result result = CvAnalysis.analyse(OTHER_WORDS);

        assertThat(result.shows().get(0)).contains("Introduction (your heading \"Personal Statement\")")
                .contains("Education (your heading \"Academic Background\")")
                .contains("Work experience (your heading \"Industrial Attachment\")")
                .contains("References (your heading \"Referees\")");
        assertThat(findings(result)).doesNotContain("I could not find an education section.")
                .doesNotContain("I could not find a work experience, projects or volunteering section.");
    }

    @Test
    void personalDetailsAndSomeoneElsesContactDetailsAreRaisedWithTheUkCaveatAndTheCvsOwnLines() {
        Result result = CvAnalysis.analyse(OTHER_WORDS);

        Check personal = result.lookAt().stream().filter(c -> c.finding().contains("personal details")).findFirst().orElseThrow();
        assertThat(personal.quotes()).containsExactly("Date of Birth: 12 March 2004", "Marital Status: Single");
        assertThat(personal.advice()).contains("UK guidance; it does not tell you what employers in your own country expect");
        Check referees = result.lookAt().stream().filter(c -> c.finding().contains("references section")).findFirst().orElseThrow();
        assertThat(referees.quotes()).containsExactly("Referees");
        assertThat(referees.advice()).contains("references are available on request");
    }

    @Test
    void slipsInDatesAndBulletsAreFoundWithTheLinesTheyAreOn() {
        Result result = CvAnalysis.analyse(SLIPS);

        assertThat(findings(result)).contains("A date range ends before it starts.",
                "Your dates are written in two ways: months as words (for example \"August 2026\") and as numbers (for example \"08/2026\").",
                "The entries under \"EXPERIENCE\" run from the oldest to the newest.")
                .anyMatch(f -> f.startsWith("Your bullet points use different symbols"))
                .doesNotContain("I could not find a work experience, projects or volunteering section.");
        Check backwards = result.lookAt().stream().filter(c -> c.finding().equals("A date range ends before it starts.")).findFirst().orElseThrow();
        assertThat(backwards.quotes()).containsExactly("Aug 2025 – Jan 2024");
        assertThat(backwards.advice()).isEqualTo("Check the dates you attended or worked, and keep the same style throughout.");
    }

    @Test
    void aNearlyEmptyCvGetsCouldNotFindStatementsAndNeverAClaimThatSomethingIsMissingOrWrong() {
        Result result = CvAnalysis.analyse(SPARSE);

        assertThat(findings(result)).contains("I could not find an email address near the top of your CV.",
                "I could not find a link to a professional network profile, such as LinkedIn.",
                "I could not find an introduction (a profile or summary) under your contact details.",
                "I could not find an education section.", "I could not find a work experience, projects or volunteering section.")
                .doesNotContain("I could not find a phone number near the top of your CV.");
        assertThat(result.shows()).contains("Near the top of your CV I found a phone number.");
        assertThat(findings(result)).allMatch(f -> f.startsWith("I could not find") || f.startsWith("Your ") || f.startsWith("A date")
                || f.startsWith("The entries"));
    }

    @Test
    void everyCheckThatDidNotPassHasAdviceFromTheCvGuidanceAndNothingReadsAsAScoreOrAVerdict() {
        Pattern verdict = Pattern.compile("(?i)\\b(score|percent|rating|rated|good|bad|strong|weak|poor|excellent|fail(ed|ure)?|match|fit|verdict|suitable|suitability|"
                + "hire|hired|chance)\\b|%");
        for (String cv : List.of(PLAIN, JOINED, OTHER_WORDS, SLIPS, SPARSE)) {
            Result result = CvAnalysis.analyse(cv);

            for (Check check : result.lookAt()) {
                assertThat(check.advice()).as(check.finding()).isNotBlank();
                assertThat(check.finding() + " " + check.advice()).as(check.finding()).doesNotContainPattern(verdict);
            }
            assertThat(result.shows()).allSatisfy(s -> assertThat(s).doesNotContainPattern(verdict));
        }
    }

    @Test
    void aSentenceOrALineWithTextAfterTheWordIsNotAHeading() {
        String cv = """
                Daniel Kimani
                daniel.kimani@example.com · 0700 000 111
                I have strong skills in data and education technology.
                Skills: Python, SQL
                Education is my passion.
                • Education
                """;

        Result result = CvAnalysis.analyse(cv);

        assertThat(result.shows()).noneMatch(s -> s.startsWith("Sections I recognised"));
        assertThat(findings(result)).contains("I could not find an education section.");
    }

    @Test
    void contactDetailsRunTogetherOnOneLineByAPdfAreStillFound() {
        Result result = CvAnalysis.analyse("Wanjiku Mwangi\nMombasa, Kenya · +254 700 111 222 · wanjiku@example.com github.com/wanjikum · "
                + "wanjiku.netlify.app\nPROFILE\nA student.");

        assertThat(result.shows()).contains("Near the top of your CV I found an email address, a phone number, 2 links.");
        assertThat(findings(result)).doesNotContain("I could not find an email address near the top of your CV.")
                .doesNotContain("I could not find a phone number near the top of your CV.");
    }

    @Test
    void aDashThatAPdfCouldNotEncodeAndCameOutAsAMiddleDotStillMakesADateRange() {
        // seen on the real stack: "August 2026 – September 2026" was extracted as "August 2026 · September 2026"
        String cv = """
                Wanjiku Mwangi
                wanjiku@example.com · 0700 111 222 · linkedin.com/in/wanjiku
                PROFILE
                A student.
                EDUCATION
                Diploma in Computer Science, Example College · 2023 · 2025
                WORK EXPERIENCE
                Technical Operator · Example Company
                August 2026 · September 2026
                • Operated printing machinery and delivered 40 orders.
                """;

        Result result = CvAnalysis.analyse(cv);

        assertThat(findings(result)).doesNotContain("I could not find the dates you worked in your work experience section.");
        assertThat(result.shows()).contains("Dates: I found 2 date ranges.")
                .contains("Your education section (\"EDUCATION\") has 1 line and a year.");
    }

    /** Decision 158, A4: the nursing CV's lines, a year on the second date only and a placement heading. */
    private static final String NURSING = """
            Achieng Otieno
            achieng@example.com · 0700 222 333 · linkedin.com/in/achieng
            PROFILE
            Third-year nursing student.
            EDUCATION
            Bachelor of Science in Nursing, Example University · 2023 – 2027
            CLINICAL PLACEMENTS
            Example County Referral Hospital — Medical ward
            May to August 2025
            • Took vital signs for up to 12 patients a shift under supervision.
            Example Health Centre — Maternity
            May - July 2025
            • Assisted with antenatal clinics.
            """;

    @Test
    void aRangeWithTheYearOnTheSecondDateOnlyIsADateRangeInEveryForm() {
        for (String form : List.of("May to July 2025", "May - July 2025", "May–July 2025", "May until July 2025", "May — July 2025")) {
            Result result = CvAnalysis.analyse(NURSING.replace("May to August 2025", form));

            assertThat(result.shows()).as(form).contains("Dates: I found 3 date ranges.");
            assertThat(findings(result)).as(form).doesNotContain("A date range ends before it starts.");
        }
    }

    @Test
    void aClinicalPlacementsHeadingIsReadAsWorkExperienceWithItsDateRanges() {
        Result result = CvAnalysis.analyse(NURSING);

        assertThat(result.shows()).contains("Your work experience (\"CLINICAL PLACEMENTS\") has 2 date ranges.");
        assertThat(findings(result)).doesNotContain("I could not find a work experience, projects or volunteering section.",
                "I could not find the dates you worked in your work experience section.");
    }

    @Test
    void theOtherPlacementPracticumAndAttachmentHeadingsAreReadAsExperience() {
        for (String heading : List.of("Clinical placement", "Clinical experience", "Practicum", "Teaching practice", "Field attachment",
                "Attachments", "Industrial attachment")) {
            Result result = CvAnalysis.analyse(NURSING.replace("CLINICAL PLACEMENTS", heading));

            assertThat(result.shows()).as(heading).contains("Your work experience (\"" + heading + "\") has 2 date ranges.");
        }
    }

    @Test
    void aStartMonthAfterTheEndMonthIsTheYearBeforeAndNotABackwardsRange() {
        Result result = CvAnalysis.analyse(NURSING.replace("May to August 2025", "November to February 2025"));

        assertThat(findings(result)).doesNotContain("A date range ends before it starts.");
    }

    @Test
    void aMonthInProseIsNotTheStartOfARange() {
        Result result = CvAnalysis.analyse(NURSING.replace("• Assisted with antenatal clinics.", "• Helped patients who may need a visit in July 2025."));

        assertThat(result.shows()).contains("Dates: I found 3 date ranges.");
    }

    @Test
    void theDomainOfAnEmailAddressIsNotALink() {
        Result result = CvAnalysis.analyse("Grace Achieng\ngrace.achieng@gmail.com · 0722 111 000\nPROFILE\nA student.");

        assertThat(result.shows()).contains("Near the top of your CV I found an email address, a phone number.");
    }

    @Test
    void anIntroductionLongerThanAFewShortLinesIsRaisedWithItsHeading() {
        String longIntro = "word ".repeat(CvAnalysis.LONG_INTRODUCTION_WORDS + 5).strip();
        Result result = CvAnalysis.analyse("Mary Atieno\nmary@example.com 0711 000 222 linkedin.com/in/mary\nPROFILE\n" + longIntro);

        Check check = result.lookAt().stream().filter(c -> c.finding().contains("longer than a few short lines")).findFirst().orElseThrow();
        assertThat(check.quotes()).containsExactly("PROFILE");
        assertThat(check.advice()).contains("a few short lines");
    }

    @Test
    void aQuotedLineIsCutAtEightyCharactersWithAnEllipsis() {
        String line = "Date of Birth: " + "x".repeat(120);

        Result result = CvAnalysis.analyse("Name Surname\n" + line + "\nname@example.com 0712 345 678");

        Check check = result.lookAt().stream().filter(c -> c.finding().contains("personal details")).findFirst().orElseThrow();
        assertThat(check.quotes().get(0)).hasSize(81).endsWith("…");
    }
}
