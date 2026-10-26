package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
import com.careerguidance.backend.conversation.GenerationClient;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Memory end to end (items M1 to M3; Decision 80), through the real filter chain and the real database, with the encoder and
 * the model stubbed. It proves the cases that protect real people (design record Part 11): a student's notes are theirs alone,
 * in the panel and in the prompt, and the administrator is refused the panel; nothing is kept without their click; switching
 * memory off deletes it; FR-10's deletion removes notes and summaries and leaves the curated data; an extracted note is used
 * only once kept; a student with memory off gets no summary (S1). And it walks M1 and M2 once each.
 */
@SpringBootTest(properties = "app.assistant.prompt.history-tokens=1000")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, MemoryIntegrationTest.Stubs.class})
class MemoryIntegrationTest {

    /** Every question lands on axis 0, so every question is covered by the planted passages. */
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

    /** Answers as the chat model, the summariser or the extractor, by the instructions it is sent; records every prompt. */
    static class StubGeneration implements GenerationClient {
        final List<List<ChatMessage>> prompts = Collections.synchronizedList(new ArrayList<>());

        @Override
        public Generation generate(List<ChatMessage> messages) {
            prompts.add(messages);
            String system = messages.get(0).content();
            if (system.equals(RollingSummary.INSTRUCTIONS)) {
                return new Generation("The student asked about CVs and said they live in Kisumu.", "stop", 300, 15);
            }
            if (system.equals(MemoryExtraction.INSTRUCTIONS)) {
                return new Generation("- Wants to work in Mombasa", "stop", 300, 8);
            }
            return new Generation("Start with your contact details.", "stop", 900, 12);
        }

        String lastChatSystem() {
            for (int i = prompts.size() - 1; i >= 0; i--) {
                String system = prompts.get(i).get(0).content();
                if (!system.equals(RollingSummary.INSTRUCTIONS) && !system.equals(MemoryExtraction.INSTRUCTIONS)) {
                    return system;
                }
            }
            return null;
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
        StubGeneration stubGeneration() {
            return new StubGeneration();
        }

        @Bean
        @Primary
        com.careerguidance.backend.conversation.StubChatModel stubChatModel() {
            return new com.careerguidance.backend.conversation.StubChatModel();
        }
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
    private AdministratorBootstrap bootstrap;
    @Autowired
    private RetrievalRules rules;
    @Autowired
    private StubEmbeddings embeddings;
    @Autowired
    private StubGeneration generation;
    @Autowired
    private com.careerguidance.backend.conversation.StubChatModel chat;
    @Autowired
    private MemoryStore memory;
    @Autowired
    private RollingSummary summaries;
    @Autowired
    private MemoryExtraction extraction;

    private String amara;
    private String brian;
    private long amaraId;
    private long brianId;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        brian = studentToken("brian@strathmore.edu");
        amaraId = idOf("amara@strathmore.edu");
        brianId = idOf("brian@strathmore.edu");
        embeddings.dimensions = rules.dimensions();
        generation.prompts.clear();
        chat.reset();
        for (int i = 1; i <= 6; i++) {
            jdbc.update("INSERT INTO career_records (career_id, kesco_code, title, description, required_skills, "
                    + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version) "
                    + "VALUES (?, '2512-12', ?, 'd', 's', 'f', 'i', 'r', false, false, 'active', 'test')",
                    "C00" + i, "Career " + i);
        }
        plant("cv-content#what-a-cv-is-for#0", "cv-content", 0.9);
        plant("star-method#the-star-method#0", "star-method", 0.7);
    }

    // ---- the panel: the caller's own notes only, kept only on their click -------------------------------------------------------

