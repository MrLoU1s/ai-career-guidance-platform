package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * "Helpful / not helpful" on an answer and the gap log (design record item X3), through the real security filter chain and a real
 * PostgreSQL. A vote is the caller's own and only on an answer built from sources; a "not helpful" adds one to an aggregate that
 * holds no user and no text, changing it back takes it off again, and the vote is read back with the conversation.
 */
@SpringBootTest(properties = "app.assistant.intent.preload=false")
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class FeedbackIntegrationTest {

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

    private String amara;
    private String bola;
    private long conversation;
    private long answer;
    private long fixedReply;
    private long question;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE gap_log");
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        long amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
        conversation = jdbc.queryForObject("INSERT INTO conversations (user_id, started_at) VALUES (?, now()) RETURNING conversation_id",
                Long.class, amaraId);
        question = message("STUDENT", "How do I write a CV?", null);
        answer = message("ASSISTANT", "Start with your contact details.",
                "{\"kb_version\": \"0.21.0\", \"passages\": [{\"passage_id\": \"cv-content#what-a-cv-is-for#0\", \"document_id\": "
                        + "\"cv-content\", \"rank\": 1, \"similarity\": 0.9}]}");
        fixedReply = message("ASSISTANT", "I can only answer from what the platform covers.", "{\"kb_version\": \"0.21.0\", \"passages\": []}");
    }

    private long message(String sender, String content, String grounding) {
        return jdbc.queryForObject("INSERT INTO messages (conversation_id, sender, content, created_at, grounding) "
                + "VALUES (?, ?, ?, now(), CAST(? AS jsonb)) RETURNING message_id", Long.class, conversation, sender, content, grounding);
    }

    private ResultActions rate(String token, long conversationId, long messageId, String body) throws Exception {
        return mvc.perform(put("/api/conversations/" + conversationId + "/messages/" + messageId + "/feedback")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int gaps(String kind) {
        Integer total = jdbc.queryForObject("SELECT sum(count) FROM gap_log WHERE kind = ?", Integer.class, kind);
        return total == null ? 0 : total;
    }

    @Test
    void aVoteIsStoredWithTheAnswerAndReadBackWithTheConversation() throws Exception {
        rate(amara, conversation, answer, "{\"helpful\": true}").andExpect(status().isOk()).andExpect(jsonPath("$.helpful").value(true));

        assertThat(jdbc.queryForObject("SELECT helpful FROM messages WHERE message_id = ?", Boolean.class, answer)).isTrue();
        String messages = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Object>>read(messages, "$[?(@.messageId == " + answer + ")].helpful")).containsExactly(true);
        assertThat(JsonPath.<List<Object>>read(messages, "$[?(@.messageId == " + question + ")].helpful")).containsExactly((Object) null);
        // a "helpful" is not a gap
        assertThat(gaps("UNHELPFUL")).isZero();
    }

    @Test
    void aNotHelpfulAddsOneToTheGapLogAndChangingItBackTakesItOff() throws Exception {
        rate(amara, conversation, answer, "{\"helpful\": false}").andExpect(status().isOk());
        assertThat(gaps("UNHELPFUL")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT topic FROM gap_log WHERE kind = 'UNHELPFUL'", String.class)).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT kb_version FROM gap_log WHERE kind = 'UNHELPFUL'", String.class)).isEqualTo("0.21.0");

        // the same vote twice does not count twice
        rate(amara, conversation, answer, "{\"helpful\": false}").andExpect(status().isOk());
        assertThat(gaps("UNHELPFUL")).isEqualTo(1);

        rate(amara, conversation, answer, "{\"helpful\": true}").andExpect(status().isOk());
        assertThat(gaps("UNHELPFUL")).isZero();
        rate(amara, conversation, answer, "{\"helpful\": false}").andExpect(status().isOk());
        rate(amara, conversation, answer, "{\"helpful\": null}").andExpect(status().isOk()).andExpect(jsonPath("$.helpful").doesNotExist());
        assertThat(gaps("UNHELPFUL")).isZero();
        assertThat(jdbc.queryForObject("SELECT helpful FROM messages WHERE message_id = ?", Boolean.class, answer)).isNull();
    }

    @Test
    void theGapLogHoldsNoUserAndNoText() {
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'gap_log' "
                + "ORDER BY ordinal_position", String.class)).containsExactly("day", "kind", "topic", "kb_version", "count");
    }

    @Test
    void onlyAnAnswerBuiltFromSourcesCanBeRated() throws Exception {
        rate(amara, conversation, question, "{\"helpful\": true}").andExpect(status().isConflict());
        rate(amara, conversation, fixedReply, "{\"helpful\": true}").andExpect(status().isConflict());
        rate(amara, conversation, 999_999, "{\"helpful\": true}").andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages WHERE helpful IS NOT NULL", Integer.class)).isZero();
        assertThat(gaps("UNHELPFUL")).isZero();
    }

    @Test
    void aStudentCannotRateInAnotherStudentsConversation() throws Exception {
        rate(bola, conversation, answer, "{\"helpful\": false}").andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT helpful FROM messages WHERE message_id = ?", Boolean.class, answer)).isNull();
        assertThat(gaps("UNHELPFUL")).isZero();
    }

    @Test
    void anAnonymousCallerAndAnAdministratorAreRefused() throws Exception {
        mvc.perform(put("/api/conversations/" + conversation + "/messages/" + answer + "/feedback")
                .contentType(MediaType.APPLICATION_JSON).content("{\"helpful\": true}")).andExpect(status().isUnauthorized());
        rate(token("admin@test.local", "test-admin-password"), conversation, answer, "{\"helpful\": true}").andExpect(status().isForbidden());
    }

    @Test
    void theGapLogSurvivesADeletedStudentAndTheirVoteGoesWithTheirMessages() throws Exception {
        rate(amara, conversation, answer, "{\"helpful\": false}").andExpect(status().isOk());

        jdbc.update("DELETE FROM users WHERE email = 'amara@strathmore.edu'");

        // the vote went with the message; the count stays because it names no one
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isZero();
        assertThat(gaps("UNHELPFUL")).isEqualTo(1);
    }

    private String studentToken(String email) throws Exception {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        return token(email, "student-password");
    }

    private String token(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
