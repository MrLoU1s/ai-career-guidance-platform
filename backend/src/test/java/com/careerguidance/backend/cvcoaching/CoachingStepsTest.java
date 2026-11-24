package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationGuard;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Career;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Requirement;
import com.careerguidance.backend.cvcoaching.CoachingSteps.Student;
import com.careerguidance.backend.knowledge.RetrievalService;

import tools.jackson.databind.json.JsonMapper;

/**
 * The project step's and the rewrite step's plain-text rules (Decisions 100(d), (e) and 106), on the cases the real-model pass of
 * Sprint 7A found: the item ids the model sees never reach the student, a project names what it builds on, and a rewrite's
 * additions are listed as written and only when they are new.
 */
class CoachingStepsTest {

    private static final List<String[]> ITEMS = List.of(new String[] {"programme", "BSc Statistics"},
            new String[] {"module", "Regression analysis"}, new String[] {"module", "Survey sampling"});

    @Test
    void theItemIdsTheModelSeesAreTakenOutOfTheLinkSentence() {
        assertThat(CoachingSteps.withoutIds("It applies the regression analysis from S2 to real county spending data.", ITEMS))
                .isEqualTo("It applies the regression analysis to real county spending data.");
        assertThat(CoachingSteps.withoutIds("It builds on the Public finance module (S2) by turning its concepts into a brief.", ITEMS))
                .isEqualTo("It builds on the Public finance module by turning its concepts into a brief.");
        assertThat(CoachingSteps.withoutIds("S3 is where it starts: a proper sample.", ITEMS))
                .isEqualTo("Survey sampling is where it starts: a proper sample.");
        assertThat(CoachingSteps.withoutIds("It uses SQL and the S-curve of spending.", ITEMS)).isEqualTo("It uses SQL and the S-curve of spending.");
    }

    @Test
    void aProjectNamesWhatItBuildsOnByAnOwnWordOrAShortName() {
        assertThat(CoachingSteps.names("Regression analysis", "It applies regression to county spending.")).isTrue();
        assertThat(CoachingSteps.names("Survey sampling", "A sampled questionnaire of county officers.")).isTrue();
        assertThat(CoachingSteps.names("R", "Built in R with tidy data.")).isTrue();
        assertThat(CoachingSteps.names("BSc Statistics", "A good project for any student who wants one.")).isFalse();
        assertThat(CoachingSteps.names("Third-year student with data experience", "Students with data experience build this.")).isFalse();
    }

    @Test
    void aRewritesAdditionsAreListedAsWrittenAndOnlyWhenNew() {
        String original = "- Taught basic computer skills to secondary school students on Saturdays using QR codes";
        // the pass's false additions: a plural, a hyphen, and a term inside a longer word
        assertThat(CoachingSteps.asWritten(List.of("saturday", "qr-code"), "Taught students in weekly Saturday sessions with QR-code sign-in",
                original)).isEmpty();
        assertThat(CoachingSteps.asWritten(List.of("postgresql", "sql"), "Built it on PostgreSQL.", "Built a web app.")).containsExactly("PostgreSQL");
        // a real addition, as the rewrite writes it
        assertThat(CoachingSteps.asWritten(List.of("40%", "safaricom"), "Cut errors by 40% at Safaricom.", "Helped with reports."))
                .containsExactly("40%", "Safaricom");
    }

    // ---- Decision 158, A1: projects that are safe outside software ---------------------------------------------------------------

    private static final Path DATASETS = Path.of("../datasets");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A model that answers every call with the one reply, and keeps what it was asked. */
    private static final class Canned implements CoachingModel {
        final List<String> prompts = new ArrayList<>();
        private final String reply;

        Canned(String reply) {
            this.reply = reply;
        }

