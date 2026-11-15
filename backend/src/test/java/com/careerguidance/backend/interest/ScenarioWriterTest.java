package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.picture.WorkKinds;

import tools.jackson.databind.json.JsonMapper;

/**
 * The scenario's checks name why a reply could not be used (the diagnosis of 2026-11-15: most scenarios were refused and the log said
 * only that), and a usable reply still passes. No model is called.
 */
class ScenarioWriterTest {

    private static final WorkKinds KINDS = WorkKinds.load(Path.of("../datasets"), JsonMapper.builder().build());
    private static final ScenarioWriter WRITER = new ScenarioWriter(null, null, KINDS, 900);
    private static final Set<String> TITLES = ScenarioWriter.titleWords(List.of("Nurse", "Software Developer"));

    private static ScenarioWriter.Checked check(String raw) {
        return WRITER.checked(raw, List.of("Which would you rather do on a free afternoon?"), TITLES);
    }

    @Test
    void aUsableReplyPasses() {
        ScenarioWriter.Checked c = check("""
                {"text": "Your team has a free day. Which would you rather spend it on?",
                 "choices": [{"text": "Looking after people who are unwell", "kinds": ["caring"]},
                             {"text": "Fixing a slow program", "kinds": ["computers", "data"]}]}""");
        assertThat(c.scenario()).isNotNull();
        assertThat(c.reason()).isNull();
    }

    @Test
    void eachRefusalSaysWhy() {
        assertThat(check("not json").reason()).isEqualTo("the reply is not JSON");
        assertThat(check("""
                {"text": "Your team has a free day. Which would you rather do?",
                 "choices": [{"text": "Help a nurse on the ward", "kinds": ["caring"]},
                             {"text": "Fix a slow program", "kinds": ["computers"]}]}""").reason())
                .isEqualTo("choice 1 names the career title \"nurse\"");
        assertThat(check("""
                {"text": "Your team has a free day. Which would you rather do?",
                 "choices": [{"text": "Look after people", "kinds": ["care"]},
                             {"text": "Fix a slow program", "kinds": ["computers"]}]}""").reason())
                .isEqualTo("choice 1 names kinds that do not exist [care]");
        assertThat(check("""
                {"text": "Your team has a free day. Which would you rather do?",
                 "choices": [{"text": "Look after people", "kinds": ["caring"]},
                             {"text": "Comfort a patient", "kinds": ["caring"]}]}""").reason())
                .isEqualTo("choice 2 has the same kinds as another [caring]");
        assertThat(check("""
                {"text": "Which would you rather do on a free afternoon?",
                 "choices": [{"text": "Look after people", "kinds": ["caring"]},
                             {"text": "Fix a slow program", "kinds": ["computers"]}]}""").reason())
                .isEqualTo("the question was asked already");
        assertThat(check("""
                {"text": "You have 3 hours free. Which would you rather do?",
                 "choices": [{"text": "Look after people", "kinds": ["caring"]},
                             {"text": "Fix a slow program", "kinds": ["computers"]}]}""").reason())
                .isEqualTo("the question has a digit");
    }

    @Test
    void theScenariosAlreadyAskedAreInThePromptAndTheRetrySaysWhy() {
        double[] picture = new double[KINDS.size()];
        java.util.Map<String, double[]> pictures = java.util.Map.of("C1", picture, "C2", picture);
        List<ScenarioWriter.Career> lead = List.of(new ScenarioWriter.Career("C1", "Botanist", "Studies plants."),
                new ScenarioWriter.Career("C2", "Data Scientist", "Finds patterns in data."));
        assertThat(WRITER.prompt(lead, pictures, List.of())).doesNotContain("[asked]");
        String prompt = WRITER.prompt(lead, pictures, List.of("Your study group has a free afternoon. Which task would you enjoy?"));
        assertThat(prompt).contains("[asked]\n- Your study group has a free afternoon. Which task would you enjoy?\n[/asked]");
        assertThat(prompt.indexOf("[/careers]")).isLessThan(prompt.indexOf("[asked]"));
        assertThat(ScenarioWriter.retry("the question was asked already"))
                .startsWith("That question could not be used: the question was asked already. Write a different one");
    }

    @Test
    void aReplyIsLoggedOnOneLine() {
        assertThat(ScenarioWriter.forLog("{\n  \"text\": \"a\"\n}")).isEqualTo("{ \"text\": \"a\" }");
        assertThat(ScenarioWriter.forLog(null)).isEqualTo("(none)");
    }
}
