package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * A career outside the catalogue as a target (Decision 149), end to end, with the real filter chain and PostgreSQL and the model and
 * the embeddings stood in for: "Something else" writes a profile once and the second request, by anyone, reads the cache; a title that
 * is not a career is refused in a sentence and nothing is kept; the profile's prompt carries the title, the entry text and catalogue
 * careers' data and nothing of the student's; a coaching run from a direction takes its requirements from the profile; a practice
 * session from a direction takes its formats from the field of its nearest careers, and one with no field is refused; a CV version
 * aimed at a direction feeds the profile statement's suggestion; another student reaches none of a student's runs, sessions or
 * versions, while profiles are shared and carry nothing personal.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, DirectionTargetsIntegrationTest.Stubs.class})
class DirectionTargetsIntegrationTest {

    static class StubEmbeddings implements EmbeddingClient {
        int dimensions;

        @Override
        public List<float[]> embed(List<String> texts) {
            return texts.stream().map(t -> {
                float[] v = new float[dimensions];
                v[0] = 1f;
                return v;
            }).toList();
        }
    }

    /** Answers each step by its purpose and keeps every prompt with its purpose. */
    static class StubModel implements CoachingModel {
        final List<String> prompts = Collections.synchronizedList(new ArrayList<>());
        final List<String> purposes = Collections.synchronizedList(new ArrayList<>());
        volatile Map<String, Function<String, String>> replies = Map.of();

        @Override
        public String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            String prompt = messages.get(messages.size() - 1).content();
            prompts.add(purpose + "\n" + messages.get(0).content() + "\n" + prompt);
            purposes.add(purpose);
            Function<String, String> reply = replies.get(purpose);
            return reply == null ? "{}" : reply.apply(prompt);
        }

        String promptOf(String purpose) {
            return prompts.stream().filter(p -> p.startsWith(purpose + "\n")).findFirst().orElseThrow();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        @Bean
        @Primary
        StubEmbeddings stubEmbeddings() {
            return new StubEmbeddings();
        }

        @Bean
        @Primary
        StubModel stubCoachingModel() {
            return new StubModel();
        }
    }

    static final List<String> SKILLS = List.of("Assessing data risks", "Writing data policies", "Explaining trade-offs",
            "Reviewing algorithms for bias", "Facilitating workshops");
    static final List<String> KNOWLEDGE = List.of("Data protection law", "Ethics", "Machine learning basics");
    static final List<String> TOOLS = List.of("Impact assessment templates", "Data catalogue software", "Notebook environments");
    static final List<String> ACTIVITIES = List.of("Review a new data project", "Advise product teams", "Draft guidance for staff",
            "Audit a model's outputs");

    private static final String PROFILE = """
            {"is_career": true, "description": "They review how organisations collect and use data. They work in firms and agencies.",
             "skills": ["Assessing data risks", "Writing data policies", "Explaining trade-offs", "Reviewing algorithms for bias",
                        "Facilitating workshops"],
             "knowledge": ["Data protection law", "Ethics", "Machine learning basics"],
             "tools": ["Impact assessment templates", "Data catalogue software", "Notebook environments"],
             "activities": ["Review a new data project", "Advise product teams", "Draft guidance for staff", "Audit a model's outputs"]}""";

    private static final String NOT_A_CAREER = """
            {"is_career": false, "description": "", "skills": [], "knowledge": [], "tools": [], "activities": []}""";

    private static final String BLUEPRINT = """
            {"questions": [
              {"format": "competency", "requirement": "R2", "question": "Tell me about a time you explained a hard trade-off to a team."},
              {"format": "motivation", "requirement": "R1", "question": "What draws you to reviewing how data is used?"},
              {"format": "technical", "requirement": "R1", "question": "Walk me through how you would assess the risks of a new dataset."},
              {"format": "competency", "requirement": "R4", "question": "Tell me about a time you found a flaw in someone's analysis."},
              {"format": "situational", "requirement": "R2", "question": "A team wants to launch before your review is done. What do you do?"}]}""";