        @Override
        public String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            prompts.add(messages.get(messages.size() - 1).content());
            return reply;
        }
    }

    private static CoachingSteps stepsAnswering(Canned model) {
        CoachingProperties properties = new CoachingProperties(DataSize.ofMegabytes(5), 8, 20, 3000, 30, 20000, 15, 3, 4, 5, 4000,
                List.of("cv-content", "cv-structure"), Duration.ofMinutes(10));
        return new CoachingSteps(model, new GenerationGuard(2, 2), null, mock(RetrievalService.class),
                CoachingVocabulary.load(DATASETS, JSON), OpenDataCatalogue.load(DATASETS, JSON), properties);
    }

    private static String project(String requirement, String build) {
        return """
                {"requirement": "%s", "builds_on": "S1", "link": "It grows from your BSc Nursing programme and what it taught you.",
                 "title": "A reflective account of a clinical skill", "build": "%s", "proves": "It shows the skill in use.",
                 "stack": [], "weeks": 4, "milestones": ["Choose the skill", "Write it up", "Have it signed"],
                 "show": "A reflective account signed by your supervisor.", "cv_line": "Wrote a reflective account of a clinical skill.",
                 "data": "none"}""".formatted(requirement, build);
    }

    private static final Student NURSING_STUDENT = new Student("BSc Nursing", List.of(), List.of(), List.of());
    private static final Requirement LICENCE = new Requirement("R1", "Registration with the Nursing Council of Kenya", "licence",
            "required", "x");
    private static final Requirement SKILL = new Requirement("R2", "Patient assessment", "skill", "required", null);
    private static final Requirement QUALIFICATION = new Requirement("R3", "A bachelor's degree in nursing", "qualification", "required",
            "x");

    @Test
    void aQualificationOrLicenceGapGetsNoProjectAndIsNotEvenPutToTheModel() {
        Canned model = new Canned("{\"projects\": [" + project("R1", "Write a reflective account of how a nurse is registered with the "
                + "council, step by step, for the student.") + "]}");

        List<Map<String, Object>> found = stepsAnswering(model).projects(7L, List.of(LICENCE, QUALIFICATION), null, NURSING_STUDENT);

        assertThat(found).isEmpty();
        assertThat(model.prompts).as("nothing but qualification and licence gaps: no model call at all").isEmpty();
    }

    @Test
    void aGapThatIsNotAQualificationStillGetsItsProjectAndTheLicenceIsLeftOutOfWhatTheModelSees() {
        Canned model = new Canned("{\"projects\": [" + project("R2", "Write a reflective account of assessing a patient in a "
                + "practice scenario, with your supervisor's signature on the log.") + ", " + project("R1", "Write a reflective account "
                + "of registration with the Nursing Council of Kenya, as if it were done.") + "]}");

        List<Map<String, Object>> found = stepsAnswering(model).projects(7L, List.of(LICENCE, SKILL, QUALIFICATION), null,
                NURSING_STUDENT);

        assertThat(found).hasSize(1);
        assertThat(found.get(0)).containsEntry("requirement", "R2");
        assertThat(model.prompts).singleElement().satisfies(prompt -> assertThat(prompt).contains("R2: Patient assessment")
                .doesNotContain("Nursing Council").doesNotContain("bachelor"));
    }

    @Test
    void aProjectThatUsesPatientObservationsFromPlacementNotesIsDroppedAndAllDroppedIsAnEmptyListNotAFailure() {
        Canned model = new Canned("{\"projects\": [" + project("R2", "Collect patient observations from placement notes and publish "
                + "them in a public repository with a README for other students.") + "]}");

        List<Map<String, Object>> found = stepsAnswering(model).projects(7L, List.of(SKILL), null, NURSING_STUDENT);

        assertThat(found).isEmpty();
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void theCodeFilterCatchesEachShapeInTheWordListInAnyCase() {
        for (String text : List.of("Use patient records to draw a chart", "Analyse CLIENT DATA from the clinic", "share patients' observations",
                "a client's notes", "Put the case notes online", "Placement notes from week three", "attachment records of the firm",
                "Anonymise the Medical Records", "using health records", "Interview real patients", "Analyse the pupils' marks",
                "Chart pupil records", "Use data from your placement", "notes taken from the placement are kept", "Study observations of patients")) {
            assertThat(CoachingSteps.usesPrivateRecords(text)).as(text).isTrue();
        }
        for (String text : List.of("A reflective account of one clinical skill", "A lesson plan for a mathematics class",
                "Survey public hospital data from the Ministry of Health", "A poster on hand washing for the community",
                "Walk a patient through discharge advice in a role play", "Record your own reflections each week")) {
            assertThat(CoachingSteps.usesPrivateRecords(text)).as(text).isFalse();
        }
    }

    @Test
    void aProjectThatNamesADroppedRequirementIsDropped() {
        List<Requirement> notFor = List.of(LICENCE, QUALIFICATION);

        assertThat(CoachingSteps.usesRecordsOrStandsForAQualification("A log of how to get your Nursing Council of Kenya registration",
                notFor)).isTrue();
        assertThat(CoachingSteps.usesRecordsOrStandsForAQualification("A plan for a bachelor's degree in nursing", notFor)).isTrue();
        assertThat(CoachingSteps.usesRecordsOrStandsForAQualification("A reflective account of assessing a patient", notFor)).isFalse();
    }

    // ---- Decision 158, B1: a career alone, from what the work is ---------------------------------------------------------------

    private static final Career ACCOUNTANT = new Career("C002", "Accountant", List.of("Mathematics", "Critical Thinking", "Active Listening"),
            List.of("Economics and Accounting", "Mathematics", "Clerical", "Customer and Personal Service", "English Language"),
            List.of("Oracle PeopleSoft", "Microsoft Visual Basic", "Intuit QuickBooks"),
            List.of("Analyzing Data or Information", "Getting Information", "Documenting/Recording Information",
                    "Processing Information", "Interacting With Computers", "Making Decisions and Solving Problems"),
            false, "Tertiary training in accounting, commerce or economics; degrees are placed via KUCCPS (2025/2026 eligibility: KCSE mean "
                    + "grade C+ or above). CPA(K): KASNEB sets the curriculum and examinations, and completing the course is required for "
                    + "ICPAK registration. Confirm with KUCCPS and ICPAK.");

    @Test
    void anAccountantAloneIsListedByItsWorkWithNoDuplicateAndNoToolAndTheRouteAsOneQualification() {
        List<Requirement> found = CoachingSteps.requirementsFromCareerWork(ACCOUNTANT);

        assertThat(found).extracting(Requirement::text).doesNotHaveDuplicates()
                .doesNotContain("Oracle PeopleSoft", "Microsoft Visual Basic", "Intuit QuickBooks")
                .contains("Analyzing Data or Information", "Getting Information");
        assertThat(found).extracting(Requirement::text).filteredOn(t -> t.equalsIgnoreCase("Mathematics")).hasSize(1);
        assertThat(found).filteredOn(r -> r.kind().equals("tool")).isEmpty();
        assertThat(found).filteredOn(r -> r.kind().equals("experience")).hasSize(CoachingSteps.CAREER_ACTIVITIES);
        assertThat(found).filteredOn(r -> r.kind().equals("knowledge")).hasSizeLessThanOrEqualTo(CoachingSteps.CAREER_KNOWLEDGE);
        assertThat(found).filteredOn(r -> r.kind().equals("qualification")).singleElement().satisfies(r -> {
            assertThat(r.text()).contains("CPA(K)").contains("ICPAK registration").doesNotContain("Confirm with");
            assertThat(CoachingSteps.noProjectFor(r)).isTrue();
        });
        assertThat(found).extracting(Requirement::id).containsExactlyElementsOf(
                java.util.stream.IntStream.rangeClosed(1, found.size()).mapToObj(i -> "R" + i).toList());
    }

    @Test
    void aNurseAloneGetsItsActivitiesItsKnowledgeNoEpicOrMeditechAndTheNursingCouncilRoute() {
        Career nurse = new Career("C003", "Nurse", List.of("Service Orientation", "Active Listening"),
                List.of("Medicine and Dentistry", "Psychology", "Customer and Personal Service", "medicine and dentistry"),
                List.of("Epic Systems", "MEDITECH Magic"), List.of("Assisting and Caring for Others", "Getting Information"),
                false, "Tertiary nursing training; degrees are placed via KUCCPS (2025/2026 eligibility: KCSE mean grade C+ or above). "
                        + "Practising requires registration and licensing by the Nursing Council of Kenya, after its licensure exam and, "
                        + "for a basic BScN, a one-year internship. Confirm with the Council and KUCCPS.");

        List<Requirement> found = CoachingSteps.requirementsFromCareerWork(nurse);

        assertThat(found).extracting(Requirement::text).doesNotContain("Epic Systems", "MEDITECH Magic").contains("Assisting and Caring for Others");
        assertThat(found).filteredOn(r -> r.kind().equals("knowledge")).extracting(Requirement::text)
                .containsExactly("Medicine and Dentistry", "Psychology", "Customer and Personal Service");
        assertThat(found).filteredOn(r -> r.kind().equals("qualification")).singleElement()
                .satisfies(r -> assertThat(r.text()).contains("Nursing Council of Kenya").doesNotContain("Confirm with"));
    }

    @Test
    void aKnowledgeAreaAnActivityAlreadySaysAndACareerWithNoRouteAreLeftOut() {
        Career career = new Career("C900", "Planner", List.of("Planning"), List.of("Planning", "Administration"), List.of("Some Tool"),
                List.of("Administration", "Scheduling Work"), false, null);

        List<Requirement> found = CoachingSteps.requirementsFromCareerWork(career);

        assertThat(found).extracting(Requirement::text).containsExactly("Planning", "Administration", "Scheduling Work");
        assertThat(found).filteredOn(r -> r.kind().equals("qualification")).isEmpty();
        assertThat(CoachingSteps.entryRoute("  ")).isNull();
        assertThat(CoachingSteps.entryRoute(null)).isNull();
    }
}
