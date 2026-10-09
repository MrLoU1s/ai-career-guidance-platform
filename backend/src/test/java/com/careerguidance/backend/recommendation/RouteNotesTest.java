package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.careerguidance.backend.knowledge.Csv;

import tools.jackson.databind.json.JsonMapper;

/**
 * The route notes of Decision 46(d), built from the real rule file and the real careers (G-a acceptance test 7 at the
 * unit level; the endpoint test shows it through the whole request). The expected wording is the figures' own:
 * Figure 4.12 draws "You said: {the preference}. This career's recorded route: “{the sentence}”".
 */
class RouteNotesTest {

    private static final Path DATASETS = Path.of("../datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final RouteNotes NOTES = RouteNotes.load(DATASETS, JSON);

    private static final String INTERNSHIP = "You said: Avoid a compulsory internship or pupillage after my degree. "
            + "This career's recorded route: “";
    private static final String EXAM = "You said: Avoid extra professional or licensure exams after my degree. "
            + "This career's recorded route: “";

    private static Map<String, String> career(String id) throws IOException {
        return Csv.read(Files.readString(DATASETS.resolve("careers.csv"))).stream()
                .filter(row -> row.get("career_id").equals(id)).findFirst().orElseThrow();
    }

    private static List<String> notes(String id, String... ticked) throws IOException {
        Map<String, String> row = career(id);
        return NOTES.notesFor(List.of(ticked), Map.of(
                "route_internship", Boolean.parseBoolean(row.get("route_internship")),
                "route_exam", Boolean.parseBoolean(row.get("route_exam"))), row.get("entry_routes"));
    }

    @Test
    void thePreferencesAreTheRuleFilesInItsOrder() {
        assertThat(NOTES.preferences()).extracting(RouteNotes.Preference::id)
                .containsExactly("avoid-internship", "avoid-exam");
        assertThat(NOTES.preferences()).extracting(RouteNotes.Preference::flag)
                .containsExactly("route_internship", "route_exam");
    }

    @Test
    void aTickedPreferenceWhoseFlagIsTrueGetsOneNoteQuotingTheRouteSentence() throws IOException {
        assertThat(notes("C002", "avoid-exam")).containsExactly(EXAM + "CPA(K): KASNEB sets the curriculum and "
                + "examinations, and completing the course is required for ICPAK registration.”");
    }

    @Test
    void aTickedPreferenceWhoseFlagIsFalseGetsNoNote() throws IOException {
        // Accountant's recorded route names an exam and no internship: the false flag implies nothing.
        assertThat(notes("C002", "avoid-internship")).isEmpty();
        // Software Engineer's names neither.
        assertThat(notes("C001", "avoid-internship", "avoid-exam")).isEmpty();
    }

    @Test
    void theFlagDecidesNotTheWordsOfTheRoute() {
        // The import makes a flag agree with its route both ways, so the two cannot disagree on loaded data. The rule is
        // still the flag's (Decision 46: a false flag produces no note and implies nothing), and a note never quotes
        // a route that does not name the step.
        String route = "A degree. A compulsory internship follows, then the exam.";

        assertThat(NOTES.notesFor(List.of("avoid-internship", "avoid-exam"),
                Map.of("route_internship", false, "route_exam", false), route)).isEmpty();
        assertThat(NOTES.notesFor(List.of("avoid-internship"), Map.of("route_internship", true), "A degree.")).isEmpty();
        assertThat(NOTES.notesFor(List.of("avoid-internship"), Map.of(), route)).isEmpty();
    }

    @Test
    void aTrueFlagWithNothingTickedGetsNoNote() throws IOException {
        assertThat(notes("C003")).isEmpty();
        assertThat(notes("C018")).isEmpty();
    }

    @Test
    void oneNotePerTickedPreferenceInTheRuleFilesOrderWhateverOrderTheyWereGiven() throws IOException {
        List<String> both = notes("C003", "avoid-exam", "avoid-internship");

        assertThat(both).hasSize(2);
        assertThat(both.get(0)).startsWith(INTERNSHIP);
        assertThat(both.get(1)).startsWith(EXAM);
        // Nurse's one sentence names both steps, so both notes quote it: a different label over the same fact.
        String sentence = both.get(0).substring(INTERNSHIP.length());
        assertThat(both.get(1)).endsWith(sentence);
        assertThat(sentence).contains("licensure exam").contains("internship");
    }

    @Test
    void aSentenceIsNotCutAtAnAbbreviationInsideACitation() throws IOException {
        // Advocate's route cites "Advocates Act s. 13: ..."; the split needs a capital letter after the full stop.
        List<String> notes = notes("C010", "avoid-internship");

        assertThat(notes).singleElement().asString().startsWith(INTERNSHIP + "Advocates Act s. 13: pupillage");
    }

    @Test
    void medicalPractitionerHasAnInternshipNoteAndNoExamNote() throws IOException {
        assertThat(notes("C018", "avoid-internship", "avoid-exam")).singleElement().asString()
                .startsWith(INTERNSHIP).contains("full registration needs a recognised degree and internship");
    }

    @Test
    void theNoteIsOnlyTheTemplateTheLabelAndAQuotationFromTheCareersOwnRoute() throws IOException {
        for (String id : List.of("C002", "C003", "C010", "C018")) {
            String route = career(id).get("entry_routes");
            for (String note : notes(id, "avoid-internship", "avoid-exam")) {
                String quoted = note.substring(note.indexOf('“') + 1, note.lastIndexOf('”'));
                assertThat(route).as("the quotation in %s's note", id).contains(quoted);
            }
        }
    }

    @Test
    void aRuleFileWhosePreferenceNamesAnUndefinedFlagIsRefused(@TempDir Path temp) throws IOException {
        String text = Files.readString(DATASETS.resolve("curation-rules.json"));
        String broken = text.replace("\"flag\": \"route_exam\"", "\"flag\": \"route_unknown\"");
        assertThat(broken).isNotEqualTo(text);
        Files.writeString(temp.resolve("curation-rules.json"), broken);

        assertThatThrownBy(() -> RouteNotes.load(temp, JSON)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("route_unknown");
    }
}
