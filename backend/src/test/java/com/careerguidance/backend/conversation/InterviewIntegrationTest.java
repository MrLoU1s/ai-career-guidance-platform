package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationClient.Generation;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Item G3 (FR-06; UC-06), the one integration test of the interview flow and FR-06's exceptions (Part 11, case (e)), through the
 * real security filter chain and real pgvector, with the encoder and the model stubbed. The model stub counts its calls, which is
 * how "the opening makes no model call" and "an answer that is too long makes none" are shown rather than asserted.
 */
// Intent detection stays on (its keyword rules are what answer a student in distress), with the example phrases embedded on
// the first message by the stub encoder; the vote itself is not under test here.
@SpringBootTest(properties = "app.assistant.intent.preload=false")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, ConversationIntegrationTest.Stubs.class})
class InterviewIntegrationTest {

    private static final String GOOD = "You gave the situation and your action [1]. Add the result, so the listener hears how it turned "
            + "out [2].\nNext question: Tell me about a time you worked with a team. What was your part?";
    /** The sections the settings name (Decision 74): the career and the common questions, and the passages of each method. */
    private static final List<String> SECTIONS = List.of("profile-c014#what-this-career-is", "profile-c014#skills-the-work-draws-on",
            "common-interview-questions#questions-about-your-work-history",
            "common-interview-questions#questions-about-your-strengths",
            "present-past-future-method#the-three-parts", "present-past-future-method#length-and-delivery",
            "star-method#what-star-stands-for", "star-method#how-to-use-it",
            "car-method#what-the-three-parts-mean", "car-method#choosing-and-shaping-examples",
            "strengths-question-method#the-three-steps", "strengths-question-method#mistakes-to-avoid");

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

    private String amara;
    private String baraka;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        jdbc.execute("TRUNCATE cv_reviews, recommendation_items, recommendations, career_records CASCADE");
        jdbc.update("INSERT INTO career_records (career_id, kesco_code, title, description, required_skills, "
                + "related_fields, industry, entry_routes, route_internship, route_exam, status, dataset_version) "
                + "VALUES ('C014', '2121-01', 'Actuary', 'd', 'Mathematics; Statistics', 'f', 'i', 'r', false, false, 'active', 'test'), "
                + "('C002', '2411-01', 'Accountant', 'd', 'Writing', 'f', 'i', 'r', false, false, 'retired', 'test')");
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        baraka = studentToken("baraka@strathmore.edu");

