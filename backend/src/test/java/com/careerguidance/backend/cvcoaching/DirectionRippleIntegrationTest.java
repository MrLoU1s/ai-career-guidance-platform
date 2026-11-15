package com.careerguidance.backend.cvcoaching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;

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
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.profile.CourseHistory;
import com.careerguidance.backend.profile.StudentProfile;
import com.careerguidance.backend.profile.StudentProfileRepository;
import com.careerguidance.backend.recommendation.RecommendationModel;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The ripple of careers beyond the catalogue (Decision 150), end to end, with the real filter chain and PostgreSQL and the models and the
 * embeddings stood in for: every act on a direction (a typed "Something else" title, a coaching run, a practice session, a CV version)
 * adds one to the gap log under {@code DIRECTION} with the title and no student; a mark on a direction is kept in the student's memory by
 * title, leaves the list at once and reaches the next prompt as avoided, with what the student acted on beside it, and a reply that
 * writes the avoided title anyway never reaches the screen; interview progress names the directions a requirement was practised for.
 * Deletion and purge are proved in {@code AdminPersonalDataIntegrationTest}, which holds a direction's run, session, version and mark for
 * each student and checks the shared profile and the gap log are left as they were.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, DirectionTargetsIntegrationTest.Stubs.class,
        DirectionRippleIntegrationTest.Stubs.class})
class DirectionRippleIntegrationTest {

    /** Answers the directions step from a queue and keeps every prompt it was sent. */
    static class StubDirections implements RecommendationModel {
        final List<String> prompts = Collections.synchronizedList(new ArrayList<>());
        final Deque<String> replies = new ArrayDeque<>();

        @Override
        public String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            prompts.add(messages.get(messages.size() - 1).content());
            return replies.isEmpty() ? "{}" : replies.removeFirst();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        @Bean
        @Primary
        StubDirections stubRecommendationModel() {
            return new StubDirections();
        }
    }

    private static final String FIVE = """
            {"directions": [
              {"title": "Data ethics specialist", "why": "It joins what you build with what you care about.", "how_people_enter": "Often from law.", "nearest_in_catalogue": []},
              {"title": "Climate risk analyst", "why": "You like data and the outdoors.", "how_people_enter": "Often from statistics.", "nearest_in_catalogue": []},
              {"title": "Policy analyst", "why": "You write clearly and care about fairness.", "how_people_enter": "Often from social science.", "nearest_in_catalogue": []},
              {"title": "Sustainability reporting lead", "why": "You like structure and the outdoors.", "how_people_enter": "Often from accounting.", "nearest_in_catalogue": []},
              {"title": "Product safety reviewer", "why": "You notice what could go wrong.", "how_people_enter": "Often from engineering.", "nearest_in_catalogue": []}]}""";

    private static final String KEPT = "[{\"title\": \"Data ethics specialist\", \"why\": \"Why.\", \"howPeopleEnter\": \"Often from law.\", "
            + "\"nearest\": [{\"careerId\": \"C001\", \"title\": %s}]}, {\"title\": \"Policy analyst\", \"why\": \"Why.\", "
            + "\"howPeopleEnter\": \"How.\", \"nearest\": []}, {\"title\": \"Climate risk analyst\", \"why\": \"Why.\", "
            + "\"howPeopleEnter\": \"How.\", \"nearest\": []}]";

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
    private DirectionTargetsIntegrationTest.StubEmbeddings embeddings;
    @Autowired
    private DirectionTargetsIntegrationTest.StubModel model;
    @Autowired
    private StubDirections directionsModel;
    @Autowired
    private StudentProfileRepository profiles;