    private static String points(String prompt) {
        StringBuilder out = new StringBuilder("{\"questions\": [");
        for (int i = 1; i <= 5; i++) {
            out.append(i == 1 ? "" : ", ").append("{\"question\": \"Q").append(i).append("\", \"points\": [")
                    .append("{\"point\": \"Names what they did themselves\", \"sources\": [\"K1\"]}, ")
                    .append("{\"point\": \"Says what they learned from it\", \"sources\": [\"C\"]}, ")
                    .append("{\"point\": \"Gives the result of the work\", \"sources\": [\"C\"]}]}");
        }
        return out.append("]}").toString();
    }

    static Map<String, Function<String, String>> replies() {
        return Map.of(
                "direction_profile", prompt -> prompt.contains("Banana smoothie") ? NOT_A_CAREER : PROFILE,
                "interview_blueprint", prompt -> BLUEPRINT,
                "interview_points", DirectionTargetsIntegrationTest::points,
                "coaching_strong_cv", prompt -> "{\"points\": [{\"point\": \"Show a data review you led, and what changed.\", "
                        + "\"sources\": [1]}]}",
                "record_rewrite", prompt -> "{\"rewrite\": \"Statistics graduate focused on fair data use who reviews data "
                        + "projects.\", \"why\": \"It speaks to the career.\"}");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private CareersImporter careers;
    @Autowired
    private RetrievalRules rules;
    @Autowired
    private StubEmbeddings embeddings;
    @Autowired
    private StubModel model;
    @Autowired
    private StudentProfileRepository profiles;

    private String amara;
    private String bola;
    private long amaraId;
    private String c001Title;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE direction_profiles RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        careers.importCopy();
        embeddings.dimensions = rules.dimensions();
        model.prompts.clear();
        model.purposes.clear();
        model.replies = replies();
        plant("cv-content#what-a-cv-is-for#0", "cv-content");
        plant("cv-tailoring#tailoring#0", "cv-tailoring");
        plant("star-method#how-to-use-it#0", "star-method");
        plant("profile-c001#what-this-career-is#0", "profile-c001");
        c001Title = jdbc.queryForObject("SELECT title FROM career_records WHERE career_id = 'C001'", String.class);
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
        // what the profile prompt must never carry: amara's programme, a course, a skill, a record entry, and a direction's "why"
        StudentProfile p = new StudentProfile(amaraId);
        p.replaceWith(List.of(), new CourseHistory("BSc Zebra Studies", List.of("Zebra Lattice Theory")), List.of());
        profiles.save(p);
        jdbc.update("INSERT INTO record_entries (user_id, kind, title, lines, source, created_at, updated_at) VALUES (?, 'skill', "
                + "'Quokka Modelling', '[]'::jsonb, 'form', now(), now())", amaraId);
        jdbc.update("INSERT INTO recommendation_directions (user_id, data_key, directions, created_at) VALUES (?, 'k', ?, now())",
                amaraId, "[{\"title\": \"Data ethics specialist\", \"why\": \"WHY-SECRET: you love Zebra Lattice Theory.\", "
                        + "\"howPeopleEnter\": \"People usually come to it from law or data science.\", \"nearest\": "
                        + "[{\"careerId\": \"C001\", \"title\": " + quote(c001Title) + "}]}]");
    }

    // ---- profiles ----------------------------------------------------------------------------------------------------------

    @Test
    void somethingElseWritesAProfileOnceAndTheSecondRequestByAnyoneReadsTheCache() throws Exception {
        String first = profile(amara, "Climate risk analyst").andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Climate risk analyst"))
                .andExpect(jsonPath("$.kind").value("direction"))
                .andExpect(jsonPath("$.notice").value("A direction written by the model, not checked by us."))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(first, "$.id")).longValue();
        assertThat(JsonPath.<String>read(first, "$.target")).isEqualTo("direction:" + id);
        assertThat(JsonPath.<List<String>>read(first, "$.skills")).containsExactlyElementsOf(SKILLS);

