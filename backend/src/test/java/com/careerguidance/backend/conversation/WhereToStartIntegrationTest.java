package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.hamcrest.Matchers;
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
import com.careerguidance.backend.assistant.WhatNext;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Muiyuro's transcript of 2026-10-21 (where-to-start plan, §1), the part Phase 1 answers, through the real filter chain and
 * database with the stub encoder and model of {@link ConversationIntegrationTest}. After the four answers he gave, "okay now what?"
 * was refused as not covered and "what should i do now?" asked the four questions again. Now both get the answer built by rule from
 * the student's progress, with no model call, and the exploration is not restarted. The shallow questions and the unchanged careers
 * of the same transcript are Phase 2's (Decision 83).
 *
 * <p>Intent detection is on here, unlike in {@link ConversationIntegrationTest}: the answer depends on the keyword rule, which
 * runs before the vote. The stub encoder gives every text the same vector, so the vote is never confident and nothing else changes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, ConversationIntegrationTest.Stubs.class})
class WhereToStartIntegrationTest {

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

    @Autowired
    private ConversationIntegrationTest.StubEmbeddings embeddings;

    @Autowired
    private ConversationIntegrationTest.StubGeneration generation;

    private String student;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        bootstrap.run(null);
        User amara = User.newStudent("amara@strathmore.edu", Instant.now());
        amara.changePassword(passwordEncoder.encode("student-password"));
        users.save(amara);
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"amara@strathmore.edu\",\"password\":\"student-password\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        student = JsonPath.read(body, "$.accessToken");
        embeddings.dimensions = rules.dimensions();
        generation.calls.set(0);
        generation.behaviour = messages -> new Generation("A model answer.", "stop", 900, 12);
    }

    @Test
    void theTranscriptHasNoDeadEndAfterTheExplorationAndDoesNotRestartIt() throws Exception {
        String created = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"flow\": \"exploration\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.conversationId")).longValue();
        for (String answer : List.of("chess", "surveilance", "a purpose", "nothing")) {
            ask(id, answer).andExpect(status().isOk());
        }

        for (String vague : List.of("okay now what?", "what should i do now?")) {
            ask(id, vague).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").value(Matchers.startsWith(WhatNext.AFTER_EXPLORATION)))
                    .andExpect(jsonPath("$.content").value(Matchers.not(Matchers.containsString("What kinds of activities do you enjoy"))))
                    // the student has no profile, so the first button sets it up (item J2's first rule)
                    .andExpect(jsonPath("$.actions[0].kind").value("START"))
                    .andExpect(jsonPath("$.actions[0].target").value("ONBOARDING"))
                    .andExpect(jsonPath("$.retrievedFrom").isEmpty());
        }

        assertThat(generation.calls.get()).as("no model call anywhere on this path").isZero();
        assertThat(jdbc.queryForObject("SELECT state->>'flow' FROM conversations WHERE conversation_id = ?", String.class, id))
                .as("the exploration is not entered again").isEqualTo("guidance");
        assertThat(jdbc.queryForObject("SELECT state->>'ended' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("exploration");
    }

    private ResultActions ask(long conversation, String question) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + student).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + question + "\"}"));
    }
}
