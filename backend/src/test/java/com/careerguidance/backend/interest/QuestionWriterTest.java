package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.picture.FieldStrands;
import com.careerguidance.backend.picture.WorkKinds;

import tools.jackson.databind.json.JsonMapper;

/**
 * The model's questions (Decision 151): what a question is written from, and the checks a reply must pass, each refusal naming why. No
 * model is called.
 */
class QuestionWriterTest {

    private static final Path DATASETS = Path.of("../datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final WorkKinds KINDS = WorkKinds.load(DATASETS, JSON);
    private static final FieldStrands STRANDS = FieldStrands.load(DATASETS, JSON);
    private static final QuestionWriter WRITER = new QuestionWriter(null, null, KINDS, STRANDS, 900);
    private static final Set<String> TITLES = QuestionWriter.titleWords(List.of("Nurse", "Software Developer"));
    private static final List<String> ASKED = List.of("It's your first week in a new job. Which would you most like to spend your days doing?",
            "Survey a plot of land in a rural county before a road is built");

    private static QuestionWriter.Checked check(String raw) {
        return WRITER.checked(raw, ASKED, TITLES);
    }

    @Test
    void aQuestionIsWrittenFromTheStudentTheirAnswersTheCareersStillCloseAndEveryQuestionAsked() {
        double[] picture = new double[KINDS.size()];
        QuestionWriter.Brief brief = new QuestionWriter.Brief("Programme: BSc Informatics. Interests: robotics clubs.",
                List.of(new QuestionWriter.Said(ASKED.get(0), "Chose: Going through figures and records"),
                        new QuestionWriter.Said(ASKED.get(1), "I'd rather not")),
                List.of(new QuestionWriter.Career("C1", "Data Scientist", "Finds patterns in data."),
                        new QuestionWriter.Career("C2", "Software Developer", "Builds programs.")),
                Map.of("C1", picture, "C2", picture), List.of("computing"), ASKED, 3, 16);
        String prompt = WRITER.prompt(brief);
        assertThat(prompt).contains("[student]\nProgramme: BSc Informatics. Interests: robotics clubs.\n[/student]");
        assertThat(prompt).contains("1. It's your first week in a new job.").contains("Chose: Going through figures and records")
                .contains("I'd rather not");
        assertThat(prompt).contains("[careers]\nData Scientist: Finds patterns in data.");
        assertThat(prompt).contains("- computing.software: Software and apps");
        assertThat(prompt).contains("[asked]\n- " + ASKED.get(0) + "\n- " + ASKED.get(1) + "\n[/asked]");
        assertThat(prompt).endsWith("This is question 3 of at most 16 that you write for this student.");
        // with nothing known yet, the student part says so
        assertThat(WRITER.prompt(new QuestionWriter.Brief(null, List.of(), brief.lead(), brief.pictures(), List.of(), List.of(), 1, 16)))
                .contains("[student]\nNothing yet beyond the answers below.\n[/student]");
        // the kinds and strands are held to the real ones by the schema
        assertThat(WRITER.schema().toString()).contains("caring").contains("computing.software");
    }

    @Test
    void theBriefNamesWhatToBuildOnAndWhereItMayBeSetAndTheInstructionsGetTheKindsRight() {
        double[] picture = new double[KINDS.size()];
        QuestionWriter.Brief brief = new QuestionWriter.Brief("Interests: Biology, especially wildlife; Cryptography and security design.",
                List.of(), List.of(new QuestionWriter.Career("C1", "Data Scientist", "Finds patterns in data.")), Map.of("C1", picture),
                List.of("computing"), ASKED, 5, 16, List.of("Cryptography and security design", "Insects, birds and arachnids"),
                List.of("a hotel front desk", "a football academy"));
        String prompt = WRITER.prompt(brief);
        assertThat(prompt).contains("[focus]\n- Cryptography and security design\n- Insects, birds and arachnids\n[/focus]");
        assertThat(prompt).contains("[places]\na hotel front desk · a football academy\n[/places]");
        assertThat(prompt.indexOf("[student]")).isLessThan(prompt.indexOf("[focus]"));
        // the mistake of 2026-11-15: a choice may carry one or two kinds, not three (8 of the 15 refused replies)
        String instructions = WRITER.instructions();
        assertThat(instructions).contains("Tag an activity with one to three kinds of work").contains("one or two kinds, never three")
                .contains("based_on").contains("optional flavour");
        assertThat(instructions).doesNotContain("Tag the activity, or each choice, with the one to three kinds");
        assertThat(WRITER.schema().toString()).contains("based_on");
        // with nothing to build on the brief says so and does not leave the section empty
        assertThat(WRITER.prompt(new QuestionWriter.Brief(null, List.of(), brief.lead(), brief.pictures(), List.of(), List.of(), 1, 16)))
                .contains("[focus]\n(nothing in particular");
    }

    private static final QuestionWriter.Basis BASIS = new QuestionWriter.Basis(
            "Interests: Biology, especially wildlife; Cryptography and security design; Building software applications.",
            List.of("Cryptography and security design"));

    private static QuestionWriter.Checked checkWith(String basedOn) {
        return WRITER.checked("""
                {"form": "activity", "text": "Spend a week helping a conservancy keep its sighting records safe from tampering",
                 "kinds": ["computers", "nature"], "strands": [], "choices": [], "based_on": %s}""".formatted(basedOn), ASKED, TITLES, BASIS);
    }

    @Test
    void aQuestionMustQuoteTheStudentAndBuildOnWhatItWasToldTo() {
        // copied exactly, and an item it was told to build on: used, and kept to be shown as the reason
        QuestionWriter.Checked ok = checkWith("[\"Cryptography and security design\", \"Biology, especially wildlife\"]");
        assertThat(ok.reason()).isNull();
        assertThat(ok.written().basedOn()).containsExactly("Cryptography and security design", "Biology, especially wildlife");
        // case and punctuation do not matter, a part of an item that is whole words does
        assertThat(checkWith("[\"cryptography and security\"]").reason()).isNull();
        // words the student never wrote are dropped, and with none left the question is refused, naming what it gave
        assertThat(checkWith("[\"Quantum basket weaving\"]").reason()).startsWith("based_on holds no words the student wrote")
                .contains("Quantum basket weaving");
        assertThat(checkWith("[]").reason()).startsWith("based_on holds no words the student wrote");
        // a true quote that is not one of the items it was told to build on does not do
        assertThat(checkWith("[\"Biology, especially wildlife\"]").reason()).startsWith("it does not build on any item of [focus]")
                .contains("Cryptography and security design");
        // an invented phrase beside a true one is dropped, not shown
        assertThat(checkWith("[\"Cryptography and security design\", \"Underwater welding\"]").written().basedOn())
                .containsExactly("Cryptography and security design");
        // a student with nothing on file has nothing to quote: the check is skipped, as it is when no basis is given
        assertThat(WRITER.checked("""
                {"form": "activity", "text": "Spend a week helping a conservancy keep its sighting records safe", "kinds": ["computers"],
                 "strands": [], "choices": [], "based_on": []}""", ASKED, TITLES, new QuestionWriter.Basis("", List.of())).reason()).isNull();
    }

    @Test
    void aUsableActivityAndAUsableSituationPass() {
        QuestionWriter.Checked activity = check("""
                {"form": "activity", "text": "Spend a week helping a county clinic move its patient records onto tablets",
                 "kinds": ["computers", "caring"], "strands": ["computing.software"], "choices": []}""");
        assertThat(activity.reason()).isNull();
        assertThat(activity.written().activity()).isTrue();
        assertThat(activity.written().kinds()).containsExactly(List.of("computers", "caring"));
        assertThat(activity.written().strands()).containsExactly(List.of("computing.software"));

        QuestionWriter.Checked choice = check("""
                {"form": "choice", "text": "Your hostel's water pump breaks before exams. What would you rather do?", "kinds": [],
                 "strands": [], "choices": [{"text": "Take it apart and fix it", "kinds": ["hands"], "strands": []},
                 {"text": "Organise who fetches water when", "kinds": ["planning"], "strands": []}]}""");
        assertThat(choice.reason()).isNull();
        assertThat(choice.written().choices()).hasSize(2);
    }

    @Test
    void eachRefusalSaysWhy() {
        assertThat(check("not json").reason()).isEqualTo("the reply is not JSON");
        assertThat(check("{\"form\": \"essay\", \"text\": \"Write about your dreams\"}").reason())
                .isEqualTo("the form is \"essay\" (activity or choice)");
        assertThat(check("""
                {"form": "activity", "text": "Help a nurse on the ward at night", "kinds": ["caring"], "strands": [], "choices": []}""")
                .reason()).isEqualTo("the question names the career title \"nurse\"");
        assertThat(check("""
                {"form": "activity", "text": "Would you like to build a small app for your church?", "kinds": ["computers"],
                 "strands": [], "choices": []}""").reason()).isEqualTo("an activity is written as a task to do, not as a question");
        assertThat(check("""
                {"form": "activity", "text": "Look after people at a county clinic", "kinds": ["care"], "strands": [], "choices": []}""")
                .reason()).isEqualTo("the activity names kinds that do not exist [care]");
        assertThat(check("""
                {"form": "activity", "text": "Spend 3 days at a county clinic", "kinds": ["caring"], "strands": [], "choices": []}""")
                .reason()).isEqualTo("the question has a digit");
        assertThat(check("""
                {"form": "choice", "text": "A free afternoon on campus. Which would you rather do?", "kinds": [], "strands": [],
                 "choices": [{"text": "Look after people", "kinds": ["caring"], "strands": []},
                 {"text": "Comfort a patient", "kinds": ["caring"], "strands": []}]}""").reason())
                .isEqualTo("choice 2 has the same kinds as another [caring]");
    }

    @Test
    void aQuestionAlreadyAskedWordForWordOrNearlyIsARepeat() {
        assertThat(QuestionWriter.repeats("Survey a plot of land in a rural county before a road is built", ASKED)).isEqualTo(ASKED.get(1));
        // nearly the same: most of its words are the earlier question's
        assertThat(QuestionWriter.repeats("Survey a plot of rural land in the county before the road is built there", ASKED))
                .isEqualTo(ASKED.get(1));
        assertThat(QuestionWriter.repeats("Spend a week helping a county clinic move its records onto tablets", ASKED)).isNull();
        assertThat(check("""
                {"form": "activity", "text": "Survey a plot of land in a rural county before a road is built", "kinds": ["outdoors"],
                 "strands": [], "choices": []}""").reason()).startsWith("the question repeats one already asked");
    }

    @Test
    void theSecondTryIsToldWhyAndAReplyIsLoggedOnOneLine() {
        assertThat(QuestionWriter.retry("the question repeats one already asked"))
                .startsWith("That question could not be used: the question repeats one already asked. Write a different one");
        assertThat(QuestionWriter.forLog("{\n  \"text\": \"a\"\n}")).isEqualTo("{ \"text\": \"a\" }");
        assertThat(QuestionWriter.forLog(null)).isEqualTo("(none)");
    }
}
