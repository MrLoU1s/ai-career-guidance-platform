package com.careerguidance.backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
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
import com.careerguidance.backend.llm.ConsentGate;
import com.careerguidance.backend.llm.ConsentRequiredException;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * FR-14 (Decision 112(a); sprint-8b-specification.md): a student's own deletion of their account, scheduled. Through the real
 * security chain and PostgreSQL: the press locks the account at once, sign-in only restores it, no model call is let through for it,
 * the administrator's list leaves it out, a restore within the period keeps everything, and the daily job deletes after the period and
 * not before. Another student is untouched throughout.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class AccountDeletionIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@test.local";
    private static final String ADMIN_PASSWORD = "Test-Fixture-Value-7!";
    private static final String PASSWORD = "a student password";
    private static final String AMARA = "amara@strathmore.edu";
    private static final String BRIAN = "brian@strathmore.edu";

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
    private ConsentGate consent;
    @Autowired
    private AccountDeletion.Job job;

    private long amaraId;
    private long brianId;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        amaraId = student(AMARA);
        brianId = student(BRIAN);
        giveData(amaraId);
        giveData(brianId);
    }

    @Test
    void thePressLocksTheAccountAtOnceAndLeavesEveryOtherStudentAlone() throws Exception {
        String amara = signIn(AMARA).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(amara, "$.accessToken");
        String brian = JsonPath.read(signIn(BRIAN).andReturn().getResponse().getContentAsString(), "$.accessToken");

        String preview = mvc.perform(get("/api/account/deletion").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Instant previewed = Instant.parse(JsonPath.read(preview, "$.deletionDueAt"));
        assertThat(Duration.between(Instant.now(), previewed).toDays()).isBetween(13L, 14L);
        assertThat(lockedAt(amaraId)).as("the preview changes nothing").isNull();

        String scheduled = mvc.perform(post("/api/account/deletion").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Instant due = Instant.parse(JsonPath.read(scheduled, "$.deletionDueAt"));
        assertThat(lockedAt(amaraId)).isNotNull();

        // signed out everywhere: the token used for the press no longer works
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isUnauthorized());
        // the right password issues no token and names the date; a wrong one says nothing about the account
        signIn(AMARA).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("deletion-scheduled"))
                .andExpect(jsonPath("$.deletionDueAt").value(due.toString())).andExpect(jsonPath("$.accessToken").doesNotExist());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + AMARA + "\",\"password\":\"not the password\"}")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.deletionDueAt").doesNotExist());

        // no model call: the one door to the model refuses the account, whatever asks for it
        assertThatThrownBy(() -> consent.require(amaraId)).isInstanceOf(ConsentRequiredException.class);
        consent.require(brianId);

        // another student is untouched
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian)).andExpect(status().isOk());
        assertThat(lockedAt(brianId)).isNull();
    }

    @Test
    void aRestoreWithinThePeriodSignsInAndKeepsEverything() throws Exception {
        int before = rowsHeldFor(amaraId);
        schedule(AMARA);

        String restored = mvc.perform(post("/api/auth/restore").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + AMARA + "\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(restored, "$.accessToken");
        assertThat(lockedAt(amaraId)).isNull();
        assertThat(rowsHeldFor(amaraId)).isEqualTo(before);
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isOk());
        signIn(AMARA).andExpect(status().isOk());
        consent.require(amaraId);
    }

    @Test
    void theJobDeletesAfterThePeriodAndNotBeforeAndARestoreAfterItIsRefused() throws Exception {
        schedule(AMARA);
        schedule(BRIAN);
        int brianRows = rowsHeldFor(brianId);
        // Amara's date has passed; Brian's is still ahead
        jdbc.update("UPDATE users SET deletion_due_at = now() - interval '1 minute' WHERE user_id = ?", amaraId);

        mvc.perform(post("/api/auth/restore").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + AMARA + "\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("deletion-too-late"));

        assertThat(job.deleteDue()).isEqualTo(1);
        assertThat(users.findById(amaraId)).isEmpty();
        assertThat(rowsHeldFor(amaraId)).as("everything held for the account went with it").isZero();
        assertThat(users.findById(brianId)).as("a date not yet passed is left").isPresent();
        assertThat(rowsHeldFor(brianId)).isEqualTo(brianRows);
        assertThat(job.deleteDue()).isZero();
    }

    @Test
    void theAdministratorsListLeavesALockedAccountOutAndTheLookupFindsItWithItsDate() throws Exception {
        schedule(AMARA);
        String admin = JsonPath.read(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + ADMIN_EMAIL + "\",\"password\":\"" + ADMIN_PASSWORD + "\"}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        String list = mvc.perform(get("/api/admin/accounts").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(list, "$.accounts[*].email")).contains(BRIAN).doesNotContain(AMARA);

        mvc.perform(post("/api/admin/personal-data/lookup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + AMARA + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionDueAt").isNotEmpty());
        // the route is the student's own: an administrator has none to schedule
        mvc.perform(post("/api/account/deletion").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------------

    private void schedule(String email) throws Exception {
        String token = JsonPath.read(signIn(email).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        mvc.perform(post("/api/account/deletion").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isOk());
    }

    private ResultActions signIn(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"));
    }

    private Object lockedAt(long id) {
        return jdbc.queryForObject("SELECT deletion_due_at FROM users WHERE user_id = ?", Object.class, id);
    }

    private long student(String email) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        return users.save(student).getId();
    }

    /** A profile, a conversation with two messages, and a record entry. */
    private void giveData(long id) {
        jdbc.update("INSERT INTO student_profiles (user_id) VALUES (?)", id);
        Long conversation = jdbc.queryForObject("INSERT INTO conversations (user_id, started_at) VALUES (?, now()) "
                + "RETURNING conversation_id", Long.class, id);
        jdbc.update("INSERT INTO messages (conversation_id, sender, content, created_at, grounding) "
                + "VALUES (?, 'STUDENT', 'a question', now(), NULL)", conversation);
        jdbc.update("INSERT INTO messages (conversation_id, sender, content, created_at, grounding) "
                + "VALUES (?, 'ASSISTANT', 'an answer', now(), CAST(? AS jsonb))", conversation, "{\"kb_version\":\"x\",\"passages\":[]}");
        jdbc.update("INSERT INTO record_entries (user_id, kind, title, lines, source, created_at, updated_at) "
                + "VALUES (?, 'work', 'Data intern', CAST(? AS jsonb), 'form', now(), now())", id, "[\"Cleaned survey data\"]");
    }

    private int rowsHeldFor(long id) {
        return jdbc.queryForObject("SELECT (SELECT count(*) FROM student_profiles WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM conversations WHERE user_id = ?) "
                + "+ (SELECT count(*) FROM messages m JOIN conversations c ON c.conversation_id = m.conversation_id WHERE c.user_id = ?) "
                + "+ (SELECT count(*) FROM record_entries WHERE user_id = ?)", Integer.class, id, id, id, id);
    }
}