    private String amara;
    private String bola;
    private long amaraId;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE direction_profiles, gap_log RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        careers.importCopy();
        embeddings.dimensions = rules.dimensions();
        model.prompts.clear();
        model.purposes.clear();
        model.replies = DirectionTargetsIntegrationTest.replies();
        directionsModel.prompts.clear();
        directionsModel.replies.clear();
        plant("cv-content#what-a-cv-is-for#0", "cv-content");
        plant("cv-tailoring#tailoring#0", "cv-tailoring");
        plant("star-method#how-to-use-it#0", "star-method");
        plant("profile-c001#what-this-career-is#0", "profile-c001");
        String c001Title = jdbc.queryForObject("SELECT title FROM career_records WHERE career_id = 'C001'", String.class);
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
        StudentProfile p = new StudentProfile(amaraId);
        p.replaceWith(List.of(), new CourseHistory("BSc Zebra Studies", List.of("Zebra Lattice Theory")), List.of());
        profiles.save(p);
        jdbc.update("INSERT INTO recommendation_directions (user_id, data_key, directions, created_at) VALUES (?, 'k', ?, now())",
                amaraId, KEPT.formatted(quote(c001Title)));
    }

    // ---- the gap log -------------------------------------------------------------------------------------------------------

    @Test
    void everyActOnADirectionAddsOneToTheGapLogWithTheTitleAndNoStudent() throws Exception {
        String version = jdbc.queryForObject("SELECT DISTINCT dataset_version FROM career_records", String.class);

        // a typed title that became a profile: one; the same title in other words by another student: one more, the same topic
        profile(amara, "Climate-risk ANALYST (new)").andExpect(status().isOk());
        assertThat(directionCount("climate risk analyst new")).isEqualTo(1);
        profile(bola, "climate risk analyst new").andExpect(status().isOk());
        assertThat(directionCount("climate risk analyst new")).isEqualTo(2);
        // a title that is no career is refused and counted nowhere; a catalogue title is no direction
        profile(amara, "Banana smoothie").andExpect(status().isUnprocessableContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM gap_log WHERE topic LIKE '%banana%'", Integer.class)).isZero();

        // a direction the student already has (handed over from Careers or chosen in the picker) is not counted when its profile is
        // read; the act it starts is: a coaching run, a practice session, a CV version aimed at it
        long id = profileId(amara, "Data ethics specialist");
        assertThat(directionCount("data ethics specialist")).isZero();

        String started = mvc.perform(post("/api/cv-coaching?careerId=direction:" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(CvFixtures.textPdf(CvFixtures.CV_LINES)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        awaitRun(((Number) JsonPath.read(started, "$.coachingRunId")).longValue());
        assertThat(directionCount("data ethics specialist")).isEqualTo(1);

        long session = startReady(amara, "{\"careerId\": \"direction:" + id + "\"}");
        assertThat(session).isPositive();
        assertThat(directionCount("data ethics specialist")).isEqualTo(2);

        mvc.perform(post("/api/cv-versions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"CV for data ethics\", \"target\": \"direction:" + id + "\", \"entries\": []}"))
                .andExpect(status().isCreated());
        assertThat(directionCount("data ethics specialist")).isEqualTo(3);

        // a catalogue career is no direction: nothing is counted for it
        String forCareer = mvc.perform(post("/api/cv-coaching?careerId=C001").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(CvFixtures.textPdf(CvFixtures.CV_LINES)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        awaitRun(((Number) JsonPath.read(forCareer, "$.coachingRunId")).longValue());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM gap_log WHERE kind = 'DIRECTION'", Integer.class)).isEqualTo(2);

        // what is in the table: a day, the kind, the title's key, the careers dataset it lacked it in, a count, and nobody
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'gap_log'", String.class))
                .containsExactlyInAnyOrder("day", "kind", "topic", "kb_version", "count", "source_url")
                .noneMatch(name -> name.contains("user") || name.contains("student"));
        assertThat(jdbc.queryForList("SELECT DISTINCT kb_version FROM gap_log WHERE kind = 'DIRECTION'", String.class))
                .containsExactly(version);
        assertThat(jdbc.queryForList("SELECT DISTINCT kind FROM gap_log", String.class)).containsExactly("DIRECTION");
    }

    // ---- marks -------------------------------------------------------------------------------------------------------------

    @Test
    void aMarkOnADirectionIsKeptInMemoryByTitleAndAMarkedNotForMeLeavesTheList() throws Exception {
        mark(amara, "data ETHICS  specialist", "not-for-me").andExpect(status().isNoContent());
        mark(amara, "Policy analyst", "interested").andExpect(status().isNoContent());

        // kept as decisions in the student's own memory, under a short topic, with the title as the student saw it
        assertThat(jdbc.queryForList("SELECT content FROM student_facts WHERE user_id = ? AND topic LIKE '%:d-%' ORDER BY content",
                String.class, amaraId)).containsExactly("Interested in Policy analyst", "Not for me: Data ethics specialist");
        mvc.perform(get("/api/recommendations/directions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.marking").value(true))
                .andExpect(jsonPath("$.directions.length()").value(2))
                .andExpect(jsonPath("$.directions[0].title").value("Policy analyst"))
                .andExpect(jsonPath("$.directions[0].mark").value("interested"))
                .andExpect(jsonPath("$.directions[1].title").value("Climate risk analyst"))
                .andExpect(jsonPath("$.directions[1].mark").doesNotExist());

        // changing a mind: one mark a direction, the later replaces the earlier, and null clears it
        mark(amara, "Policy analyst", "not-for-me").andExpect(status().isNoContent());
        mark(amara, "Data ethics specialist", null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForList("SELECT content FROM student_facts WHERE user_id = ? AND topic LIKE '%:d-%'", String.class, amaraId))
                .containsExactly("Not for me: Policy analyst");
        mvc.perform(get("/api/recommendations/directions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.directions[0].title").value("Data ethics specialist"))
                .andExpect(jsonPath("$.directions.length()").value(2));
    }

    @Test
    void aMarkIsRefusedInTheServersWordsForAnotherStudentsDirectionAnUnknownMarkAndWhenMemoryIsOff() throws Exception {
        // bola has no directions: the title is amara's, not theirs
        mark(bola, "Data ethics specialist", "not-for-me").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("That direction is not one of yours."));
        mark(amara, "Data ethics specialist", "love-it").andExpect(status().isConflict());
        mark(amara, "Not in the list at all", "interested").andExpect(status().isConflict());
        mvc.perform(put("/api/recommendations/directions/marks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": \"Policy analyst\", \"mark\": \"interested\"}")).andExpect(status().isUnauthorized());

        jdbc.update("UPDATE users SET memory_enabled = false WHERE user_id = ?", amaraId);
        mark(amara, "Policy analyst", "interested").andExpect(status().isConflict()).andExpect(jsonPath("$.detail")
                .value("Marking directions uses your memory, which is off. Switch it on in your Profile to mark directions."));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE user_id = ?", Integer.class, amaraId)).isZero();
        mvc.perform(get("/api/recommendations/directions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.marking").value(false));
    }

    @Test
    void theNextDirectionsPromptCarriesWhatTheStudentMarkedAndActedOnAndAReplyThatRepeatsAnAvoidedTitleIsNotShown() throws Exception {
        mark(amara, "Data ethics specialist", "not-for-me").andExpect(status().isNoContent());
        mark(amara, "Policy analyst", "interested").andExpect(status().isNoContent());
        long id = profileId(amara, "Climate risk analyst");
        String started = mvc.perform(post("/api/cv-coaching?careerId=direction:" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(CvFixtures.textPdf(CvFixtures.CV_LINES)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        awaitRun(((Number) JsonPath.read(started, "$.coachingRunId")).longValue());
        // the model repeats the avoided title and the one acted on, as a careless reply might
        directionsModel.replies.add(FIVE);

        String body = mvc.perform(post("/api/recommendations/directions").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        String prompt = directionsModel.prompts.get(0);
        assertThat(prompt).contains("Directions they marked Interested: Policy analyst",
                "Directions they said are not for them: Data ethics specialist",
                "Directions they acted on (coached a CV for, practised an interview for, or aimed a CV at): Climate risk analyst");
        // never shown again: not the avoided title, not the one they already acted on; the other two stay
        assertThat(JsonPath.<List<String>>read(body, "$.directions[*].title"))
                .containsExactly("Policy analyst", "Sustainability reporting lead", "Product safety reviewer");
    }

    // ---- interview progress ------------------------------------------------------------------------------------------------

    @Test
    void interviewProgressNamesTheDirectionsARequirementWasPractisedFor() throws Exception {
        long id = profileId(amara, "Data ethics specialist");
        String report = "{\"practised\": [\"Explaining a model to a lay audience\", \"SQL for reporting\"], "
                + "\"toWorkOn\": [\"Explaining a model to a lay audience\"]}";
        for (int i = 0; i < 2; i++) {
            jdbc.update("INSERT INTO interview_sessions (user_id, status, report, created_at, updated_at, target_kind, "
                    + "direction_profile_id, target_title) VALUES (?, 'FINISHED', CAST(? AS jsonb), now(), now(), 'direction', ?, "
                    + "'Data ethics specialist')", amaraId, report, id);
        }
        jdbc.update("INSERT INTO interview_sessions (user_id, career_id, status, report, created_at, updated_at) VALUES (?, 'C001', "
                + "'FINISHED', CAST(? AS jsonb), now(), now())", amaraId, "{\"practised\": [\"SQL for reporting\"], \"toWorkOn\": []}");

        String progress = mvc.perform(get("/api/interviews/progress").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessions").value(3)).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(progress, "$.practised[?(@.requirement == 'Explaining a model to a lay audience')].directions[0]"))
                .containsExactly("Data ethics specialist");
        assertThat(JsonPath.<List<String>>read(progress, "$.returning[0].directions")).containsExactly("Data ethics specialist");
        // a requirement practised for a direction and for a catalogue career names the direction too; its count is of both
        assertThat(JsonPath.<List<Integer>>read(progress, "$.practised[?(@.requirement == 'SQL for reporting')].sessions")).containsExactly(3);
        assertThat(JsonPath.<List<String>>read(progress, "$.practised[?(@.requirement == 'SQL for reporting')].directions[0]"))
                .containsExactly("Data ethics specialist");
        // the sessions are the student's alone
        mvc.perform(get("/api/interviews/progress").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(jsonPath("$.sessions").value(0)).andExpect(jsonPath("$.practised").isEmpty());
        // the lists carry the direction's title and kind for the tag
        mvc.perform(get("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.sessions[?(@.career.kind == 'direction')].career.title")
                        .value(org.hamcrest.Matchers.hasItem("Data ethics specialist")));
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------------

    private int directionCount(String topic) {
        Integer count = jdbc.queryForObject("SELECT coalesce(sum(count), 0) FROM gap_log WHERE kind = 'DIRECTION' AND topic = ?",
                Integer.class, topic);
        return count == null ? 0 : count;
    }

    private ResultActions mark(String token, String title, String mark) throws Exception {
        return mvc.perform(put("/api/recommendations/directions/marks").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": " + quote(title) + ", \"mark\": " + (mark == null ? "null" : quote(mark)) + "}"));
    }

    private ResultActions profile(String token, String title) throws Exception {
        return mvc.perform(post("/api/directions/profiles").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\": " + quote(title) + "}"));
    }

    private long profileId(String token, String title) throws Exception {
        String body = profile(token, title).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long startReady(String token, String body) throws Exception {
        String started = mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString();
        long session = ((Number) JsonPath.read(started, "$.interviewSessionId")).longValue();
        for (int i = 0; i < 200; i++) {
            String state = jdbc.queryForObject("SELECT status FROM interview_sessions WHERE interview_session_id = ?", String.class,
                    session);
            if (!"PREPARING".equals(state)) {
                return session;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the session was not prepared");
    }

    private void awaitRun(long run) throws InterruptedException {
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
