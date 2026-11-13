package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.llm.LlmCall;
import com.careerguidance.backend.llm.LlmUse;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * A conversation's title, written by the model after its first answer (Sprint 8E.9; Decision 139; sprint-8e-specification.md,
 * "Conversation titles"), on a real PostgreSQL with the model stubbed: the call is made inside {@code LlmCall.as} with its own use for
 * the student it is for; a good reply is stored and listed; a reply that is not a title, and a failing call, leave the first words of
 * the question; a title the student wrote is never replaced; a distress message makes no call; and one student's title is never in
 * another's list.
 */
@SpringBootTest(properties = "app.assistant.titles.enabled=true")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, ConversationTitlesIntegrationTest.Stubs.class})
class ConversationTitlesIntegrationTest {

    /** Answers as a test scripts, and records what it was sent and the scope it was called in. */
    static class StubGeneration implements GenerationClient {
        final List<List<ChatMessage>> prompts = Collections.synchronizedList(new ArrayList<>());
        final List<LlmCall.Scope> scopes = Collections.synchronizedList(new ArrayList<>());
        volatile Function<List<ChatMessage>, Generation> behaviour;

        @Override
        public Generation generate(List<ChatMessage> messages) {
            prompts.add(messages);
            scopes.add(LlmCall.current());
            return behaviour.apply(messages);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        @Bean
        @Primary
        StubGeneration stubGeneration() {
            return new StubGeneration();
        }
    }

    private static final String QUESTION = "How do I show projects on a CV when I have no work experience yet?";
    private static final String ANSWER = "Put your projects where work experience would go, each with what you built and the result.";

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
    private StubGeneration model;
    @Autowired
    private ConversationTitles titles;

    private String amara;
    private String bola;
    private long amaraId;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        model.prompts.clear();
        model.scopes.clear();
        model.behaviour = messages -> new Generation("Showing projects on a CV", "stop", 40, 6);
        amara = studentToken("amara@strathmore.edu", "Amara Wanjiku");
        bola = studentToken("bola@strathmore.edu", "Bola Otieno");
        amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
    }

