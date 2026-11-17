package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The acceptance tests of FR-10 (Part 3 of {@code administrator-screens-specification.md}), end to end: real HTTP
 * through the security chain and a real PostgreSQL. The tables checked are the ones that exist today; the schema
 * test ({@code PersonalDataSchemaTest}) is what keeps this true as later sprints add tables.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class AdminPersonalDataIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@test.local";
    private static final String ADMIN_PASSWORD = "Test-Fixture-Value-7!";
    private static final String PASSWORD = "a student password";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AdministratorBootstrap bootstrap;

    @Autowired
    private RetrievalRules rules;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        jdbc.execute("TRUNCATE direction_profiles, gap_log RESTART IDENTITY CASCADE");
        // The curated careers, which a deletion must leave alone, and which a student's recommendations name.
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        for (int i = 1; i <= 3; i++) {
            jdbc.update("INSERT INTO career_records (career_id, kesco_code, title, description, required_skills, "
                    + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version) "
                    + "VALUES (?, '2512-12', ?, 'd', 's', 'f', 'i', 'r', false, false, 'active', 'test')",
                    "C00" + i, "Career " + i);
        }
        bootstrap.run(null);
        for (int i = 1; i <= 3; i++) {
            float[] vector = new float[rules.dimensions()];
            vector[0] = 1f;
            jdbc.update("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                    + "VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS vector))", "doc-" + i + "#s#0", "doc-" + i,
                    "text of passage " + i, "{\"document_title\": \"Document " + i + "\"}",
                    KnowledgeBaseImporter.vectorLiteral(vector));
        }
    }

    // ===== access (test 10) ===================================================================================

    @Test
    void everyEndpointRefusesAStudentAndAnAnonymousCaller() throws Exception {
        User student = student("existing.student@strathmore.edu");
        String studentToken = signIn(student.getEmail(), PASSWORD);
        String lookup = "{\"email\":\"" + student.getEmail() + "\"}";
        String purge = "{\"expectedCount\":1}";

        for (String token : new String[] { null, studentToken }) {
            for (MockHttpServletRequestBuilder request : List.of(
                    post("/api/admin/personal-data/lookup").contentType(MediaType.APPLICATION_JSON).content(lookup),
                    delete("/api/admin/students/" + student.getId()),
                    post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON).content(purge))) {
                if (token != null) {
                    request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                }
                mvc.perform(request).andExpect(token == null ? status().isUnauthorized() : status().isForbidden());
            }
        }
        assertThat(users.findByEmail(student.getEmail())).isPresent();
    }

    // ===== look up (test 4) ===================================================================================

    @Test
    void lookUpFindsAnAddressWhateverItsCaseAndReportsOnlyAccountFacts() throws Exception {
        User student = student("wanjiru.kamau@strathmore.edu");
        giveData(student);

        MvcResult result = asAdmin(post("/api/admin/personal-data/lookup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"  Wanjiru.Kamau@Strathmore.edu \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(student.getId()))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordSet").value(true))
                .andReturn();
        Map<String, Object> keys = JsonPath.read(result.getResponse().getContentAsString(), "$");
        // FR-14: when the student's own deletion is due, null here, so the administrator can still delete at once
        assertThat(keys.keySet()).isEqualTo(Set.of("id", "email", "role", "active", "passwordSet", "deletionDueAt", "consentCurrent"));

        asAdmin(post("/api/admin/personal-data/lookup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + ADMIN_EMAIL + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMINISTRATOR"));
        asAdmin(post("/api/admin/personal-data/lookup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nobody@strathmore.edu\"}"))
                .andExpect(status().isNotFound());
        asAdmin(post("/api/admin/personal-data/lookup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-address\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    // ===== delete one (tests 1, 3, 5, 7) ======================================================================

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void deleteOneRemovesTheAccountAndEverythingHeldForItAndNothingOfAnyoneElse(CapturedOutput output)
            throws Exception {
        User leaving = student("leaving.student@strathmore.edu");
        User staying = student("staying.student@strathmore.edu");
        giveData(leaving);
        giveData(staying);
        String tokenIssuedBefore = signIn(leaving.getEmail(), PASSWORD);
        int stayingRows = rowsHeldFor(staying.getId());
        assertThat(rowsHeldFor(leaving.getId())).isGreaterThan(5);
        String curatedBefore = curatedFingerprint();

        asAdmin(delete("/api/admin/students/" + leaving.getId())).andExpect(status().isNoContent());

        assertThat(users.findById(leaving.getId())).isEmpty();
        assertThat(rowsHeldFor(leaving.getId())).isZero();
        assertThat(everyRowInEveryTableThatMentionsAUser()).doesNotContain(leaving.getId());
        assertThat(rowsHeldFor(staying.getId())).isEqualTo(stayingRows);
        assertThat(curatedFingerprint()).isEqualTo(curatedBefore);

        // The deleted student's earlier token is refused at its next use (test 7).
        mvc.perform(get("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenIssuedBefore))
                .andExpect(status().isUnauthorized());
        mvc.perform(login(leaving.getEmail(), PASSWORD)).andExpect(status().isUnauthorized());

        // Logged as an event, with nothing that names the student.
        assertThat(output.getAll()).contains("Personal data for one student was deleted.")
                .doesNotContain(leaving.getEmail());
    }

    @Test
    void anUnknownIdIsNotFoundAndAnAdministratorCannotBeDeleted() throws Exception {
        User student = student("existing.student@strathmore.edu");
        giveData(student);
        Long adminId = users.findByEmail(ADMIN_EMAIL).orElseThrow().getId();
        int before = rowsHeldFor(student.getId());

        asAdmin(delete("/api/admin/students/99999")).andExpect(status().isNotFound());
        asAdmin(delete("/api/admin/students/" + adminId)).andExpect(status().isConflict());

        assertThat(users.findByEmail(ADMIN_EMAIL)).isPresent();
        mvc.perform(login(ADMIN_EMAIL, ADMIN_PASSWORD)).andExpect(status().isOk());
        assertThat(rowsHeldFor(student.getId())).isEqualTo(before);
    }

    // ===== purge (tests 2, 3, 6) ==============================================================================

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void purgeRemovesEveryStudentAndEverythingHeldForThemAndLeavesTheAdministrator(CapturedOutput output)
            throws Exception {
        List<User> students = List.of(student("one@strathmore.edu"), student("two@strathmore.edu"),
                student("three@strathmore.edu"));
        students.forEach(this::giveData);
        String curatedBefore = curatedFingerprint();

        asAdmin(post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedCount\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(3));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
        for (String table : List.of("student_profiles", "password_tokens", "conversations", "messages",
                "recommendations", "recommendation_items", "record_entries", "coaching_runs", "interview_sessions", "cv_versions",
                "student_facts")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).as(table).isZero();
        }
        mvc.perform(login(ADMIN_EMAIL, ADMIN_PASSWORD)).andExpect(status().isOk());
        assertThat(curatedFingerprint()).isEqualTo(curatedBefore);
        // Decision 150: the shared profile and the gap log's counts (one for each of the three students) are still there
        assertThat(jdbc.queryForObject("SELECT count(*) FROM direction_profiles", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT sum(count) FROM gap_log WHERE kind = 'DIRECTION'", Integer.class)).isEqualTo(3);
        assertThat(output.getAll()).contains("Personal data for 3 students was deleted.")
                .doesNotContain("one@strathmore.edu");
    }

    @Test
    void aPurgeWhoseCountIsStaleRefusesAndDeletesNothing() throws Exception {
        List<User> students = List.of(student("one@strathmore.edu"), student("two@strathmore.edu"));
        students.forEach(this::giveData);
        int before = students.stream().mapToInt(s -> rowsHeldFor(s.getId())).sum();

        asAdmin(post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedCount\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("The number of student accounts changed. Look again before deleting."));
        asAdmin(post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedCount\":3}"))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'STUDENT'", Integer.class))
                .isEqualTo(2);
        assertThat(students.stream().mapToInt(s -> rowsHeldFor(s.getId())).sum()).isEqualTo(before);
    }

    @Test
    void aPurgeWithNoStudentsDeletesNothingAndAMalformedCountIsRefused() throws Exception {
        asAdmin(post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedCount\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(0));
        asAdmin(post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("expectedCount"));
        asAdmin(post("/api/admin/students/purge").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedCount\":-1}"))
                .andExpect(status().isBadRequest());

        assertThat(users.findByEmail(ADMIN_EMAIL)).isPresent();
    }

    // ===== helpers ============================================================================================

    private User student(String email) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        return users.save(student);
    }

    /**
     * A profile, a set-password token, two conversations and the messages of each, and a recommendation with its
     * items: every table that holds a student's data today.
     */
    private void giveData(User student) {
        Long id = student.getId();
        Long profile = jdbc.queryForObject(
                "INSERT INTO student_profiles (user_id) VALUES (?) RETURNING student_profile_id", Long.class, id);
        Long recommendation = jdbc.queryForObject("INSERT INTO recommendations (student_profile_id, created_at, "
                + "dataset_version, ranking_config) VALUES (?, now(), 'test', '{}') RETURNING recommendation_id",
                Long.class, profile);
        for (int rank = 1; rank <= 3; rank++) {
            jdbc.update("INSERT INTO recommendation_items (recommendation_id, career_id, rank, similarity_score) "
                    + "VALUES (?, ?, ?, ?)", recommendation, "C00" + rank, rank, 0.9 - rank / 10.0);
        }
        // Decision 150: what a student does with a career outside the catalogue. The run, the session, the CV version and the mark are
        // the student's own and go with the account; the shared profile they point at and the gap log's count of the act are not
        // theirs and stay (a count by day holds no one: the table has no user column).
        long profileId = jdbc.query("SELECT direction_profile_id FROM direction_profiles WHERE title_key = 'data ethics specialist'",
                (rs, i) -> rs.getLong(1)).stream().findFirst().orElseGet(() -> jdbc.queryForObject(
                "INSERT INTO direction_profiles (title_key, title, description, skills, knowledge, tools, activities, nearest, "
                        + "prompt_version, created_at) VALUES ('data ethics specialist', 'Data ethics specialist', 'A role.', '[\"a\"]', "
                        + "'[\"b\"]', '[\"c\"]', '[\"d\"]', '[]', '1', now()) RETURNING direction_profile_id", Long.class));
        jdbc.update("INSERT INTO coaching_runs (user_id, cv_text, status, parts, created_at, updated_at, target_kind, direction_profile_id, "
                + "target_title) VALUES (?, 'cv', 'DONE', '{}'::jsonb, now(), now(), 'direction', ?, 'Data ethics specialist')", id, profileId);
        jdbc.update("INSERT INTO interview_sessions (user_id, status, progress, created_at, updated_at, target_kind, "
                + "direction_profile_id, target_title) VALUES (?, 'READY', '{}'::jsonb, now(), now(), 'direction', ?, "
                + "'Data ethics specialist')", id, profileId);
        jdbc.update("INSERT INTO cv_versions (user_id, name, profile_text, entries, wording, created_at, updated_at, target) "
                + "VALUES (?, 'CV', '', '[]'::jsonb, '{}'::jsonb, now(), now(), ?)", id, "direction:" + profileId);
        jdbc.update("INSERT INTO student_facts (user_id, kind, content, source, evidence, topic, status, created_at, updated_at) "
                + "VALUES (?, 'DECISION', 'Not for me: Data ethics specialist', 'EVENT', 'recommendations', 'notfor:d-0123456789', "
                + "'KEPT', now(), now())", id);
        jdbc.update("INSERT INTO gap_log (day, kind, topic, kb_version, source_url, count) VALUES (current_date, 'DIRECTION', "
                + "'data ethics specialist', 'test', '', 1) ON CONFLICT (day, kind, topic, kb_version, source_url) "
                + "DO UPDATE SET count = gap_log.count + 1");
        // An entry in the student's record (FR-13): it goes with the student.
        jdbc.update("INSERT INTO record_entries (user_id, kind, title, lines, source, created_at, updated_at) "
                + "VALUES (?, 'work', 'Data intern', CAST(? AS jsonb), 'form', now(), now())", id, "[\"Cleaned survey data\"]");
        jdbc.update("INSERT INTO password_tokens (user_id, token_hash, created_at, expires_at, used_at) "
                + "VALUES (?, md5(random()::text) || md5(random()::text), now(), now() + interval '30 minutes', now())", id);
        for (int i = 0; i < 2; i++) {
            Long conversation = jdbc.queryForObject(
                    "INSERT INTO conversations (user_id, started_at) VALUES (?, now()) RETURNING conversation_id",
                    Long.class, id);
            jdbc.update("INSERT INTO messages (conversation_id, sender, content, created_at, grounding) "
                    + "VALUES (?, 'STUDENT', 'a question', now(), NULL)", conversation);
            jdbc.update("INSERT INTO messages (conversation_id, sender, content, created_at, grounding) "
                    + "VALUES (?, 'ASSISTANT', 'an answer', now(), CAST(? AS jsonb))", conversation,
                    "{\"kb_version\":\"x\",\"passages\":[]}");
        }
    }

    /** Every row that belongs to the student, across all six tables that hold one student's data today. */
    private int rowsHeldFor(Long userId) {
        return jdbc.queryForObject("SELECT (SELECT count(*) FROM student_profiles WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM password_tokens WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM conversations WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM messages m JOIN conversations c ON c.conversation_id = m.conversation_id "
                + "WHERE c.user_id = ?) "
                + "+ (SELECT count(*) FROM recommendations r JOIN student_profiles p USING (student_profile_id) "
                + "WHERE p.user_id = ?) "
                + "+ (SELECT count(*) FROM recommendation_items i JOIN recommendations r USING (recommendation_id) "
                + "JOIN student_profiles p USING (student_profile_id) WHERE p.user_id = ?) "
                + "+ (SELECT count(*) FROM record_entries WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM coaching_runs WHERE user_id = ?) + (SELECT count(*) FROM interview_sessions WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM cv_versions WHERE user_id = ?) + (SELECT count(*) FROM student_facts WHERE user_id = ?)",
                Integer.class, userId, userId, userId, userId, userId, userId, userId, userId, userId, userId, userId);
    }

    private List<Long> everyRowInEveryTableThatMentionsAUser() {
        return jdbc.queryForList("SELECT user_id FROM student_profiles UNION ALL SELECT user_id FROM password_tokens "
                + "UNION ALL SELECT user_id FROM conversations UNION ALL SELECT user_id FROM record_entries", Long.class);
    }

    /**
     * The count and a hash of both curated artifacts' content (the knowledge base and the careers dataset), so
     * "unchanged" is a comparison and not an assumption.
     */
    private String curatedFingerprint() {
        return jdbc.queryForObject("SELECT (SELECT count(*) || ':' || coalesce(md5(string_agg(passage_key || "
                + "document_id || source_text || provenance::text, ',' ORDER BY passage_key)), '') FROM kb_passages) "
                + "|| ' ' || (SELECT count(*) || ':' || coalesce(md5(string_agg(t::text, '|' ORDER BY career_id)), '') "
                + "FROM career_records t)"
                // Decision 150: the shared direction profiles and the gap log are no student's, so a deletion and a purge leave them as they were
                + "|| ' ' || (SELECT count(*) || ':' || coalesce(md5(string_agg(t::text, '|' ORDER BY direction_profile_id)), '') "
                + "FROM direction_profiles t) || ' ' || (SELECT count(*) || ':' || coalesce(sum(count), 0) FROM gap_log)", String.class);
    }

    private ResultActions asAdmin(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + signIn(ADMIN_EMAIL, ADMIN_PASSWORD)));
    }

    private static MockHttpServletRequestBuilder login(String email, String password) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private String signIn(String email, String password) throws Exception {
        MvcResult result = mvc.perform(login(email, password)).andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }
}
