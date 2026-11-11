package com.careerguidance.backend.record;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The stories and their states (Sprint 8E.4): each is the caller's own, its state is changed one at a time or all at once from "To
 * file", a story still to file after 30 days is no longer offered in "To file" but stays under "All" (by a fixed clock), and the
 * migration starts the stories already kept as to file. Through the real filter chain and a real PostgreSQL; no model is called.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class StoriesIntegrationTest {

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
    private CareersImporter importer;
    @Autowired
    private MemoryStore memory;

    private String amara;
    private String bola;
    private long amaraId;
    private long bolaId;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = idOf("amara@strathmore.edu");
        bolaId = idOf("bola@strathmore.edu");
        jdbc.update("UPDATE users SET memory_enabled = true WHERE role = 'STUDENT'");
    }

    @Test
    void theStoriesAreTheCallersOwnAndEveryEndpointIsForStudentsOnly() throws Exception {
        long mine = story(amaraId, "I led the hostel clean-water drive", null);
        long his = story(bolaId, "I tutored first-years in statistics", null);

        mvc.perform(get("/api/stories")).andExpect(status().isUnauthorized());
        String admin = JsonPath.read(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"admin@test.local\",\"password\":\"Test-Fixture-Value-7!\"}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get("/api/stories").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
        state(admin, mine, "interviews").andExpect(status().isForbidden());

        String shelf = shelf(amara);
        assertThat(JsonPath.<List<String>>read(shelf, "$.toFile[*].text")).containsExactly("I led the hostel clean-water drive");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[*].state")).containsExactly("to-file");
        assertThat(JsonPath.<List<String>>read(shelf(bola), "$.all[*].text")).containsExactly("I tutored first-years in statistics");

        // another student's story can be neither changed nor deleted nor changed with "all"; it is not found, and nothing moves
        state(bola, mine, "interviews").andExpect(status().isNotFound());
        mvc.perform(delete("/api/stories/" + mine).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNotFound());
        assertThat(stateOf(mine)).isEqualTo("to-file");
        state(amara, mine, "interviews").andExpect(status().isNoContent());
        assertThat(stateOf(mine)).isEqualTo("interviews");
        assertThat(stateOf(his)).isEqualTo("to-file");
        // a state the page does not offer is refused
        state(amara, mine, "shared").andExpect(status().isBadRequest());
        state(amara, mine, null).andExpect(status().isBadRequest());
    }

    @Test
    void aStoryWhoseStateChangesLeavesToFileButStaysUnderAll() throws Exception {
        long a = story(amaraId, "Story A", null);
        story(amaraId, "Story B", null);

        state(amara, a, "in-record").andExpect(status().isNoContent());

        String shelf = shelf(amara);
        assertThat(JsonPath.<List<String>>read(shelf, "$.toFile[*].text")).containsExactly("Story B");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[*].text")).containsExactlyInAnyOrder("Story A", "Story B");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.text == 'Story A')].state")).containsExactly("in-record");
        // and the date it changed is now
        assertThat(jdbc.queryForObject("SELECT story_state_at > now() - interval '1 minute' FROM student_facts WHERE fact_id = ?",
                Boolean.class, a)).isTrue();
    }

    @Test
    void allThatAreToFileChangeInOneRequestAndNoOtherStudents() throws Exception {
        story(amaraId, "Story A", null);
        story(amaraId, "Story B", null);
        long done = story(amaraId, "Story C", null);
        state(amara, done, "in-record").andExpect(status().isNoContent());
        story(bolaId, "Bola's story", null);

        mvc.perform(put("/api/stories/state").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"from\": \"to-file\", \"state\": \"interviews\"}")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.changed").value(2));

        String shelf = shelf(amara);
        assertThat(JsonPath.<List<Object>>read(shelf, "$.toFile")).isEmpty();
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.text == 'Story C')].state")).containsExactly("in-record");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.state == 'interviews')].text")).containsExactlyInAnyOrder("Story A", "Story B");
        // Bola's story is untouched
        assertThat(JsonPath.<List<String>>read(shelf(bola), "$.toFile[*].text")).containsExactly("Bola's story");
        // the request needs "from" and a state to go to
        mvc.perform(put("/api/stories/state").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"state\": \"interviews\"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/stories/state").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"from\": \"to-file\", \"state\": \"to-file\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void aStoryIsDeletedForGoodByItsOwnerOnly() throws Exception {
        long mine = story(amaraId, "Story A", null);

        mvc.perform(delete("/api/stories/" + mine).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/stories/" + mine).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE fact_id = ?", Long.class, mine)).isZero();
        mvc.perform(delete("/api/stories/" + mine).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNotFound());
        // something that is not a story is not found here either
        long goal = jdbc.queryForObject("INSERT INTO student_facts (user_id, kind, content, source, status, created_at, updated_at) "
                + "VALUES (?, 'GOAL', 'Become an actuary', 'STATED', 'KEPT', now(), now()) RETURNING fact_id", Long.class, amaraId);
        mvc.perform(delete("/api/stories/" + goal).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNotFound());
        state(amara, goal, "interviews").andExpect(status().isNotFound());
    }

    @Test
    void aStoryStillToFileAfterThirtyDaysIsNoLongerOfferedInToFileButStaysUnderAll() throws Exception {
        Instant now = Instant.parse("2026-11-11T12:00:00Z");
        Stories stories = new Stories(jdbc, memory, Clock.fixed(now, ZoneOffset.UTC));
        long fresh = story(amaraId, "Fresh", null);
        long edge = story(amaraId, "Exactly thirty days", null);
        long old = story(amaraId, "Old", null);
        long reviewed = story(amaraId, "Old but in the record", null);
        setChanged(fresh, now.minusSeconds(60L * 60 * 24 * 29));
        setChanged(edge, now.minusSeconds(60L * 60 * 24 * 30));
        setChanged(old, now.minusSeconds(60L * 60 * 24 * 31));
        setChanged(reviewed, now.minusSeconds(60L * 60 * 24 * 32));
        jdbc.update("UPDATE student_facts SET story_state = 'in-record' WHERE fact_id = ?", reviewed);

        Stories.Shelf shelf = stories.shelf(amaraId);

        assertThat(shelf.toFile()).extracting(Stories.Story::text).containsExactly("Fresh", "Exactly thirty days");
        assertThat(shelf.all()).extracting(Stories.Story::text).containsExactly("Fresh", "Exactly thirty days", "Old", "Old but in the record");
        // "Keep all" changes what the page shows in To file, not what it has stopped offering
        assertThat(stories.setAllToFile(amaraId, Stories.State.INTERVIEWS)).isEqualTo(2);
        assertThat(stateOf(old)).isEqualTo("to-file");
        // a change is a new date: an old story put back to file is offered again, from today
        assertThat(stories.setState(amaraId, old, Stories.State.TO_FILE)).isTrue();
        assertThat(stories.shelf(amaraId).toFile()).extracting(Stories.Story::text).containsExactly("Old");
    }

    @Test
    void aStoryHasNoStateWrittenUntilItChangesAndIsReadAsToFileFromItsCreationDate() throws Exception {
        long id = story(amaraId, "A new story", null);
        assertThat(jdbc.queryForObject("SELECT story_state FROM student_facts WHERE fact_id = ?", String.class, id)).isNull();
        String shelf = shelf(amara);
        assertThat(JsonPath.<List<String>>read(shelf, "$.toFile[*].text")).containsExactly("A new story");
        assertThat(JsonPath.<List<String>>read(shelf, "$.toFile[*].state")).containsExactly("to-file");
        // only a story has a state
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("INSERT INTO student_facts (user_id, kind, content, source, status, "
                + "created_at, updated_at, story_state) VALUES (?, 'GOAL', 'x', 'STATED', 'KEPT', now(), now(), 'to-file')", amaraId))
                .hasMessageContaining("ck_student_facts_story_state");
    }

    @Test
    void aStoryNamesWhereItCameFromOnlyFromTheCallersOwnPracticeOrConversation() throws Exception {
        long session = jdbc.queryForObject("INSERT INTO interview_sessions (user_id, career_id, job_title, status, created_at, updated_at) "
                + "SELECT ?, career_id, 'Analyst at a bank', 'FINISHED', now(), now() FROM career_records ORDER BY career_id LIMIT 1 "
                + "RETURNING interview_session_id", Long.class, amaraId);
        long conversation = ((Number) JsonPath.read(mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.conversationId")).longValue();
        story(amaraId, "From a practice", "interview-session:" + session);
        story(amaraId, "From a conversation", "conversation:" + conversation);
        story(amaraId, "From nowhere", null);
        // Bola's story that names Amara's practice learns nothing of it
        story(bolaId, "Bola's, naming Amara's practice", "interview-session:" + session);

        String shelf = shelf(amara);
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.text == 'From a practice')].origin.type")).containsExactly("practice");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.text == 'From a practice')].origin.title").get(0)).contains("Analyst at a bank");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.text == 'From a conversation')].origin.type")).containsExactly("conversation");
        assertThat(JsonPath.<List<String>>read(shelf, "$.all[?(@.text == 'From nowhere')].origin.type")).containsExactly("other");
        assertThat(JsonPath.<List<String>>read(shelf(bola), "$.all[*].origin.type")).containsExactly("other");
    }

    @Test
    void withMemoryOffNothingIsListed() throws Exception {
        story(amaraId, "A story", null);
        jdbc.update("UPDATE users SET memory_enabled = false WHERE user_id = ?", amaraId);

        assertThat(JsonPath.<List<Object>>read(shelf(amara), "$.all")).isEmpty();
        assertThat(JsonPath.<List<Object>>read(shelf(amara), "$.toFile")).isEmpty();
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------------------

    private long story(long userId, String text, String evidence) {
        return jdbc.queryForObject("INSERT INTO student_facts (user_id, kind, content, source, evidence, status, created_at, updated_at) "
                + "VALUES (?, 'STORY', ?, 'STATED', ?, 'KEPT', now(), now()) RETURNING fact_id", Long.class, userId, text, evidence);
    }

    private void setChanged(long id, Instant when) {
        jdbc.update("UPDATE student_facts SET story_state = 'to-file', story_state_at = ?, updated_at = ?, created_at = ? WHERE fact_id = ?",
                Timestamp.from(when), Timestamp.from(when), Timestamp.from(when), id);
    }

    private String stateOf(long id) {
        return jdbc.queryForObject("SELECT COALESCE(story_state, 'to-file') FROM student_facts WHERE fact_id = ?", String.class, id);
    }

    private String shelf(String token) throws Exception {
        return mvc.perform(get("/api/stories").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private ResultActions state(String token, long id, String state) throws Exception {
        return mvc.perform(put("/api/stories/" + id + "/state").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"state\": " + (state == null ? "null" : "\"" + state + "\"") + "}"));
    }

    private long idOf(String email) {
        return jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, email);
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
