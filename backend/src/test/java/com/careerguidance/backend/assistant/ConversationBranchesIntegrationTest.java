package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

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
import com.careerguidance.backend.conversation.ChatModel.Round;
import com.careerguidance.backend.conversation.StubChatModel;
import com.careerguidance.backend.conversation.TurnStops;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.llm.StopSignal;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Sprint 8B, item 8B.1 (E3; Decision 100(i); {@code e3-conversation-branches-plan.md} §9 steps 2 to 6): editing, regenerating,
 * switching and stopping, through the real security chain and PostgreSQL, with the model, the summariser and the memory job's model
 * stubbed (AGENTS.md §8). The done-when line of Sprint 8B is held here: <b>a withdrawn branch's words reach no reader</b>. A sentence
 * is said only on a branch the student then edits away, and every reader the plan names is checked for it: the next prompts, the
 * rolling summary's input, the memory job's input, the waiting suggestions, the recap and "Welcome back".
 *
 * <p>Shares {@link MemoryIntegrationTest}'s stubs and settings (a 1,000-token history, so summaries are written within a few turns),
 * so both run in one application context.
 */
@SpringBootTest(properties = "app.assistant.prompt.history-tokens=1000")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, MemoryIntegrationTest.Stubs.class})
class ConversationBranchesIntegrationTest {

    /** Said only on the branch the student withdraws. */
    static final String WITHDRAWN = "lighthouse keeper in Lamu";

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
    private MemoryIntegrationTest.StubEmbeddings embeddings;
    @Autowired
    private MemoryIntegrationTest.StubGeneration generation;
    @Autowired
    private StubChatModel chat;
    @Autowired
    private MemoryIntegrationTest.StubMemoryModel memoryModel;
    @Autowired
    private MemoryIntegrationTest.InlineBackgroundWork background;
    @Autowired
    private ConversationDigest digest;
    @Autowired
    private TurnStops stops;

    private String amara;
    private String brian;
    private long amaraId;