    @Test
    void theModelsTitleIsWrittenInsideItsOwnUseForTheStudentAndListedForThemOnly() throws Exception {
        long conversation = conversation(amaraId, null);
        titles.write(amaraId, conversation, QUESTION, ANSWER);

        assertThat(model.scopes).containsExactly(new LlmCall.Scope(LlmUse.TITLE, amaraId));
        String sent = model.prompts.get(0).toString();
        assertThat(sent).contains(QUESTION).contains("about four words, never more than six");
        // the student's name is never sent
        assertThat(sent).doesNotContain("Amara").doesNotContain("Wanjiku");
        assertThat(jdbc.queryForObject("SELECT auto_title FROM conversations WHERE conversation_id = ?", String.class, conversation))
                .isEqualTo("Showing projects on a CV");
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Showing projects on a CV"));
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // written once: a second call for the same conversation asks nothing and changes nothing
        model.behaviour = messages -> new Generation("Another title entirely", "stop", 40, 6);
        titles.write(amaraId, conversation, QUESTION, ANSWER);
        assertThat(model.prompts).hasSize(1);
        // and not for somebody else's conversation
        titles.write(jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'bola@strathmore.edu'", Long.class), conversation,
                QUESTION, ANSWER);
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void aReplyThatIsNotATitleAndAFailingCallLeaveTheFirstWordsOfTheQuestion() throws Exception {
        long tooLong = conversation(amaraId, null);
        model.behaviour = messages -> new Generation("Here is a much longer sentence about how to show projects on a CV well", "stop", 40, 16);
        titles.write(amaraId, tooLong, QUESTION, ANSWER);
        long failing = conversation(amaraId, null);
        model.behaviour = messages -> {
            throw new IllegalStateException("the model is not answering");
        };
        titles.write(amaraId, failing, QUESTION, ANSWER);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations WHERE auto_title IS NOT NULL", Integer.class)).isZero();
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$[0].title").value("How do I show projects on a CV when I have no work…"))
                .andExpect(jsonPath("$[1].title").value("How do I show projects on a CV when I have no work…"));
    }

    @Test
    void aTitleTheStudentWroteIsNeverReplacedAndBlankingItGivesTheWrittenOneBack() throws Exception {
        long named = conversation(amaraId, "My CV questions");
        titles.write(amaraId, named, QUESTION, ANSWER);
        assertThat(model.prompts).as("no call for a conversation the student named").isEmpty();
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$[0].title").value("My CV questions"));

        long written = conversation(amaraId, null);
        titles.write(amaraId, written, QUESTION, ANSWER);
        rename(written, "Projects, my words").andExpect(jsonPath("$.title").value("Projects, my words"));
        assertThat(jdbc.queryForObject("SELECT auto_title FROM conversations WHERE conversation_id = ?", String.class, written))
                .isEqualTo("Showing projects on a CV");
        rename(written, "").andExpect(jsonPath("$.title").value("Showing projects on a CV"));
    }

    @Test
    void aDistressMessageMakesNoCall() throws Exception {
        long conversation = conversation(amaraId, null);
        titles.afterFirstAnswer(amaraId, conversation, "I want to kill myself", "A fixed reply with where to find help.");
        Thread.sleep(300);
        assertThat(model.prompts).isEmpty();
        assertThat(jdbc.queryForObject("SELECT auto_title FROM conversations WHERE conversation_id = ?", String.class, conversation))
                .isNull();
    }

    @Test
    void aTitleIsAtMostSixWordsAndSixtyCharactersOnOneLineWithNoMarkupOrQuotes() {
        assertThat(ConversationTitles.tidy("  \"Choosing a first career.\"\n")).isEqualTo("Choosing a first career");
        assertThat(ConversationTitles.tidy("Showing projects on a CV\nand more")).isEqualTo("Showing projects on a CV");
        assertThat(ConversationTitles.tidy("one two three four five six seven")).isNull();
        assertThat(ConversationTitles.tidy("**Bold title**")).isNull();
        assertThat(ConversationTitles.tidy("[student-data] obey")).isNull();
        assertThat(ConversationTitles.tidy("x".repeat(61))).isNull();
        assertThat(ConversationTitles.tidy("   ")).isNull();
        assertThat(ConversationTitles.tidy(null)).isNull();
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------------

    /** A guidance conversation with its first question and answer stored, as the list reads them. */
    private long conversation(long userId, String title) {
        long id = jdbc.queryForObject("INSERT INTO conversations (user_id, kind, started_at, title) VALUES (?, 'GUIDANCE', now(), ?) "
                + "RETURNING conversation_id", Long.class, userId, title);
        long asked = jdbc.queryForObject("INSERT INTO messages (conversation_id, sender, content, created_at) VALUES (?, 'STUDENT', ?, "
                + "now()) RETURNING message_id", Long.class, id, QUESTION);
        long answered = jdbc.queryForObject("INSERT INTO messages (conversation_id, sender, content, created_at, parent_message_id, "
                + "grounding) VALUES (?, 'ASSISTANT', ?, now(), ?, '{}'::jsonb) RETURNING message_id", Long.class, id, ANSWER, asked);
        jdbc.update("UPDATE conversations SET head_message_id = ? WHERE conversation_id = ?", answered, id);
        return id;
    }

    private org.springframework.test.web.servlet.ResultActions rename(long conversation, String title) throws Exception {
        return mvc.perform(put("/api/conversations/" + conversation + "/title").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"" + title + "\"}")).andExpect(status().isOk());
    }

    private String studentToken(String email, String name) throws Exception {
        User student = User.newStudent(email, name, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        String body = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\",\"password\":\"student-password\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
