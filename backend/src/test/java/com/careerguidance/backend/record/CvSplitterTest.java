package com.careerguidance.backend.record;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * The split's checks in code (FR-13 rule 5): a field the CV does not say is dropped, and, found on the laptop's real-model pass, the
 * entry's own title and date lines are not kept as its points; nothing above the first heading is sent.
 */
class CvSplitterTest {

    private static final String SENT = """
            Education
            BSc Statistics, Strathmore University
            Sept 2023 - 2027
            Modules: Regression analysis, Survey sampling
            Experience
            Data intern, Kenya National Bureau of Statistics
            May 2025 - Aug 2025
            • Cleaned household budget survey data for 1,200 respondents in R""";

    @Test
    void anEntrysOwnTitleAndDateLinesAreNotKeptAsItsPointsAndWhatTheCvDoesNotSayIsDropped() {
        String reply = """
                {"entries": [
                  {"kind": "education", "title": "BSc Statistics", "organisation": "Strathmore University", "start": "Sept 2023", \
                "end": "2027", "lines": ["BSc Statistics, Strathmore University", "Sept 2023 - 2027", "Modules: Regression analysis, \
                Survey sampling"]},
                  {"kind": "work", "title": "Data intern", "organisation": "Kenya National Bureau of Statistics", "start": "May 2025", \
                "end": "Aug 2025", "lines": ["Data intern, Kenya National Bureau of Statistics", "May 2025 - Aug 2025", \
                "Cleaned household budget survey data for 1,200 respondents in R", "Led a team of twenty analysts"]}]}""";
        List<Map<String, Object>> kept = CvSplitter.check(JsonMapper.builder().build().readTree(reply), SENT);
        assertThat(kept).hasSize(2);
        assertThat(kept.get(0).get("lines")).isEqualTo(List.of("Modules: Regression analysis, Survey sampling"));
        assertThat(kept.get(1).get("lines")).isEqualTo(List.of("Cleaned household budget survey data for 1,200 respondents in R"));
    }

    @Test
    void onlyTheLinesFromTheFirstHeadingOnAreSent() {
        String text = "Wanjiku Mwangi\nwanjiku@example.com | +254 711 000 111\nProfile\nA statistics student.\nSkills\nR";
        assertThat(CvSplitter.fromFirstHeading(text)).isEqualTo("Profile\nA statistics student.\nSkills\nR");
        assertThat(CvSplitter.fromFirstHeading("Wanjiku Mwangi\nI like data.")).isNull();
    }

    @Test
    void aLineWithMoreThanItsEntrysFieldsAndJoiningWordsIsAPoint() {
        assertThat(CvSplitter.onlyItsOwnFields("Data intern at the Kenya National Bureau of Statistics", List.of("Data intern",
                "Kenya National Bureau of Statistics"))).isTrue();
        assertThat(CvSplitter.onlyItsOwnFields("Data intern: wrote the survey report", List.of("Data intern",
                "Kenya National Bureau of Statistics"))).isFalse();
        assertThat(CvSplitter.onlyItsOwnFields("Treasurer, Strathmore Statistics Society (2024 - Present)", List.of("Treasurer",
                "Strathmore Statistics Society", "2024", "Present"))).isTrue();
    }
}