    @BeforeEach
    void setUp() throws Exception {
        background.inline.set(false);
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        brian = studentToken("brian@strathmore.edu");
        amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
        embeddings.dimensions = rules.dimensions();
        generation.prompts.clear();
        memoryModel.prompts.clear();
        memoryModel.reply = "{\"summary\": \"\", \"items\": [], \"welcome\": \"\", \"follow_ups\": []}";
        chat.reset();
        for (int i = 1; i <= 3; i++) {
            jdbc.update("INSERT INTO career_records (career_id, kesco_code, title, description, required_skills, "
                    + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version) "
                    + "VALUES (?, '2512-12', ?, 'd', 's', 'f', 'i', 'r', false, false, 'active', 'test')", "C00" + i, "Career " + i);
        }
        plant("cv-content#what-a-cv-is-for#0", "cv-content", 0.9);
    }

    // ---- the path, and versions -------------------------------------------------------------------------------------------------

    @Test
    void anEditAnswersFromTheEditPointKeepsTheOldVersionAndTheArrowsSwitchBackToItWithEverythingAfterIt() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        ask(amara, conversation, "How long should it be?");
        ask(amara, conversation, "Should I add a photo?");
        long second = messageId(amara, conversation, 2);

        edit(amara, conversation, second, "Which order should the sections go in?").andExpect(status().isOk());

        String shown = messages(amara, conversation);
        assertThat(JsonPath.<List<String>>read(shown, "$[*].content")).hasSize(4);
        assertThat(JsonPath.<String>read(shown, "$[2].content")).isEqualTo("Which order should the sections go in?");
        assertThat(JsonPath.<Integer>read(shown, "$[2].version")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(shown, "$[2].versions")).isEqualTo(2);
        assertThat(((Number) JsonPath.read(shown, "$[2].previousVersionId")).longValue()).isEqualTo(second);
        assertThat(shown).doesNotContain("Should I add a photo?");
        assertThat(JsonPath.<Boolean>read(shown, "$[3].regenerable")).isTrue();
        assertThat(JsonPath.<Boolean>read(shown, "$[0].regenerable")).isFalse();
        assertThat(listTitle(amara)).isEqualTo("What goes in a CV?");

        mvc.perform(put("/api/conversations/" + conversation + "/head").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"messageId\": " + second + "}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[2].content").value("How long should it be?"))
                .andExpect(jsonPath("$[4].content").value("Should I add a photo?"))
                .andExpect(jsonPath("$[2].version").value(1))
                .andExpect(jsonPath("$[2].versions").value(2));
    }

    @Test
    void editingTheFirstQuestionRenamesTheConversationAndARegenerationIsAnotherVersionOfTheAnswer() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        long first = messageId(amara, conversation, 0);
        edit(amara, conversation, first, "How do I write a cover letter?").andExpect(status().isOk());
        assertThat(listTitle(amara)).isEqualTo("How do I write a cover letter?");

        long answer = messageId(amara, conversation, 1);
        int calls = chat.calls.get();
        chat.behaviour = StubChatModel.script(Round.answer("A second answer."));
        mvc.perform(post("/api/conversations/" + conversation + "/messages/" + answer + "/regenerate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("A second answer."));
        assertThat(chat.calls.get()).as("a regeneration is a full turn").isGreaterThan(calls);
        assertThat(String.valueOf(chat.prompts.getLast())).contains("How do I write a cover letter?");
        String shown = messages(amara, conversation);
        assertThat(JsonPath.<Integer>read(shown, "$.length()")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(shown, "$[1].versions")).isEqualTo(2);

        mvc.perform(post("/api/conversations/" + conversation + "/messages/" + first + "/regenerate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isConflict());
        long question = messageId(amara, conversation, 0);
        edit(amara, conversation, messageId(amara, conversation, 1), "An answer is not mine to edit").andExpect(status().isConflict());
        assertThat(question).isNotEqualTo(first);
    }

    @Test
    void aMessageHasAtMostTenVersions() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "Version 1");
        for (int version = 2; version <= 10; version++) {
            edit(amara, conversation, messageId(amara, conversation, 0), "Version " + version).andExpect(status().isOk());
        }
        edit(amara, conversation, messageId(amara, conversation, 0), "Version 11").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This message already has 10 versions, the most it can have."));
    }

    // ---- state per turn ---------------------------------------------------------------------------------------------------------

    @Test
    void editingTheQuestionThatPutACareerInFocusLeavesItOutAndSwitchingBackBringsItBack() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        chat.behaviour = StubChatModel.script(Round.calls(StubChatModel.call("c1", "get_career", "{\"career\": \"C001\"}")),
                Round.answer("Career 1 is about this."));
        ask(amara, conversation, "Tell me about Career 1");
        assertThat(focus(conversation)).isEqualTo("C001");
        long focused = messageId(amara, conversation, 2);

        chat.reset();
        edit(amara, conversation, focused, "What else goes in a CV?").andExpect(status().isOk());
        assertThat(focus(conversation)).as("the new branch starts from the state before the edited question").isNull();

        mvc.perform(put("/api/conversations/" + conversation + "/head").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"messageId\": " + focused + "}")).andExpect(status().isOk());
        assertThat(focus(conversation)).as("the branch as the student left it").isEqualTo("C001");
    }

    // ---- the leak test: a withdrawn branch's words reach no reader ---------------------------------------------------------------

    @Test
    void wordsSaidOnlyOnAWithdrawnBranchReachNoPromptSuggestionRecapOrGreeting() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        ask(amara, conversation, "My secret plan is to become a " + WITHDRAWN);
        memoryModel.reply = """
                {"summary": "The student asked about CVs and wants to be a %s.",
                 "items": [{"action": "ADD", "kind": "GOAL", "text": "Wants to be a %s", "replaces": 0}],
                 "welcome": "Last time you told me about becoming a %s.", "follow_ups": []}""".formatted(WITHDRAWN, WITHDRAWN, WITHDRAWN);
        digest.digest(amaraId, conversation);
        assertThat(count("SELECT count(*) FROM student_facts WHERE user_id = ? AND status = 'PENDING'", amaraId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT recap FROM conversations WHERE conversation_id = ?", String.class, conversation))
                .contains(WITHDRAWN);
        assertThat(count("SELECT count(*) FROM student_welcome WHERE user_id = ?", amaraId)).isEqualTo(1);

        int promptsBefore = chat.prompts.size();
        edit(amara, conversation, messageId(amara, conversation, 2), "I want to become a nurse").andExpect(status().isOk());
        ask(amara, conversation, "What should my CV say?");

        // the prompts of the edited turn and of the turn after it
        assertThat(String.valueOf(chat.prompts.subList(promptsBefore, chat.prompts.size()))).doesNotContain(WITHDRAWN);
        // what memory wrote from the conversation is taken back at the edit
        assertThat(count("SELECT count(*) FROM student_facts WHERE user_id = ? AND status = 'PENDING'", amaraId)).isZero();
        assertThat(jdbc.queryForObject("SELECT recap FROM conversations WHERE conversation_id = ?", String.class, conversation)).isNull();
        assertThat(count("SELECT count(*) FROM student_welcome WHERE user_id = ?", amaraId)).isZero();
        mvc.perform(get("/api/conversations/starters").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain(WITHDRAWN));

        // the memory job reads the shown path again, and only it
        memoryModel.prompts.clear();
        memoryModel.reply = "{\"summary\": \"The student asked about CVs and nursing.\", \"items\": [], \"welcome\": \"\", \"follow_ups\": []}";
        digest.digest(amaraId, conversation);
        assertThat(memoryModel.prompts).hasSize(1);
        assertThat(String.valueOf(memoryModel.prompts.getFirst())).contains("I want to become a nurse").contains("What goes in a CV?")
                .doesNotContain(WITHDRAWN);
        // and the next conversation's prompt carries the new recap, never the old one
        long next = start(amara);
        ask(amara, next, "Hello again");
        assertThat(chat.lastSystem()).doesNotContain(WITHDRAWN);
    }

    @Test
    void afterAnEditInALongConversationTheRollingSummaryIsWrittenFromTheNewPathOnly() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "Question 1 about CVs");
        ask(amara, conversation, "Question 2 about CVs");
        ask(amara, conversation, "Question 3: I dream of being a " + WITHDRAWN);
        int turn = 3;
        while (!String.valueOf(generation.prompts).contains(WITHDRAWN) && turn < 40) {
            turn++;
            ask(amara, conversation, "Question " + turn + " about CVs");
        }
        assertThat(String.valueOf(generation.prompts)).as("the old branch's summary read the withdrawn turn").contains(WITHDRAWN);

        int summariesBefore = generation.prompts.size();
        edit(amara, conversation, messageId(amara, conversation, 4), "Question 3: I want to be a nurse").andExpect(status().isOk());
        for (int more = 4; more <= 30 && generation.prompts.size() == summariesBefore; more++) {
            ask(amara, conversation, "Question " + more + " about nursing CVs");
        }
        assertThat(generation.prompts.size()).as("a summary was written on the new path").isGreaterThan(summariesBefore);
        assertThat(String.valueOf(generation.prompts.subList(summariesBefore, generation.prompts.size()))).doesNotContain(WITHDRAWN);
        assertThat(chat.lastSystem()).doesNotContain(WITHDRAWN);
    }

    // ---- Stop -------------------------------------------------------------------------------------------------------------------

    @Test
    void aStoppedAnswerKeepsWhatWasWrittenCheckedAndMarkedStoppedAndCanBeRegenerated() throws Exception {
        long conversation = start(amara);
        chat.behaviour = messages -> {
            // the student presses Stop while the first words are written; the model client notices on its next line
            stops.stop(amaraId, conversation);
            StopSignal.check("Start with your contact details [1]. Then a degree costs KSh 120,000 a year");
            return Round.answer("never reached");
        };
        mvc.perform(post("/api/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"What goes in a CV?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("120,000"))))
                // the reply itself says so, as the stream's last event does (found on the real-model pass)
                .andExpect(jsonPath("$.stopped").value(true)).andExpect(jsonPath("$.regenerable").value(true));
        String shown = messages(amara, conversation);
        assertThat(JsonPath.<Boolean>read(shown, "$[1].stopped")).isTrue();
        assertThat(JsonPath.<Boolean>read(shown, "$[1].regenerable")).isTrue();
        assertThat(JsonPath.<List<?>>read(shown, "$[1].actions")).isEmpty();

        chat.behaviour = messages -> {
            stops.stop(amaraId, conversation);
            StopSignal.check("");
            return Round.answer("never reached");
        };
        mvc.perform(post("/api/conversations/" + conversation + "/messages/" + messageId(amara, conversation, 1) + "/regenerate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(AssistantTurn.STOPPED_BEFORE));
        // a Stop in another conversation, or with nothing running, changes nothing
        mvc.perform(post("/api/conversations/" + conversation + "/stop").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isNoContent());
    }

    // ---- delete, rename, titles -------------------------------------------------------------------------------------------------

    @Test
    void deletingAConversationRemovesItsMessagesSummariesAndWaitingSuggestionsAndKeepsWhatWasKept() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "I want to work in Mombasa");
        memoryModel.reply = """
                {"summary": "The student wants to work in Mombasa.",
                 "items": [{"action": "ADD", "kind": "GOAL", "text": "Wants to work in Mombasa", "replaces": 0},
                           {"action": "ADD", "kind": "INTEREST", "text": "Enjoys maps", "replaces": 0}],
                 "welcome": "Welcome back.", "follow_ups": []}""";
        digest.digest(amaraId, conversation);
        long kept = jdbc.queryForObject("SELECT fact_id FROM student_facts WHERE user_id = ? AND content = 'Enjoys maps'", Long.class,
                amaraId);
        mvc.perform(post("/api/memory/" + kept + "/keep").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().is2xxSuccessful());

        mvc.perform(delete("/api/conversations/" + conversation).header(HttpHeaders.AUTHORIZATION, "Bearer " + brian))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/conversations/" + conversation).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM messages WHERE conversation_id = ?", conversation)).isZero();
        assertThat(count("SELECT count(*) FROM conversations WHERE conversation_id = ?", conversation)).isZero();
        assertThat(count("SELECT count(*) FROM student_welcome WHERE user_id = ?", amaraId)).isZero();
        assertThat(count("SELECT count(*) FROM student_facts WHERE user_id = ? AND status = 'PENDING'", amaraId)).isZero();
        assertThat(count("SELECT count(*) FROM student_facts WHERE user_id = ? AND status = 'KEPT' AND content = 'Enjoys maps'", amaraId))
                .isEqualTo(1);
    }

    @Test
    void aConversationIsRenamedByItsOwnerOnlyAndOneAButtonStartedIsTitledByWhatItStarted() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        rename(brian, conversation, "Mine").andExpect(status().isNotFound());
        rename(amara, conversation, "My CV questions").andExpect(status().isOk()).andExpect(jsonPath("$.title").value("My CV questions"));
        assertThat(listTitle(amara)).isEqualTo("My CV questions");
        rename(amara, conversation, "x".repeat(61)).andExpect(status().isBadRequest());
        rename(amara, conversation, "  ").andExpect(status().isOk());
        assertThat(listTitle(amara)).isEqualTo("What goes in a CV?");

        mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"flow\": \"onboarding\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Setting up my profile"));
        assertThat(listTitle(amara)).isEqualTo("Setting up my profile");
    }

    @Test
    void aConversationWithNoMessageIsNotListedUntilAQuestionIsAskedInIt() throws Exception {
        long empty = start(amara);
        assertThat(listSize(amara)).isZero();
        // it is still the student's: the question can be asked in it, and then it is listed
        ask(amara, empty, "What goes in a CV?");
        assertThat(listSize(amara)).isEqualTo(1);
        start(amara);
        assertThat(listSize(amara)).isEqualTo(1);
        // a flow's conversation begins with the assistant's first message, so it is listed at once
        mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"flow\": \"onboarding\"}")).andExpect(status().isCreated());
        assertThat(listSize(amara)).isEqualTo(2);
    }

    // ---- authorisation ----------------------------------------------------------------------------------------------------------

    @Test
    void anotherStudentCanNeitherEditRegenerateSwitchNorStopAConversationNorReachItsMessagesFromTheirOwn() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "What goes in a CV?");
        long question = messageId(amara, conversation, 0);
        long answer = messageId(amara, conversation, 1);

        edit(brian, conversation, question, "Taken over").andExpect(status().isNotFound());
        mvc.perform(post("/api/conversations/" + conversation + "/messages/" + answer + "/regenerate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + brian)).andExpect(status().isNotFound());
        mvc.perform(put("/api/conversations/" + conversation + "/head").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian)
                .contentType(MediaType.APPLICATION_JSON).content("{\"messageId\": " + question + "}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/conversations/" + conversation + "/stop").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian))
                .andExpect(status().isNotFound());

        // naming Amara's message from Brian's own conversation reaches nothing of hers
        long his = start(brian);
        ask(brian, his, "Hello");
        edit(brian, his, question, "Taken over").andExpect(status().isConflict());
        mvc.perform(post("/api/conversations/" + his + "/messages/" + answer + "/regenerate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + brian)).andExpect(status().isConflict());
        mvc.perform(put("/api/conversations/" + his + "/head").header(HttpHeaders.AUTHORIZATION, "Bearer " + brian)
                .contentType(MediaType.APPLICATION_JSON).content("{\"messageId\": " + question + "}")).andExpect(status().isConflict());
        assertThat(messages(amara, conversation)).contains("What goes in a CV?").doesNotContain("Taken over");
    }

    // ---- a locked account (FR-14) gets no background work ------------------------------------------------------------------------

    @Test
    void theMemoryJobSkipsAnAccountWhoseOwnDeletionIsWaiting() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, "I want to work in Mombasa");
        jdbc.update("UPDATE messages SET created_at = now() - interval '2 hours' WHERE conversation_id = ?", conversation);
        jdbc.update("UPDATE users SET deletion_due_at = now() + interval '14 days' WHERE user_id = ?", amaraId);
        background.inline.set(true);
        try {
            digest.readQuietConversations();
        } finally {
            background.inline.set(false);
        }
        assertThat(memoryModel.prompts).isEmpty();
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------------

    private ResultActions edit(String token, long conversation, long messageId, String words) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"" + words + "\", \"editOf\": " + messageId + "}"));
    }

    private ResultActions rename(String token, long conversation, String title) throws Exception {
        return mvc.perform(put("/api/conversations/" + conversation + "/title").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"" + title + "\"}"));
    }

    private String messages(String token, long conversation) throws Exception {
        return mvc.perform(get("/api/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private long messageId(String token, long conversation, int position) throws Exception {
        return ((Number) JsonPath.read(messages(token, conversation), "$[" + position + "].messageId")).longValue();
    }

    private int listSize(String token) throws Exception {
        return JsonPath.<java.util.List<Object>>read(mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$").size();
    }

    private String listTitle(String token) throws Exception {
        return JsonPath.read(mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$[0].title");
    }

    private String focus(long conversation) {
        Map<String, Object> state = jdbc.queryForMap("SELECT state->>'focus' AS focus FROM conversations WHERE conversation_id = ?",
                conversation);
        return (String) state.get("focus");
    }

    private int count(String sql, Object... arguments) {
        return jdbc.queryForObject(sql, Integer.class, arguments);
    }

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
        mvc.perform(post("/api/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"" + question.replace("\"", "\\\"") + "\"}"))
                .andExpect(status().isOk());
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