        // the same title in other words, by the other student: no second call
        profile(bola, "climate-risk  ANALYST").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        assertThat(model.purposes.stream().filter("direction_profile"::equals)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM direction_profiles", Integer.class)).isEqualTo(1);
        // the nearest careers were chosen by rule (the knowledge base's career profiles), and the field with them
        assertThat(jdbc.queryForObject("SELECT CAST(nearest AS text) FROM direction_profiles", String.class)).contains("C001");
    }

    @Test
    void aTitleThatIsNotACareerIsRefusedInASentenceAndNothingIsKept() throws Exception {
        profile(amara, "Banana smoothie").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("does not read as a career")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM direction_profiles", Integer.class)).isZero();

        // a figure, or a catalogue career, is refused before any call
        int calls = model.purposes.size();
        profile(amara, "AI engineer 2026").andExpect(status().isUnprocessableContent());
        profile(amara, c001Title.toUpperCase()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("is in our catalogue")));
        assertThat(model.purposes).hasSize(calls);
    }

    @Test
    void theProfilePromptCarriesTheTitleTheEntryTextAndCatalogueDataAndNothingOfTheStudents() throws Exception {
        profile(amara, "Data ethics specialist").andExpect(status().isOk());
        String prompt = model.promptOf("direction_profile");
        assertThat(prompt).contains("Data ethics specialist", "People usually come to it from law or data science.",
                "Example 1: " + c001Title);
        assertThat(prompt).doesNotContain("amara", "strathmore", "Zebra", "Quokka", "WHY-SECRET", "BSc");
        // a current direction's nearest careers are its own, chosen by rule when it was written
        assertThat(jdbc.queryForObject("SELECT CAST(nearest AS text) FROM direction_profiles", String.class)).isEqualTo("[\"C001\"]");
    }

    @Test
    void profilesAreSharedAndCarryNothingPersonal() throws Exception {
        long id = profileId(amara, "Data ethics specialist");
        String read = mvc.perform(get("/api/directions/profiles/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(read, "$").keySet()).containsExactlyInAnyOrder("id", "target", "kind", "title",
                "description", "skills", "knowledge", "tools", "activities", "field", "notice");
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'direction_profiles'",
                String.class)).doesNotContain("user_id");
        mvc.perform(get("/api/directions/profiles/999999").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/directions/profiles").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Nurse\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void thePickersYourDirectionsReadsTheKeptDirectionsWithoutWritingAny() throws Exception {
        mvc.perform(get("/api/recommendations/directions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.directions[0].title").value("Data ethics specialist"));
        mvc.perform(get("/api/recommendations/directions").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isOk()).andExpect(jsonPath("$.directions").isEmpty());
        assertThat(model.purposes).isEmpty();
    }

    // ---- coaching ----------------------------------------------------------------------------------------------------------

    @Test
    void aCoachingRunFromADirectionTakesItsRequirementsFromTheProfileAndSaysTheModelWroteThem() throws Exception {
        long id = profileId(amara, "Data ethics specialist");
        String started = mvc.perform(post("/api/cv-coaching?careerId=direction:" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(CvFixtures.textPdf(CvFixtures.CV_LINES)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        long run = ((Number) JsonPath.read(started, "$.coachingRunId")).longValue();
        awaitFinished(run);

        String body = mvc.perform(get("/api/cv-coaching/" + run).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.career.kind").value("direction"))
                .andExpect(jsonPath("$.career.title").value("Data ethics specialist"))
                .andExpect(jsonPath("$.career.target").value("direction:" + id))
                .andExpect(jsonPath("$.parts.requirements.from").value("direction")).andReturn().getResponse().getContentAsString();
        // Decision 158, B1: a career alone is listed by what the work is: skills, then its activities and its knowledge, and no tools
        List<String> expected = new ArrayList<>(SKILLS);
        expected.addAll(ACTIVITIES);
        expected.addAll(KNOWLEDGE);
        assertThat(JsonPath.<List<String>>read(body, "$.parts.requirements.items[*].text")).containsExactlyElementsOf(expected);
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.career").get("careerId")).isNull();
        // the strong-CV step was told the profile is the model's, not checked data
        assertThat(model.promptOf("coaching_strong_cv")).contains("Title: Data ethics specialist\n(Outside the platform's catalogue");
        // the list carries the kind too, and the run is amara's alone
        mvc.perform(get("/api/cv-coaching").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$[0].career.kind").value("direction"));
        mvc.perform(get("/api/cv-coaching/" + run).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT target_kind FROM coaching_runs WHERE coaching_run_id = ?", String.class, run))
                .isEqualTo("direction");
    }

    @Test
    void aBareCareerIdStillCoachesAgainstACatalogueCareer() throws Exception {
        String started = mvc.perform(post("/api/cv-coaching?careerId=C001").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(CvFixtures.textPdf(CvFixtures.CV_LINES)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        long run = ((Number) JsonPath.read(started, "$.coachingRunId")).longValue();
        awaitFinished(run);
        mvc.perform(get("/api/cv-coaching/" + run).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.career.kind").value("career")).andExpect(jsonPath("$.career.careerId").value("C001"))
                .andExpect(jsonPath("$.career.target").value("career:C001"))
                .andExpect(jsonPath("$.parts.requirements.from").value("career"));
        mvc.perform(post("/api/cv-coaching?careerId=direction:999").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(CvFixtures.textPdf(CvFixtures.CV_LINES)))
                .andExpect(status().is4xxClientError());
    }

    // ---- interview practice ------------------------------------------------------------------------------------------------

    @Test
    void aPracticeSessionFromADirectionTakesItsFormatsFromTheFieldOfItsNearestCareers() throws Exception {
        long id = profileId(amara, "Data ethics specialist");
        long session = startReady(amara, "{\"careerId\": \"direction:" + id + "\"}");
        String code = jdbc.queryForObject("SELECT kesco_code FROM career_records WHERE career_id = 'C001'", String.class);
        assertThat(jdbc.queryForObject("SELECT plan->'field'->>'code' FROM interview_sessions WHERE interview_session_id = ?",
                String.class, session)).isEqualTo(code.substring(0, 2));
        assertThat(jdbc.queryForObject("SELECT plan->>'from' FROM interview_sessions WHERE interview_session_id = ?", String.class,
                session)).isEqualTo("direction");
        assertThat(jdbc.queryForObject("SELECT CAST(plan->'sources' AS text) FROM interview_sessions WHERE interview_session_id = ?",
                String.class, session)).contains("Data ethics specialist: a direction written by the model, not checked by us");
        assertThat(model.promptOf("interview_blueprint")).contains("Title: Data ethics specialist\n(Outside the platform's catalogue");

        String view = mvc.perform(get("/api/interviews/" + session).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.career.kind").value("direction"))
                .andExpect(jsonPath("$.career.title").value("Data ethics specialist")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(view, "$.career").get("careerId")).isNull();
        mvc.perform(get("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.sessions[0].career.kind").value("direction"));
        mvc.perform(get("/api/interviews/" + session).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isNotFound());
    }

    @Test
    void aDirectionWithNoFieldIsRefusedPlainlyAndAJobDescriptionAloneIsNoTarget() throws Exception {
        long id = jdbc.queryForObject("INSERT INTO direction_profiles (title_key, title, description, skills, knowledge, tools, "
                + "activities, nearest, prompt_version, created_at) VALUES ('lonely role', 'Lonely role', 'A role.', '[\"a\"]', '[\"b\"]', "
                + "'[\"c\"]', '[\"d\"]', '[]', '1', now()) RETURNING direction_profile_id", Long.class);
        start(amara, "{\"careerId\": \"direction:" + id + "\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("not close enough")));
        start(amara, "{\"careerId\": \"job:1\"}").andExpect(status().isUnprocessableContent());
        start(amara, "{\"careerId\": \"nonsense:1\"}").andExpect(status().isUnprocessableContent());
    }

    // ---- CV versions -------------------------------------------------------------------------------------------------------

    @Test
    void aCvVersionAimedAtADirectionFeedsTheProfileStatementsSuggestion() throws Exception {
        long id = profileId(amara, "Data ethics specialist");
        long entry = jdbc.queryForObject("INSERT INTO record_entries (user_id, kind, title, lines, source, status, created_at, "
                + "updated_at) VALUES (?, 'project', 'Survey tool', '[\"Built a survey tool for the class\"]'::jsonb, 'form', 'built', now(), now()) "
                + "RETURNING record_entry_id", Long.class, amaraId);
        String made = mvc.perform(post("/api/cv-versions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"CV for data ethics\", \"target\": \"direction:" + id
                        + "\", \"profile\": \"Statistics graduate who cares about fairness.\", \"entries\": [" + entry + "]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.target").value("direction:" + id))
                .andExpect(jsonPath("$.targetKind").value("direction"))
                .andExpect(jsonPath("$.targetTitle").value("Data ethics specialist")).andReturn().getResponse().getContentAsString();
        long version = ((Number) JsonPath.read(made, "$.id")).longValue();

        // an update written before targets (no target in it) keeps the version's target
        mvc.perform(put("/api/cv-versions/" + version).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"CV for data ethics, again\", \"profile\": "
                        + "\"Statistics graduate who cares about fairness.\", \"entries\": [" + entry + "], \"wording\": {}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.target").value("direction:" + id));

        mvc.perform(post("/api/cv-versions/" + version + "/rewrite").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"entryId\": null}")).andExpect(status().isOk());
        assertThat(model.promptOf("record_rewrite")).contains("[target]", "The career this CV is aimed at: Data ethics specialist",
                "written by a language model", "Assessing data risks");

        // another student cannot read it; a job description or a made-up profile is not a target
        mvc.perform(get("/api/cv-versions/" + version).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/cv-versions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"x\", \"target\": \"job:1\", \"entries\": []}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/cv-versions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"x\", \"target\": \"direction:999\", \"entries\": []}"))
                .andExpect(status().isBadRequest());
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------------

    private ResultActions profile(String token, String title) throws Exception {
        return mvc.perform(post("/api/directions/profiles").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\": " + quote(title) + "}"));
    }

    private long profileId(String token, String title) throws Exception {
        String body = profile(token, title).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions start(String token, String body) throws Exception {
        return mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long startReady(String token, String body) throws Exception {
        String started = start(token, body).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        long session = ((Number) JsonPath.read(started, "$.interviewSessionId")).longValue();
        for (int i = 0; i < 200; i++) {
            String state = jdbc.queryForObject("SELECT status FROM interview_sessions WHERE interview_session_id = ?", String.class,
                    session);
            if (!"PREPARING".equals(state)) {
                assertThat(state).isEqualTo("READY");
                return session;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the session was not prepared");
    }

    private void awaitFinished(long run) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            String state = jdbc.queryForObject("SELECT status FROM coaching_runs WHERE coaching_run_id = ?", String.class, run);
            if (!"RUNNING".equals(state)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the run did not finish");
    }

    private void plant(String key, String documentId) {
        float[] v = new float[rules.dimensions()];
        v[0] = 1f;
        jdbc.update("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                + "VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS vector))", key, documentId, "text of " + key,
                "{\"document_title\": \"" + documentId + "\"}", KnowledgeBaseImporter.vectorLiteral(v));
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private String studentToken(String email) throws Exception {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"student-password\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