    @Test
    void aNoteIsKeptOnlyByItsOwnersClickAndNoOtherStudentCanSeeOrDeleteIt() throws Exception {
        assertThat(memory.switchedOn(amaraId)).as("an account created after V10 has memory on").isTrue();
        long id = ((Number) JsonPath.read(mvc.perform(post("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\": \"I want to work in Mombasa\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id")).longValue();

        mvc.perform(get("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.notes[0].content").value("I want to work in Mombasa"))
                .andExpect(jsonPath("$.notes[0].kind").value("STATED"));
        mvc.perform(get("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian)).andExpect(status().isOk())
                .andExpect(jsonPath("$.notes").isEmpty());
        mvc.perform(delete("/api/memory/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + brian))
                .andExpect(status().isNotFound());
        assertThat(memory.list(amaraId)).hasSize(1);

        mvc.perform(delete("/api/memory/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isNoContent());
        assertThat(memory.list(amaraId)).isEmpty();
    }

    @Test
    void theAdministratorIsRefusedThePanelAndCanNeitherReadNorDeleteAStudentsNotes() throws Exception {
        memory.remember(amaraId, "I want to work in Mombasa");
        String admin = signIn("admin@test.local", "test-admin-password");

        mvc.perform(get("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/memory/" + memory.list(amaraId).get(0).id()).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isForbidden());
        assertThat(memory.list(amaraId)).hasSize(1);
    }

    @Test
    void switchingMemoryOffDeletesEveryNoteAndNothingIsWrittenOrKeptWhileItIsOff() throws Exception {
        memory.noteCareer(amaraId, MemoryStore.Topic.LOOKED_AT, "C001");
        memory.remember(amaraId, "I prefer fieldwork");

        mvc.perform(put("/api/memory/switch").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\": false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.notes").isEmpty());
        memory.noteCareer(amaraId, MemoryStore.Topic.CV_REVIEWED, "C002");
        mvc.perform(post("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\": \"I like design\"}"))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_memory WHERE user_id = ?", Integer.class, amaraId)).isZero();
    }

    @Test
    void aCareerLookedAtAgainRefreshesOneNoteOnlyTheLatestFiveAreKeptAndWelcomeBackNamesTheLatest() throws Exception {
        for (int i = 1; i <= 6; i++) {
            memory.noteCareer(amaraId, MemoryStore.Topic.LOOKED_AT, "C00" + i);
        }
        memory.noteCareer(amaraId, MemoryStore.Topic.LOOKED_AT, "C003");

        assertThat(memory.list(amaraId)).extracting(n -> n.content())
                .containsExactly("Looked at Career 3", "Looked at Career 6", "Looked at Career 5", "Looked at Career 4",
                        "Looked at Career 2");
        mvc.perform(get("/api/conversations/starters").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.welcome").value("Welcome back. Last time you were looking at Career 3."));
        mvc.perform(get("/api/conversations/starters").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian))
                .andExpect(jsonPath("$.welcome").doesNotExist());
    }

    // ---- the prompt: a student's notes reach only their own prompt (Part 11, case b) ------------------------------------------

    @Test
    void aStudentsNotesReachTheirOwnPromptAndNeverAnotherStudents() throws Exception {
        memory.remember(amaraId, "I want to work in Mombasa");

        ask(amara, start(amara), "What goes in a CV?");
        String amarasRules = chat.lastSystem();
        ask(brian, start(brian), "What goes in a CV?");
        String briansRules = chat.lastSystem();

        assertThat(amarasRules).contains("[notes]\n- The student said: I want to work in Mombasa\n[/notes]");
        assertThat(briansRules).doesNotContain("[notes]").doesNotContain("Mombasa");
    }

    @Test
    void aNoteWrittenDuringAConversationWaitsForTheNextOneAndADeletedNoteLeavesThePromptAtOnce() throws Exception {
        long first = start(amara);
        ask(amara, first, "What goes in a CV?");
        long id = memory.remember(amaraId, "I want to work in Mombasa").orElseThrow().id();

        ask(amara, first, "And on the second page?");
        assertThat(chat.lastSystem()).as("the notes were chosen at the first turn").doesNotContain("[notes]");

        long second = start(amara);
        ask(amara, second, "What goes in a CV?");
        assertThat(chat.lastSystem()).contains("Mombasa");
        memory.delete(amaraId, id);
        ask(amara, second, "And on the second page?");
        assertThat(chat.lastSystem()).doesNotContain("Mombasa");
    }

    // ---- FR-10: the deletion removes notes and summaries and leaves the curated data ------------------------------------------

    @Test
    void deletingAStudentRemovesTheirNotesAndSummariesAndLeavesTheCuratedData() throws Exception {
        memory.remember(amaraId, "I want to work in Mombasa");
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        jdbc.update("INSERT INTO conversation_summaries (conversation_id, through, content, created_at) VALUES (?, 1, 's', now())",
                conversation);
        memory.remember(brianId, "I like ships");

        jdbc.update("DELETE FROM users WHERE user_id = ?", amaraId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_memory WHERE user_id = ?", Integer.class, amaraId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversation_summaries", Integer.class)).isZero();
        assertThat(memory.list(brianId)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isEqualTo(2);
    }

    // ---- M1: the summary covers the turns the prompt drops, from the student's own words --------------------------------------

    /**
     * Decision 92(c): a guidance turn keeps its earlier turns within a token budget (1,000 here, so a few turns pass it) and, when
     * the oldest go, the summary of them is written then, from the student's own messages, and enters the prompt.
     */
    @Test
    void theSummaryIsWrittenFromTheStudentsMessagesWhenTheirTurnsAreDroppedAndEntersThePrompt() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "Question 1 about CVs, I live in Kisumu");
        assertThat(chat.lastSystem()).as("nothing dropped yet").doesNotContain("[summary]");
        int turn = 1;
        while (!chat.lastSystem().contains("[summary]") && turn < 30) {
            turn++;
            ask(amara, conversation, "Question " + turn + " about CVs");
        }

        assertThat(chat.lastSystem()).contains("[summary]\nThe student asked about CVs and said they live in Kisumu.\n[/summary]");
        List<ChatMessage> summariser = generation.prompts.stream()
                .filter(p -> p.get(0).content().equals(RollingSummary.INSTRUCTIONS)).findFirst().orElseThrow();
        assertThat(summariser.get(1).content()).contains("1. Question 1 about CVs, I live in Kisumu")
                .as("never the assistant's answers").doesNotContain("Start with your contact details");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversation_summaries", Integer.class)).isEqualTo(1);
    }

    @Test
    void aStudentWithMemoryOffGetsNoSummaryWrittenOrShownAsAnAccountFromBeforeV10Would() throws Exception {
        jdbc.update("UPDATE users SET memory_enabled = FALSE WHERE user_id = ?", amaraId);
        long conversation = start(amara);
        for (int turn = 1; turn <= 3; turn++) {
            ask(amara, conversation, "Question " + turn + " about CVs, I live in Kisumu");
        }

        summaries.summarise(amaraId, conversation, 3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversation_summaries", Integer.class)).isZero();
        assertThat(generation.prompts).noneMatch(p -> p.get(0).content().equals(RollingSummary.INSTRUCTIONS));

        // a summary left from before the switch went off stays with the conversation but is not read
        jdbc.update("INSERT INTO conversation_summaries (conversation_id, through, content, created_at) VALUES (?, 3, ?, now())",
                conversation, "The student said they live in Kisumu.");
        for (int turn = 4; turn <= 8; turn++) {
            ask(amara, conversation, "Question " + turn + " about CVs");
        }
        assertThat(chat.lastSystem()).doesNotContain("[summary]").doesNotContain("Kisumu.");
    }

    // ---- M2: an extracted note is pending, unused until the student keeps it ---------------------------------------------------

    @Test
    void anExtractedNoteIsPendingAndReachesAPromptOnlyAfterTheStudentKeepsIt() throws Exception {
        long finished = start(amara);
        ask(amara, finished, "I would love to work in Mombasa one day");

        extraction.extract(amaraId, finished);

        String panel = mvc.perform(get("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.notes[0].content").value("Wants to work in Mombasa"))
                .andExpect(jsonPath("$.notes[0].pending").value(true)).andReturn().getResponse().getContentAsString();
        ask(amara, start(amara), "What goes in a CV?");
        assertThat(chat.lastSystem()).doesNotContain("Mombasa");

        long id = ((Number) JsonPath.read(panel, "$.notes[0].id")).longValue();
        mvc.perform(post("/api/memory/" + id + "/keep").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/memory/" + id + "/keep").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isNoContent());
        ask(amara, start(amara), "What goes in a CV?");
        assertThat(chat.lastSystem()).contains("[notes]\n- Wants to work in Mombasa\n[/notes]");
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------------

    private void plant(String key, String documentId, double cosine) {
        float[] v = new float[rules.dimensions()];
        v[0] = (float) cosine;
        v[1] = (float) Math.sqrt(1 - cosine * cosine);
        jdbc.update("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                + "VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS vector))", key, documentId, "text of " + key,
                "{\"document_title\": \"" + documentId + "\"}", KnowledgeBaseImporter.vectorLiteral(v));
    }

    private long start(String token) throws Exception {
        String body = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.conversationId")).longValue();
    }

    private void ask(String token, long conversation, String question) throws Exception {
        mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + question + "\"}")).andExpect(status().isOk());
    }

    private long idOf(String email) {
        return jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, email);
    }

    private String studentToken(String email) throws Exception {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        return signIn(email, "student-password");
    }

    private String signIn(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
