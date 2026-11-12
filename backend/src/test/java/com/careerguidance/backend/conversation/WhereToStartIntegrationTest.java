package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Muiyuro's transcript of 2026-10-21 (where-to-start plan, §1), through the real filter chain and database with the stub encoder and
 * model of {@link ConversationIntegrationTest}. Phase 1 answered its "okay now what?" and stopped "what should i do now?" from
 * restarting the exploration. Phase 2 (Decision 83) answers the rest: the questions that accepted one-word answers and said them
 * back word for word, the sentence about "2 suggestions that did not fit", and a list of careers that the exploration had changed
 * nothing about. The exploration is now a triage; the interest check on its own screen; three questions with a follow-up to a thin
 * answer; a say-back from the student's result and words; and a list of careers linked to their interests with the reason for each.
 * No model is called anywhere on the exploration's path. Since Decision 92 a vague "what now?" is the assistant's, which reads where
 * the student is with its next_steps tool (the stub model scripts the call), in place of version 1's rule.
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
    private CareersImporter importer;

    @Autowired
    private ConversationIntegrationTest.StubEmbeddings embeddings;

    @Autowired
    private ConversationIntegrationTest.StubGeneration generation;

    @Autowired
    private StubChatModel model;

    private String student;
    private String other;

    /**
     * The adaptive check (Decision 102, R-5) as a student who likes analysing would finish it: the opener's figures-and-records
     * choice and "I'd enjoy it" to finding patterns in survey answers, keeping both lines it says back.
     */
    private static final String ANALYST = "{\"asked\": [{\"id\": \"Q00\", \"choice\": 3}, {\"id\": \"A046\", \"answer\": \"enjoy\"}], "
            + "\"lines\": [{\"kind\": \"data\", \"direction\": \"for\", \"edited\": false}, "
            + "{\"kind\": \"computers\", \"direction\": \"for\", \"edited\": false}]}";

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        student = studentToken("amara@strathmore.edu");
        other = studentToken("bola@strathmore.edu");
        embeddings.dimensions = rules.dimensions();
        generation.calls.set(0);
        generation.behaviour = messages -> new Generation("A model answer.", "stop", 900, 12);
        model.reset();
    }

    /** The assistant reads where the student is, then answers. */
    private void nextStepsThenAnswer() {
        model.behaviour = messages -> "user".equals(messages.getLast().get("role"))
                ? ChatModel.Round.calls(StubChatModel.call("c-next", "next_steps", "{}"))
                : ChatModel.Round.answer("Here is a good next step for you.");
    }

    // ===== the transcript, replayed ============================================================================================

    @Test
    void theTranscriptNowTriagesChecksAndIsLedByTheModelAndEndsWithARealListAndNoDeadEnd() throws Exception {
        long id = startExploration(student);

        // the triage, in the decision's words, with four choices and the line under them
        mvc.perform(get(id)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("Let's find a good place to start. Which of these is closest to where you are?"))
                .andExpect(jsonPath("$[0].actions.length()").value(4))
                .andExpect(jsonPath("$[0].actions[1].kind").value("OPEN"))
                .andExpect(jsonPath("$[0].actions[1].target").value("INTERESTS"))
                .andExpect(jsonPath("$[0].afterActions").value("Or tell me in your own words."));

        // the student takes the check on its own screen and comes back: one fixed question, with no message of theirs
        mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content(ANALYST)).andExpect(status().isOk());
        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"done\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(Matchers.startsWith("Thank you. Anything you kept from the interest check")))
                .andExpect(jsonPath("$.content").value(Matchers.endsWith("Which subjects or tasks do you feel confident you can do well?")));
        assertThat(model.calls.get() + generation.calls.get()).as("the triage and the fixed question make no model call").isZero();

        // Decision 95(f): from here the model leads, and it is sent the check's kinds of work in the student block
        model.behaviour = messages -> ChatModel.Round.answer("Reading documents closely is a real strength. What do you enjoy about it?");
        ask(id, "reading a lot of documents").andExpect(status().isOk());
        assertThat(model.lastSystem()).contains("This is a guided exploration")
                // Decision 141(b): the block says the picture's own kinds of work, which a saved Mini-IP result feeds as weak evidence
                .contains("The work they want most, from the interest check and what they kept: ");

        model.behaviour = StubChatModel.script(
                ChatModel.Round.calls(StubChatModel.call("c-facets", "propose_facets", "{\"facets\": [\"Enjoys careful, detailed reading\"]}"),
                        StubChatModel.call("c-open", "open", "{\"target\": \"RECOMMENDATIONS\"}")),
                ChatModel.Round.answer("You like careful work with documents. Keep the line below if it sounds like you."));
        ask(id, "finding the one detail everyone missed").andExpect(status().isOk())
                .andExpect(jsonPath("$.cards[0].action").value("KEEP_FACET"));
        assertThat(jdbc.queryForObject("SELECT state->>'flow' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("guidance");
        assertThat(jdbc.queryForObject("SELECT state->>'ended' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("exploration");

        // "okay now what?" is answered from where the student is, and the exploration is not restarted
        nextStepsThenAnswer();
        ask(id, "okay now what?").andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Here is a good next step for you."));
        assertThat(model.lastToolResults()).contains("Just finished in this conversation: the guided exploration");

        // the check has changed what the student is shown: a list of careers linked to their interests, each with its reason
        String list = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + student))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(list, "$.results[*].reason")).isNotEmpty()
                // Decision 102(g): the reason names the kinds of work the check's result was read as wanting (investigating's kinds)
                .allSatisfy(reason -> assertThat(reason).startsWith("Why it is listed: it involves ").contains("which you said you want")
                        .containsAnyOf("science and research", "working with numbers and data", "working with computers and software"));
        // nothing marks a message as withheld any more: Decision 95(e) lets the model read the interest result
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages WHERE conversation_id = ? AND jsonb_exists(meta, 'withheld')", Integer.class, id))
                .isZero();
    }

    @Test
    void notNowOnTheCheckGoesOnWithTheFixedQuestionAndThereIsNoInterestListYet() throws Exception {
        long id = startExploration(student);

        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"declined\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(Matchers.startsWith("No problem. What kinds of activities do you enjoy")));

        mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + student))
                .andExpect(status().isConflict());
    }

    // ===== the triage's other ways on ==========================================================================================

    @Test
    void theNextStepChoiceIsTheAssistantsWhichReadsWhereTheStudentIsWithoutSayingTheyFinishedAnything() throws Exception {
        long id = startExploration(student);
        nextStepsThenAnswer();

        ask(id, "I know roughly what I want, but not the next step").andExpect(status().isOk())
                .andExpect(jsonPath("$.actions[0].kind").value("START"))
                .andExpect(jsonPath("$.actions[0].target").value("ONBOARDING"));

        assertThat(model.lastToolResults()).contains("Just finished in this conversation: nothing")
                .contains("Programme and at least one skill on the profile: no");
        assertThat(jdbc.queryForObject("SELECT state->>'flow' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("guidance");
        assertThat(jdbc.queryForObject("SELECT state->>'ended' FROM conversations WHERE conversation_id = ?", String.class, id)).isNull();
    }

    @Test
    void theStuckChoiceGivesTheKindWordsFourWaysOnAndThePointerToCounselling() throws Exception {
        long id = startExploration(student);

        String stuck = ask(id, "I feel stuck or unsure of myself").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(stuck, "$.content")).startsWith("Thank you for telling me. Being unsure is part of deciding");
        assertThat(JsonPath.<List<String>>read(stuck, "$.actions[*].kind")).containsExactly("OPEN", "QUESTION", "QUESTION", "QUESTION");
        assertThat(JsonPath.<String>read(stuck, "$.actions[1].question")).isNotBlank();
        assertThat(JsonPath.<String>read(stuck, "$.afterActions")).contains("counselling service");
        // still the triage, so the check that the first button opens returns to it
        assertThat(jdbc.queryForObject("SELECT state->>'step' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("TRIAGE");
        assertThat(model.calls.get() + generation.calls.get()).isZero();
    }

    @Test
    void whatTheStudentTypesAtTheTriageLeavesTheExplorationAndIsAnsweredAsAnyMessageIs() throws Exception {
        long id = startExploration(student);

        // the exploration owns the words of a pay question (a student may say "a steady income" in answer), so it would have swallowed
        // this one; outside the flow it is a guidance turn, whose answer cites nothing, so the platform's own pay reply replaces it
        model.behaviour = messages -> ChatModel.Round.answer("Data analysts are well paid.");
        ask(id, "How much does a data analyst earn?").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(Matchers.startsWith("The platform has no sourced data on pay")));

        assertThat(jdbc.queryForObject("SELECT state->>'flow' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("guidance");
        assertThat(jdbc.queryForObject("SELECT state->>'ended' FROM conversations WHERE conversation_id = ?", String.class, id)).isNull();
    }

    // ===== the way back from the check: access and the cases that are not waiting ===========================================

    @Test
    void aConversationThatIsNotWaitingForTheCheckRefusesTheNewsOfIt() throws Exception {
        long id = startExploration(student);
        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"declined\"}")).andExpect(status().isOk());
        long before = messageCount(id);

        // told twice: the exploration is past its triage, so the second is refused and adds nothing
        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"done\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Nothing is waiting for the interest check in that conversation."));
        assertThat(messageCount(id)).isEqualTo(before);

        // a plain conversation is not waiting either
        String plain = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + student))
                .andReturn().getResponse().getContentAsString();
        long plainId = ((Number) JsonPath.read(plain, "$.conversationId")).longValue();
        mvc.perform(post("/api/conversations/" + plainId + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"done\"}")).andExpect(status().isConflict());
    }

    @Test
    void anotherStudentsConversationIsNotFoundAndAnOutcomeThatIsNeitherIsRefused() throws Exception {
        long id = startExploration(student);

        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + other)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"done\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + student)
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\": \"maybe\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/conversations/" + id + "/interest-check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"done\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/conversations/" + id + "/interest-check").header(HttpHeaders.AUTHORIZATION, "Bearer "
                + token("admin@test.local", "Test-Fixture-Value-7!")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"done\"}")).andExpect(status().isForbidden());

        // none of it moved the conversation
        assertThat(jdbc.queryForObject("SELECT state->>'step' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("TRIAGE");
    }

    // ===== helpers =============================================================================================================

    private long startExploration(String token) throws Exception {
        String created = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"flow\": \"exploration\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.conversationId")).longValue();
    }

    private org.springframework.test.web.servlet.RequestBuilder get(long conversation) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + student);
    }

    private ResultActions ask(long conversation, String question) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + student).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + question + "\"}"));
    }

    private long messageCount(long conversation) {
        return jdbc.queryForObject("SELECT count(*) FROM messages WHERE conversation_id = ?", Long.class, conversation);
    }

    private String studentToken(String email) throws Exception {
        User user = User.newStudent(email, Instant.now());
        user.changePassword(passwordEncoder.encode("student-password"));
        users.save(user);
        return token(email, "student-password");
    }

    private String token(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