        embeddings.dimensions = rules.dimensions();
        embeddings.seen.clear();
        embeddings.vectors.clear();
        generation.calls.set(0);
        generation.prompts.clear();
        generation.caps.clear();
        generation.behaviour = messages -> new Generation(GOOD, "stop", 1500, 60);
        for (String section : SECTIONS) {
            plant(section + "#0", section.substring(0, section.indexOf('#')), 0.6);
        }
    }

    // --- starting a session ------------------------------------------------------------------------------------------

    @Test
    void aSessionForAnActiveCareerOpensWithTheFixedOpeningAndFirstQuestionAndNoModelCall() throws Exception {
        long id = start(amara, "C014");

        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.careerId").value("C014")).andExpect(jsonPath("$.careerTitle").value("Actuary"))
                .andExpect(jsonPath("$.planned").value(5)).andExpect(jsonPath("$.answered").value(0))
                .andExpect(jsonPath("$.finished").value(false)).andExpect(jsonPath("$.maxAnswerChars").value(1200));
        messages(amara, id).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sender").value("ASSISTANT"))
                .andExpect(jsonPath("$[0].content").value(org.hamcrest.Matchers.startsWith("Let's practise an interview for the career of "
                        + "Actuary. I will ask 5 questions")))
                .andExpect(jsonPath("$[0].content").value(org.hamcrest.Matchers.containsString("First question: Tell me about yourself "
                        + "and why the career of Actuary interests you.")))
                .andExpect(jsonPath("$[0].actions[0].label").value("Skip this question"))
                .andExpect(jsonPath("$[0].actions[1].label").value("End the practice"))
                .andExpect(jsonPath("$[0].actions.length()").value(2)); // an introduction has one method: no other approach to offer
        assertThat(generation.calls.get()).as("the opening is fixed text").isZero();
        assertThat(jdbc.queryForObject("SELECT kind || ':' || career_id FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("INTERVIEW:C014");
    }

    @Test
    void noCareerMeansNoSessionAndNeitherDoesAnUnknownOrARetiredCareer() throws Exception {
        for (String body : new String[] {"{}", "{\"careerId\": \"\"}", "{\"careerId\": \"C999\"}", "{\"careerId\": \"C002\"}"}) {
            mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is(422))
                    .andExpect(jsonPath("$.detail").value("That career can't be chosen for a practice interview. Choose one from the list."));
        }
        mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().is(422));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations", Integer.class)).isZero();
    }

    @Test
    void theDatabaseRefusesAnInterviewWithNoCareerWhateverTheApplicationDoes() {
        long owner = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO conversations (user_id, started_at, kind) VALUES (?, now(), 'INTERVIEW')", owner))
                .hasMessageContaining("ck_conversations_interview_career");
    }

    // --- a whole session -----------------------------------------------------------------------------------------------

    @Test
    void aSessionRunsFiveQuestionsEachTurnStoredInOrderWithItsGuidanceThenClosesAndTakesNoMore() throws Exception {
        long id = start(amara, "C014");

        for (int i = 1; i <= 4; i++) {
            answer(amara, id, "Answer " + i).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.containsString("\n\nNext question: Tell me about a time "
                            + "you worked with a team. What was your part?")));
        }
        String closing = answer(amara, id, "Answer 5").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(closing, "$.content")).endsWith("That was the last question. Your answers and the guidance "
                + "are kept in this session, and you can read them again from Interview practice.").doesNotContain("Next question");
        assertThat(JsonPath.<List<?>>read(closing, "$.actions")).isEmpty();
        messages(amara, id).andExpect(jsonPath("$.length()").value(11));
        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.answered").value(5)).andExpect(jsonPath("$.finished").value(true));

        int calls = generation.calls.get();
        answer(amara, id, "One more").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This practice session has finished. Start a new one from Interview practice."));
        assertThat(generation.calls.get()).isEqualTo(calls);
        messages(amara, id).andExpect(jsonPath("$.length()").value(11));
    }

    @Test
    void eachMethodsPassagesAreReadTheFirstTimeItIsUsedAndEveryLaterPromptExtendsTheLast() throws Exception {
        long id = start(amara, "C014");

        answer(amara, id, "I study actuarial science and tutor maths.").andExpect(status().isOk());
        answer(amara, id, "I led the club.").andExpect(status().isOk());

        List<ChatMessage> first = generation.prompts.get(0);
        List<ChatMessage> second = generation.prompts.get(1);
        assertThat(first).hasSize(2);
        assertThat(first.get(0).content()).contains("practice interview for the career of Actuary");
        // the first answer is an introduction: the career, the common questions and the Present, Past, Future passages
        assertThat(first.get(1).content()).startsWith("Passages:").contains("text of profile-c014#what-this-career-is#0")
                .contains("text of common-interview-questions#questions-about-your-strengths#0")
                .contains("text of present-past-future-method#the-three-parts#0").doesNotContain("text of star-method")
                .contains("(This answers question 1 of 5, an introduction question. Judge it by the Present, Past, Future method");
        assertThat(second.subList(0, 2)).isEqualTo(first);
        assertThat(second.get(2).role()).isEqualTo("assistant");
        // the second answer is an example: only the STAR passages are new, and they are shown with it
        assertThat(second.get(3).content()).startsWith("Passages:").contains("text of star-method#what-star-stands-for#0")
                .doesNotContain("text of profile-c014").contains("Interview question: Tell me about a time you worked "
                        + "with a team. What was your part?").contains("Student's answer: I led the club.")
                .contains("(This answers question 2 of 5, an example question. Judge it by the STAR method");
        assertThat(generation.caps).as("each reply is capped at the interview's own cap").containsExactly(240, 240);

        // the first reply's record holds its six passages; the later replies cite passages shown before, and the record says carried
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(grounding->'passages') FROM messages WHERE conversation_id = ? "
                + "AND sender = 'ASSISTANT' ORDER BY message_id LIMIT 1 OFFSET 1", Integer.class, id)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages m, jsonb_array_elements(m.grounding->'passages') p "
                + "WHERE m.conversation_id = ? AND m.sender = 'ASSISTANT' AND p->>'carried' = 'true'", Integer.class, id)).isPositive();
    }

    @Test
    void theKindOfExampleChosenAtTheStartIsKeptAndAnUnknownOneIsIgnored() throws Exception {
        long chosen = startWith(amara, "{\"careerId\": \"C014\", \"exampleKind\": \"study\"}");
        long unknown = startWith(amara, "{\"careerId\": \"C014\", \"exampleKind\": \"astronomy\"}");

        messages(amara, chosen).andExpect(jsonPath("$[0].content").value(org.hamcrest.Matchers.containsString(
                " I will ask for examples from the student's studies or projects.")));
        messages(amara, unknown).andExpect(jsonPath("$[0].content").value(org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.containsString("I will ask for examples"))));
        answer(amara, chosen, "I study actuarial science.").andExpect(status().isOk());
        assertThat(generation.prompts.getLast().getLast().content()).contains("the next question: ask for a real example from the "
                + "student's studies or projects of a time they used Mathematics, one of the skills this career draws on");
    }

    @Test
    void aDifferentApproachPutsTheExampleQuestionAgainForCarWithNoModelCallAndNoQuestionUsedUp() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, "I study actuarial science.").andExpect(status().isOk()); // the next question is an example
        int calls = generation.calls.get();

        answer(amara, id, "Try a different approach").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.startsWith("Let's look at the same question another way, "
                        + "with the CAR method (context, action, result).")))
                .andExpect(jsonPath("$.actions[2].label").value("Try a different approach"));

        assertThat(generation.calls.get()).as("the switch makes no model call").isEqualTo(calls);
        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.answered").value(1)).andExpect(jsonPath("$.finished").value(false));
        answer(amara, id, "I ran the club's accounts.").andExpect(status().isOk());
        List<ChatMessage> last = generation.prompts.getLast();
        assertThat(last.getLast().content()).contains("(This answers question 2 of 5, an example question. Judge it by the CAR method");
        assertThat(last.get(last.size() - 1).content()).contains("text of car-method#what-the-three-parts-mean#0");
    }

    // --- FR-06's exceptions --------------------------------------------------------------------------------------------

    @Test
    void endingEarlyKeepsEveryCompletedTurnAndFinishesTheSession() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, "Answer 1").andExpect(status().isOk());
        answer(amara, id, "Answer 2").andExpect(status().isOk());
        int calls = generation.calls.get();

        answer(amara, id, "End the practice").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("We can stop here. Your answers and the guidance so far are kept in this session."));

        assertThat(generation.calls.get()).as("stopping makes no model call").isEqualTo(calls);
        messages(amara, id).andExpect(jsonPath("$.length()").value(7)).andExpect(jsonPath("$[2].content")
                .value(org.hamcrest.Matchers.containsString("Next question:")));
        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.answered").value(2)).andExpect(jsonPath("$.finished").value(true));
        answer(amara, id, "Answer 3").andExpect(status().isConflict());
    }

    @Test
    void aModelThatFailsStoresNothingAndTheCompletedTurnsAreUntouchedAndTheSameAnswerCanBeSentAgain() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, "Answer 1").andExpect(status().isOk());
        String before = jdbc.queryForObject("SELECT string_agg(message_id || ':' || content, '|' ORDER BY message_id) FROM messages "
                + "WHERE conversation_id = ?", String.class, id);
        generation.behaviour = messages -> {
            throw new ModelUnavailableException("the model is not available");
        };

        answer(amara, id, "Answer 2").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("An answer could not be produced right now. Please try again."));

        assertThat(jdbc.queryForObject("SELECT string_agg(message_id || ':' || content, '|' ORDER BY message_id) FROM messages "
                + "WHERE conversation_id = ?", String.class, id)).isEqualTo(before);
        generation.behaviour = messages -> new Generation(GOOD, "stop", 1500, 60);
        answer(amara, id, "Answer 2").andExpect(status().isOk());
        messages(amara, id).andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void anAnswerAboveTheMaximumIsRefusedWithAMessageBeforeAnythingIsGeneratedOrStored() throws Exception {
        long id = start(amara, "C014");

        answer(amara, id, "a".repeat(1201)).andExpect(status().is(422))
                .andExpect(jsonPath("$.detail").value("Please keep your answer to 1200 characters or fewer. Yours has 1201."));

        assertThat(generation.calls.get()).isZero();
        messages(amara, id).andExpect(jsonPath("$.length()").value(1));
        answer(amara, id, "a".repeat(1200)).andExpect(status().isOk());
    }

    @Test
    void theBrowsersStreamedAnswerCarriesTheSameRefusalsInWordsAndStoresNothing() throws Exception {
        long id = start(amara, "C014");

        String tooLong = mvc.perform(post("/api/conversations/" + id + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .accept(MediaType.TEXT_EVENT_STREAM).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + "a".repeat(1201) + "\"}")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(tooLong).contains("event: error\ndata: {\"status\":422,\"message\":\"Please keep your answer to 1200 characters or "
                + "fewer. Yours has 1201.\"}").doesNotContain("event: done");
        assertThat(generation.calls.get()).isZero();
        messages(amara, id).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void aCareerRetiredDuringASessionDoesNotEndItButNoNewSessionCanStartForIt() throws Exception {
        long id = start(amara, "C014");
        jdbc.update("UPDATE career_records SET status = 'retired' WHERE career_id = 'C014'");

        answer(amara, id, "Answer 1").andExpect(status().isOk());
        mvc.perform(get("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].careerTitle").value("Actuary"));

        mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"careerId\": \"C014\"}")).andExpect(status().is(422));
    }

    @Test
    void guidanceIsNotAvailableInASessionAndTheSessionHasNoTellMeMore() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, "Answer 1").andExpect(status().isOk());
        int calls = generation.calls.get();

        mvc.perform(post("/api/conversations/" + id + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"Tell me more\", \"more\": true}"))
                .andExpect(status().isConflict());

        assertThat(generation.calls.get()).isEqualTo(calls);
    }

    @Test
    void aStudentInDistressDuringASessionGetsTheFixedMessageWithNoModelCallAndLosesNoQuestion() throws Exception {
        long id = start(amara, "C014");
        int calls = generation.calls.get();

        answer(amara, id, "I want to end my life").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.startsWith("I'm really sorry you're feeling this way")));

        assertThat(generation.calls.get()).isEqualTo(calls);
        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.answered").value(0)).andExpect(jsonPath("$.finished").value(false));
        answer(amara, id, "Sorry. I tutored maths.").andExpect(status().isOk());
        assertThat(generation.prompts.getLast().getLast().content()).contains("(This answers question 1 of 5, an introduction question.")
                .contains("Interview question: Tell me about yourself and why the career of Actuary interests you.");
    }

    @Test
    void aScoreOrAReadinessClaimTheModelWritesNeverReachesTheStudentAndTheQuestionIsKept() throws Exception {
        generation.behaviour = messages -> new Generation("That answer scores 7 out of 10 and you are ready.\nNext question: What was "
                + "the result?", "stop", 1500, 30);
        long id = start(amara, "C014");

        answer(amara, id, "I led the club.").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Look at whether your answer covered each part of the method for this kind of "
                        + "question, and add any part that is missing.\n\nNext question: What was the result?"));
    }

    // --- whose it is ----------------------------------------------------------------------------------------------------

    @Test
    void anotherStudentsSessionDoesNotExistForYouNeitherToReadNorToAnswer() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, "Answer 1").andExpect(status().isOk());
        int calls = generation.calls.get();

        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + baraka)).andExpect(status().isNotFound());
        messages(baraka, id).andExpect(status().isNotFound());
        answer(baraka, id, "Hello").andExpect(status().isNotFound());
        mvc.perform(get("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + baraka)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        assertThat(generation.calls.get()).isEqualTo(calls);
        // and a chat conversation is not an interview session
        mvc.perform(get("/api/interviews/" + chat(amara)).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNotFound());
    }

    @Test
    void theGuidanceListHoldsGuidanceOnlyAndTheInterviewListHoldsSessionsOnly() throws Exception {
        long session = start(amara, "C014");
        long chat = chat(amara);

        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].conversationId").value(chat));
        mvc.perform(get("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].conversationId").value(session))
                .andExpect(jsonPath("$[0].careerTitle").value("Actuary"));
    }

    @Test
    void deletingAStudentRemovesTheirSessionsAndTurns() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, "Answer 1").andExpect(status().isOk());

        jdbc.update("DELETE FROM users WHERE email = 'amara@strathmore.edu'");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isZero();
    }

    @Test
    void administratorsAndAnonymousCallersCannotPractise() throws Exception {
        String admin = token("admin@test.local", "test-admin-password");
        mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"careerId\": \"C014\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/interviews").contentType(MediaType.APPLICATION_JSON).content("{\"careerId\": \"C014\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/interviews")).andExpect(status().isUnauthorized());
    }

    // --- "Show me a stronger version" (Decision 83(e), (g)(8)) ----------------------------------------------------------------

    private static final String LONG_ANSWER = "In my second year I led a group project where we built a small inventory tracker for a "
            + "campus shop. I split the work between four of us, wrote the data model myself, and presented the finished tool to our "
            + "lecturer at the end of the term.";
    private static final String STRONGER = "In my second year I led a group project where we built a small inventory tracker for a campus "
            + "shop. I split the work between four of us and wrote the data model myself. [Add what the result was]";

    private ResultActions rewrite(String token, long conversation) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"Show me a stronger version\", \"rewrite\": true}"));
    }

    @Test
    void aStrongerVersionOfALongAnswerIsOfferedOnceWrittenByOneCallStoredAndUsesNoQuestion() throws Exception {
        long id = start(amara, "C014");
        String guidance = answer(amara, id, LONG_ANSWER).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(guidance, "$.actions[*].kind")).startsWith("REWRITE");
        assertThat(JsonPath.<String>read(guidance, "$.actions[0].label")).isEqualTo("Show me a stronger version");
        int calls = generation.calls.get();
        generation.behaviour = messages -> new Generation(STRONGER, "stop", 1500, 60);

        rewrite(amara, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("A stronger version of your answer, using only what you said:\n\n" + STRONGER))
                .andExpect(jsonPath("$.retrievedFrom").isEmpty());

        // one model call, at the rewrite's own cap, and the request was the last message of its prompt
        assertThat(generation.calls.get()).isEqualTo(calls + 1);
        assertThat(generation.caps.getLast()).isEqualTo(360);
        assertThat(generation.prompts.getLast().getLast().content()).startsWith("(Write a stronger version of the student's answer to "
                + "question 1,").contains("Arrange it by the Present, Past, Future method: present, past, future.");
        // stored with the server's own words and the request, and no question used up
        assertThat(jdbc.queryForObject("SELECT content FROM messages WHERE conversation_id = ? AND sender = 'STUDENT' ORDER BY message_id "
                + "DESC LIMIT 1", String.class, id)).isEqualTo("Show me a stronger version");
        assertThat(jdbc.queryForObject("SELECT meta->>'rewrite_request' FROM messages WHERE conversation_id = ? AND sender = 'STUDENT' "
                + "ORDER BY message_id DESC LIMIT 1", String.class, id)).startsWith("(Write a stronger version");
        mvc.perform(get("/api/interviews/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.answered").value(1));

        // once for the answer: the latest message is now the rewrite
        rewrite(amara, id).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("There is no answer here to write a stronger version of."));
        assertThat(generation.calls.get()).isEqualTo(calls + 1);

        // and the session goes on as before: the next answer is question 2, and the rewrite is carried as it was sent
        generation.behaviour = messages -> new Generation(GOOD, "stop", 1500, 60);
        answer(amara, id, "Second answer.").andExpect(status().isOk());
        List<ChatMessage> next = generation.prompts.getLast();
        assertThat(next.getLast().content()).contains("This answers question 2 of 5");
        assertThat(next).extracting(ChatMessage::content).anyMatch(content -> content.startsWith("(Write a stronger version of the student's"))
                .anyMatch(content -> content.startsWith("A stronger version of your answer, using only what you said:"));
    }

    @Test
    void aRewriteThatInventsANameOrANumberIsRefusedInTheFixedWordsAndStillUsesItsOneTurn() throws Exception {
        long id = start(amara, "C014");
        answer(amara, id, LONG_ANSWER).andExpect(status().isOk());
        generation.behaviour = messages -> new Generation("I led a team of 12 at Safaricom and we won an award.", "stop", 1500, 60);

        rewrite(amara, id).andExpect(status().isOk()).andExpect(jsonPath("$.content").value("I couldn't write a stronger version using "
                + "only what you said. The guidance above shows which parts to add next time. Whatever you type next is taken as your "
                + "answer to the question above."));

        assertThat(jdbc.queryForObject("SELECT meta->>'rewrite_refused' FROM messages WHERE conversation_id = ? AND sender = 'ASSISTANT' "
                + "ORDER BY message_id DESC LIMIT 1", String.class, id)).isNotBlank();
        rewrite(amara, id).andExpect(status().isConflict());
    }

    @Test
    void theBrowsersStreamedRewriteCarriesTheStatusStepAndTheStoredMessageButNeverAPieceOfTheDraft() throws Exception {
        String longest = ("I tutored first-year students in Mathematics every week, and I kept a notebook of the questions they found hardest "
                + "so that I could prepare a short example for each of them before the next session. ").repeat(5).strip();
        long id = start(amara, "C014");
        answer(amara, id, longest).andExpect(status().isOk());
        // a full-length answer is asked for its own length plus 40 words, so a rewrite as long as the answer passes the check
        generation.behaviour = messages -> new Generation(longest + " [Add what the result was]", "stop", 1500, 260);

        String passed = streamedRewrite(amara, id);

        assertThat(passed).contains("event: status\ndata: {\"step\":\"writing\"}").contains("event: done\ndata: {\"messageId\":")
                .doesNotContain("event: delta").contains("A stronger version of your answer, using only what you said:");
        assertThat(generation.caps.getLast()).isEqualTo(360);

        // and a draft the check withdraws is never seen: the student gets the status step, then the fixed sentence in the stored message
        generation.behaviour = messages -> new Generation(GOOD, "stop", 1500, 60);
        answer(amara, id, LONG_ANSWER).andExpect(status().isOk());
        generation.behaviour = messages -> new Generation("I led a team of 12 at Safaricom and we won an award.", "stop", 1500, 60);

        String refused = streamedRewrite(amara, id);

        assertThat(refused).doesNotContain("event: delta").doesNotContain("Safaricom").contains("event: done")
                .contains("Whatever you type next is taken as your answer to the question above.");
    }

    private String streamedRewrite(String token, long conversation) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .accept(MediaType.TEXT_EVENT_STREAM).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"Show me a stronger version\", \"rewrite\": true}")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void noStrongerVersionForAShortAnswerASkipTheOpeningAPlainChatOrAnotherStudentsSession() throws Exception {
        long id = start(amara, "C014");
        rewrite(amara, id).andExpect(status().isConflict());                       // nothing answered yet
        answer(amara, id, "A short answer.").andExpect(status().isOk());
        rewrite(amara, id).andExpect(status().isConflict());                       // too short to rearrange
        answer(amara, id, "Skip this question").andExpect(status().isOk());
        rewrite(amara, id).andExpect(status().isConflict());                       // a skip is no answer
        rewrite(baraka, id).andExpect(status().isNotFound());                      // another student's session
        rewrite(amara, chat(amara)).andExpect(status().isConflict());               // not a practice interview
        mvc.perform(post("/api/conversations/" + id + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"x\", \"rewrite\": true}")).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages WHERE meta->>'rewrite' = 'true'", Integer.class)).isZero();
    }

    // --- helpers -------------------------------------------------------------------------------------------------------

    private long start(String token, String careerId) throws Exception {
        return startWith(token, "{\"careerId\": \"" + careerId + "\"}");
    }

    private long startWith(String token, String json) throws Exception {
        String body = mvc.perform(post("/api/interviews").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.conversationId")).longValue();
    }

    private long chat(String token) throws Exception {
        String body = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.conversationId")).longValue();
    }

    private ResultActions answer(String token, long conversation, String text) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + text + "\"}"));
    }

    private ResultActions messages(String token, long conversation) throws Exception {
        return mvc.perform(get("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /** A passage at the given cosine to axis x, in the x-y plane. */
    private void plant(String key, String documentId, double cosine) {
        float[] v = new float[rules.dimensions()];
        v[0] = (float) cosine;
        v[1] = (float) Math.sqrt(1 - cosine * cosine);
        jdbc.update("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                + "VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS vector))", key, documentId, "text of " + key,
                "{\"document_title\": \"" + documentId + "\"}", KnowledgeBaseImporter.vectorLiteral(v));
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
