package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.careerguidance.backend.knowledge.NotCoveredReply;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * FR-03's acceptance tests (Chapter 4 §4.2.1; G-e point 10) through the real security filter chain and real
 * pgvector, with the encoder and the model stubbed: no test depends on a running Ollama. The model stub counts
 * its calls, which is how "an uncovered question triggers no model call" is shown rather than asserted.
 *
 * <p>Passages are planted with known similarities: questions embed onto axis x, and the passages sit at cosine
 * 0.9, 0.7 and 0.3 to it, so a covered question clears the 0.60 threshold with the first two and an uncovered
 * one (axis z) clears nothing.
 */
// Intent detection is off here: this class proves FR-03 as the plain question-and-answer it is, and its stub encoder
// would be asked to embed the intent example phrases. The assistant's own stages are AssistantEngineTest's.
@SpringBootTest(properties = "app.assistant.intent.enabled=false")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, ConversationIntegrationTest.Stubs.class})
class ConversationIntegrationTest {

    static final String COVERED = "What goes in a CV?";
    static final String UNCOVERED = "What is the capital of France?";
    static final String FIRST = "What does an actuary do?";
    static final String FOLLOW_UP = "What should I study to become one?";

    /** Records what it was asked to embed; maps known texts to fixed axes, anything else to axis z (uncovered). */
    static class StubEmbeddings implements EmbeddingClient {
        final List<String> seen = Collections.synchronizedList(new ArrayList<>());
        final Map<String, float[]> vectors = new HashMap<>();
        int dimensions;

        @Override
        public List<float[]> embed(List<String> texts) {
            seen.addAll(texts);
            return texts.stream().map(t -> vectors.getOrDefault(t, axis(2))).toList();
        }

        float[] axis(int i) {
            float[] v = new float[dimensions];
            v[i] = 1f;
            return v;
        }
    }

    /** Counts calls and records prompts; its behaviour is set per test. */
    static class StubGeneration implements GenerationClient {
        final AtomicInteger calls = new AtomicInteger();
        final List<List<ChatMessage>> prompts = Collections.synchronizedList(new ArrayList<>());
        /** The output cap of each call that asked for its own (a "Tell me more" answer); the usual cap is the client's. */
        final List<Integer> caps = Collections.synchronizedList(new ArrayList<>());
        volatile Function<List<ChatMessage>, Generation> behaviour;

        @Override
        public Generation generate(List<ChatMessage> messages) {
            calls.incrementAndGet();
            prompts.add(messages);
            return behaviour.apply(messages);
        }

        @Override
        public Generation generate(List<ChatMessage> messages, java.util.function.Consumer<String> onDelta, int maxTokens) {
            caps.add(maxTokens);
            return generate(messages, onDelta);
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
    private NotCoveredReply notCovered;

    @Autowired
    private StubEmbeddings embeddings;

    @Autowired
    private StubGeneration generation;

    @Autowired
    private GenerationGuard guard;

    private final ExecutorService threads = Executors.newCachedThreadPool();

    private String amara;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");

        embeddings.dimensions = rules.dimensions();
        embeddings.seen.clear();
        embeddings.vectors.clear();
        embeddings.vectors.put(COVERED, embeddings.axis(0));
        embeddings.vectors.put(com.careerguidance.backend.knowledge.RetrievalService.joined(FIRST, FOLLOW_UP), embeddings.axis(0));
        embeddings.vectors.put(FIRST, embeddings.axis(0));
        generation.calls.set(0);
        generation.prompts.clear();
        generation.caps.clear();
        generation.behaviour = messages -> new Generation("Start with your contact details.", "stop", 900, 12);

        plant("cv-content#what-a-cv-is-for#0", "cv-content", 0.9);
        plant("star-method#the-star-method#0", "star-method", 0.7);
        plant("cv-structure#cv-formats#0", "cv-structure", 0.3);
    }

    @AfterEach
    void stopThreads() {
        threads.shutdownNow();
    }

    // --- FR-03 acceptance: an uncovered question triggers no model call --------------------------------

    @Test
    void anUncoveredQuestionGetsTheFixedReplyWithNoModelCallAndAnEmptyGroundingRecord() throws Exception {
        long conversation = start(amara);

        ask(amara, conversation, UNCOVERED)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sender").value("ASSISTANT"))
                .andExpect(jsonPath("$.content").value(notCovered.text()))
                .andExpect(jsonPath("$.retrievedFrom").isEmpty());

        assertThat(generation.calls.get()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT grounding->>'kb_version' FROM messages WHERE sender = 'ASSISTANT'",
                String.class)).isEqualTo(rules.kbVersion());
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(grounding->'passages') FROM messages "
                + "WHERE sender = 'ASSISTANT'", Integer.class)).isZero();
    }

    // --- FR-03 acceptance: every generated output stores its grounding record ---------------------------

    @Test
    void aCoveredAnswerStoresItsGroundingRecordAndShowsRetrievedFrom() throws Exception {
        long conversation = start(amara);

        ask(amara, conversation, COVERED)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Start with your contact details."))
                .andExpect(jsonPath("$.retrievedFrom.length()").value(2))
                .andExpect(jsonPath("$.retrievedFrom[0].documentId").value("cv-content"))
                .andExpect(jsonPath("$.retrievedFrom[0].title").value("CV content: what to include and how to show your skills"))
                .andExpect(jsonPath("$.retrievedFrom[1].title").value("The STAR method"))
                // Ranks, similarities and passage identifiers are for the audit, not the student.
                .andExpect(jsonPath("$.retrievedFrom[0].similarity").doesNotExist());

        assertThat(generation.calls.get()).isEqualTo(1);
        Map<String, Object> grounding = jdbc.queryForMap("SELECT grounding->>'kb_version' AS kb_version, "
                + "grounding->'passages'->0->>'passage_id' AS first_passage, "
                + "grounding->'passages'->0->>'document_id' AS first_document, "
                + "(grounding->'passages'->0->>'rank')::int AS first_rank, "
                + "(grounding->'passages'->0->>'similarity')::float AS first_similarity, "
                + "jsonb_array_length(grounding->'passages') AS passages FROM messages WHERE sender = 'ASSISTANT'");
        assertThat(grounding.get("kb_version")).isEqualTo(rules.kbVersion());
        assertThat(grounding.get("first_passage")).isEqualTo("cv-content#what-a-cv-is-for#0");
        assertThat(grounding.get("first_document")).isEqualTo("cv-content");
        assertThat(grounding.get("first_rank")).isEqualTo(1);
        assertThat((Double) grounding.get("first_similarity")).isBetween(0.899, 0.901);
        assertThat(grounding.get("passages")).isEqualTo(2); // the 0.3 passage did not clear the threshold
    }

    @Test
    void thePromptCarriesTheInstructionsThePassagesAndTheQuestion() throws Exception {
        ask(amara, start(amara), COVERED).andExpect(status().isOk());

        List<ChatMessage> prompt = generation.prompts.getFirst();
        assertThat(prompt.getFirst().role()).isEqualTo("system");
        assertThat(prompt.getFirst().content()).contains("say that the platform covers " + notCovered.coveredTopics());
        assertThat(prompt.getLast().content()).contains("text of cv-content#what-a-cv-is-for#0")
                .doesNotContain("text of cv-structure#cv-formats#0").endsWith("Student's question: " + COVERED);
    }

    // --- FR-03 acceptance: removing a document leaves grounding records intact --------------------------

    @Test
    void removingAPassageFromTheIndexLeavesTheStoredGroundingAndItsTitles() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, COVERED).andExpect(status().isOk());

        jdbc.update("DELETE FROM kb_passages WHERE document_id = 'cv-content'");

        messages(amara, conversation)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].retrievedFrom[0].title").value("CV content: what to include and how to show your skills"));
        assertThat(jdbc.queryForObject("SELECT grounding->'passages'->0->>'passage_id' FROM messages "
                + "WHERE sender = 'ASSISTANT'", String.class)).isEqualTo("cv-content#what-a-cv-is-for#0");
    }

    // --- FR-03 exceptions: retry message, nothing stored, no automatic retry ------------------------------

    @Test
    void anUnavailableModelGivesTheRetryMessageAndStoresNothing() throws Exception {
        generation.behaviour = messages -> {
            throw new ModelUnavailableException("connection refused");
        };

        ask(amara, start(amara), COVERED)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("An answer could not be produced right now. Please try again."));

        assertThat(generation.calls.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isZero();
    }

    @Test
    void anAnswerFailingTheSanityCheckGivesTheRetryMessageAndStoresNothing() throws Exception {
        generation.behaviour = messages -> new Generation("   ", "stop", 900, 0);

        ask(amara, start(amara), COVERED).andExpect(status().isServiceUnavailable());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isZero();
    }

    // --- item B4: the same endpoint streams to a caller that accepts text/event-stream ----------------------------

    private String streamed(String token, long conversation, String question) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).accept(MediaType.TEXT_EVENT_STREAM)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"" + question + "\"}"))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.startsWith("text/event-stream")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void aCallerThatAcceptsAnEventStreamGetsStepsThePiecesAndTheStoredMessage() throws Exception {
        String stream = streamed(amara, start(amara), COVERED);

        assertThat(stream).contains("event: status\ndata: {\"step\":\"understanding\"}")
                .contains("event: status\ndata: {\"step\":\"searching\"}")
                .contains("event: status\ndata: {\"step\":\"writing\"}")
                .contains("event: delta\ndata: {\"text\":\"Start with your contact details.\"}")
                .contains("event: done\ndata: {\"messageId\":");
        assertThat(stream.indexOf("understanding")).isLessThan(stream.indexOf("searching"));
        assertThat(stream.indexOf("searching")).isLessThan(stream.indexOf("\"writing\""));
        assertThat(stream.indexOf("\"writing\"")).isLessThan(stream.indexOf("event: delta"));
        assertThat(stream.indexOf("event: delta")).isLessThan(stream.indexOf("event: done"));
        // the stored message is the same one the plain endpoint would have returned
        assertThat(stream).contains("\"retrievedFrom\":[{\"documentId\":");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isEqualTo(2);
    }

    @Test
    void anUncoveredQuestionStreamsNoPiecesAndMakesNoModelCall() throws Exception {
        String stream = streamed(amara, start(amara), UNCOVERED);

        assertThat(stream).doesNotContain("event: delta").doesNotContain("\"writing\"").contains("event: done");
        assertThat(stream).contains(notCovered.text());
        assertThat(generation.calls.get()).isZero();
    }

    @Test
    void aFailureAfterTheStreamHasOpenedIsAnErrorEventAndStoresNothing() throws Exception {
        generation.behaviour = messages -> {
            throw new ModelUnavailableException("the model is down");
        };

        String stream = streamed(amara, start(amara), COVERED);

        assertThat(stream).contains("event: error\ndata: {\"status\":503,\"message\":\"An answer could not be produced right now. Please try again.\"}")
                .doesNotContain("event: done");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isZero();
    }

    @Test
    void anotherStudentsConversationIsAPlainNotFoundEvenToAStreamingCaller() throws Exception {
        long brians = start(studentToken("brian@strathmore.edu"));

        mvc.perform(post("/api/conversations/" + brians + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + COVERED + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAnswerTheCapCutOffIsStoredUpToItsLastCompleteSentence() throws Exception {
        generation.behaviour = messages -> new Generation("Keep it short. Use headings. Put your most", "length", 900, 180);

        ask(amara, start(amara), COVERED)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Keep it short. Use headings."));
    }

    // --- FR-03 acceptance: a follow-up's retrieval uses the previous question as well ---------------------

    @Test
    void aFollowUpIsRetrievedWithThePreviousQuestionAndCarriesTheEarlierExchange() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, FIRST).andExpect(status().isOk());
        embeddings.seen.clear();

        // On its own the follow-up embeds onto axis z and would not be covered; joined with the first, it is.
        ask(amara, conversation, FOLLOW_UP)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retrievedFrom.length()").value(2));

        assertThat(embeddings.seen).containsExactly(FOLLOW_UP, com.careerguidance.backend.knowledge.RetrievalService.joined(FIRST, FOLLOW_UP));
        List<ChatMessage> prompt = generation.prompts.getLast();
        assertThat(prompt).extracting(ChatMessage::role).containsExactly("system", "user", "assistant", "user");
        // Decision 65: the earlier question is carried with the passages it was answered from, as it was shown then,
        // so this prompt extends the last one.
        assertThat(prompt.get(1).content()).startsWith("Passages:").endsWith("Student's question: " + FIRST);
        assertThat(prompt.get(1).content()).isEqualTo(generation.prompts.get(generation.prompts.size() - 2).getLast().content());
    }

    @Test
    void aNewConversationCarriesNothingFromAnEarlierOne() throws Exception {
        ask(amara, start(amara), FIRST).andExpect(status().isOk());
        embeddings.seen.clear();

        ask(amara, start(amara), COVERED).andExpect(status().isOk());

        assertThat(embeddings.seen).containsExactly(COVERED);
        assertThat(generation.prompts.getLast()).extracting(ChatMessage::role).containsExactly("system", "user");
    }

    // --- NFR-11: one question in flight per student -------------------------------------------------------

    @Test
    void aSecondQuestionWhileTheFirstIsBeingAnsweredIsRefused() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        generation.behaviour = messages -> {
            inside.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new Generation("First answer.", "stop", 900, 3);
        };
        long conversation = start(amara);
        Future<Integer> first = threads.submit(() -> ask(amara, conversation, COVERED).andReturn().getResponse().getStatus());
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

        ask(amara, conversation, COVERED)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(
                        "You already have a question or a CV review in progress. Wait for it to finish, then try again."));

        release.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(generation.calls.get()).isEqualTo(1);
    }

    // --- FR-10 rule 7: an answer in flight for a student who is then deleted is discarded ----------------------

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void anAnswerBeingGeneratedForAStudentWhoIsThenDeletedIsDiscardedAndStoresNothing(CapturedOutput output)
            throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        generation.behaviour = messages -> {
            inside.countDown();
            awaitQuietly(release);
            return new Generation("An answer nobody will read.", "stop", 900, 3);
        };
        long conversation = start(amara);
        long amaraId = users.findByEmail("amara@strathmore.edu").orElseThrow().getId();
        Future<Integer> answering = threads.submit(() -> ask(amara, conversation, COVERED).andReturn().getResponse().getStatus());
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

        String admin = token("admin@test.local", "test-admin-password");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/admin/students/" + amaraId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isNoContent());
        release.countDown();

        assertThat(answering.get(10, TimeUnit.SECONDS)).isNotEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM conversations", Integer.class)).isZero();
        assertThat(users.findById(amaraId)).isEmpty();
        assertThat(guard.stateOf(amaraId)).isEqualTo(GenerationGuard.AnswerState.NONE);
        assertThat(output.getAll()).doesNotContain(COVERED);
    }

    // --- Decision 53, D2: a conversation is labelled by its first question ---------------------------------------

    @Test
    void aConversationIsLabelledByItsFirstQuestionCutAtAWordAndAnEmptyOneHasNoTitle() throws Exception {
        String longQuestion = "I am in third year and I would like to know which routes into data analysis are realistic";
        long asked = start(amara);
        ask(amara, asked, longQuestion).andExpect(status().isOk());
        ask(amara, asked, UNCOVERED).andExpect(status().isOk()); // a later question does not change the label
        long empty = start(amara);

        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].conversationId").value(empty))
                .andExpect(jsonPath("$[0].title").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$[1].conversationId").value(asked))
                .andExpect(jsonPath("$[1].title").value("I am in third year and I would like to know which routes\u2026"));
    }

    @Test
    void anotherStudentsQuestionsNeverAppearAsTitles() throws Exception {
        ask(amara, start(amara), COVERED).andExpect(status().isOk());
        String baraka = studentToken("baraka@strathmore.edu");
        start(baraka);

        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + baraka))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].title").value(org.hamcrest.Matchers.nullValue()));
    }

    // --- Decision 53, D5: the caller's own question, waiting or being answered ---------------------------------

    @Test
    void theAnswerStatusDescribesOnlyTheCallersOwnQuestionAndReturnsOneField() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        generation.behaviour = messages -> {
            inside.countDown();
            awaitQuietly(release);
            return new Generation("An answer.", "stop", 900, 3);
        };
        String baraka = studentToken("baraka@strathmore.edu");
        answerStatus(amara).andExpect(jsonPath("$.state").value("NONE"));

        long conversation = start(amara);
        Future<Integer> pending = threads.submit(() -> ask(amara, conversation, COVERED).andReturn().getResponse().getStatus());
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

        String own = answerStatus(amara).andExpect(jsonPath("$.state").value("ANSWERING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(own, "$")).containsOnlyKeys("state");
        answerStatus(baraka).andExpect(jsonPath("$.state").value("NONE"));

        release.countDown();
        assertThat(pending.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        answerStatus(amara).andExpect(jsonPath("$.state").value("NONE"));
    }

    @Test
    void aQuestionQueuedBehindAnotherStudentsIsWaitingThenAnswering() throws Exception {
        CountDownLatch amaraHasTheModel = new CountDownLatch(1);
        CountDownLatch releaseAmara = new CountDownLatch(1);
        CountDownLatch barakaHasTheModel = new CountDownLatch(1);
        CountDownLatch releaseBaraka = new CountDownLatch(1);
        generation.behaviour = messages -> {
            if (generation.calls.get() == 1) {
                amaraHasTheModel.countDown();
                awaitQuietly(releaseAmara);
            } else {
                barakaHasTheModel.countDown();
                awaitQuietly(releaseBaraka);
            }
            return new Generation("An answer.", "stop", 900, 3);
        };
        String baraka = studentToken("baraka@strathmore.edu");
        long amaraConversation = start(amara);
        long barakaConversation = start(baraka);

        Future<Integer> amaraAsks = threads.submit(() -> ask(amara, amaraConversation, COVERED).andReturn().getResponse().getStatus());
        assertThat(amaraHasTheModel.await(10, TimeUnit.SECONDS)).isTrue();
        Future<Integer> barakaAsks = threads.submit(() -> ask(baraka, barakaConversation, COVERED).andReturn().getResponse().getStatus());

        awaitState(baraka, "WAITING");
        answerStatus(amara).andExpect(jsonPath("$.state").value("ANSWERING"));

        releaseAmara.countDown();
        assertThat(amaraAsks.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(barakaHasTheModel.await(10, TimeUnit.SECONDS)).isTrue();
        answerStatus(baraka).andExpect(jsonPath("$.state").value("ANSWERING"));

        releaseBaraka.countDown();
        assertThat(barakaAsks.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        answerStatus(baraka).andExpect(jsonPath("$.state").value("NONE"));
    }

    @Test
    void theAnswerStatusIsForStudentsOnly() throws Exception {
        String admin = token("admin@test.local", "test-admin-password");
        mvc.perform(get("/api/conversations/answer-status").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/conversations/answer-status")).andExpect(status().isUnauthorized());
    }

    // --- access (NFR-05) and input ---------------------------------------------------------------------------

    @Test
    void anotherStudentsConversationDoesNotExistForYou() throws Exception {
        long conversation = start(amara);
        String baraka = studentToken("baraka@strathmore.edu");

        ask(baraka, conversation, COVERED).andExpect(status().isNotFound());
        messages(baraka, conversation).andExpect(status().isNotFound());
        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + baraka))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void administratorsAndAnonymousCallersCannotConverse() throws Exception {
        String admin = token("admin@test.local", "test-admin-password");
        mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/conversations")).andExpect(status().isUnauthorized());
    }

    @Test
    void aBlankQuestionIsRefusedByFieldAndTriggersNothing() throws Exception {
        ask(amara, start(amara), "   ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("question"));
        assertThat(embeddings.seen).isEmpty();
    }

    @Test
    void conversationsListNewestFirstAndReopenWithTheirMessages() throws Exception {
        long older = start(amara);
        ask(amara, older, COVERED).andExpect(status().isOk());
        long newer = start(amara);

        mvc.perform(get("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$[0].conversationId").value(newer))
                .andExpect(jsonPath("$[1].conversationId").value(older));
        messages(amara, older)
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].sender").value("STUDENT"))
                .andExpect(jsonPath("$[0].content").value(COVERED))
                .andExpect(jsonPath("$[0].retrievedFrom").isEmpty())
                .andExpect(jsonPath("$[1].sender").value("ASSISTANT"));
    }

    // --- Decision 48(f): the source credits every "Retrieved from:" line links to ---------------------------

    @Test
    void anySignedInUserCanReadTheSourceCredits() throws Exception {
        mvc.perform(get("/api/knowledge-base/credits").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10))
                .andExpect(jsonPath("$[?(@.sourceId == 'ONET31')].attribution").value(
                        org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("Louis Muiyuro Karanja"))));
        mvc.perform(get("/api/knowledge-base/credits")).andExpect(status().isUnauthorized());
    }

    // --- Item T1 / Decision 66: inline citations over passages numbered across the conversation ------------------

    static final String LAYOUTS = "What about CV layouts?";

    @Test
    void aFollowUpCanCiteAPassageCarriedFromAnEarlierTurnAndTheRecordSaysSo() throws Exception {
        long conversation = start(amara);
        // turn 1 retrieves cv-content (1) and star-method (2)
        generation.behaviour = messages -> new Generation("Start with your contact details [1]. Then the STAR method [2].",
                "stop", 900, 12);
        ask(amara, conversation, FIRST).andExpect(status().isOk())
                .andExpect(jsonPath("$.citations.length()").value(2));
        // turn 2 is a question about layouts, found in cv-structure (3) and star-method (4); it also leans on [1], which
        // turn 2 did not retrieve, and invents [9]
        embeddings.vectors.put(LAYOUTS, embeddings.axis(1));
        generation.behaviour = messages -> new Generation("Layouts differ [3]. Keep the basics [1]. They are made up [9].",
                "stop", 1500, 20);

        ask(amara, conversation, LAYOUTS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Layouts differ [3]. Keep the basics [1]. They are made up."))
                .andExpect(jsonPath("$.retrievedFrom[*].documentId").value(
                        org.hamcrest.Matchers.contains("cv-structure", "star-method", "cv-content")))
                .andExpect(jsonPath("$.citations[0].number").value(3))
                .andExpect(jsonPath("$.citations[0].source").value(1))
                .andExpect(jsonPath("$.citations[1].number").value(1))
                .andExpect(jsonPath("$.citations[1].source").value(3));

        // the prompt showed turn 1's passages under their own numbers and this turn's after them
        List<ChatMessage> prompt = generation.prompts.getLast();
        // each heading names where its guidance comes from, in rule 4's words (Decision 69(e)), from the real register
        assertThat(prompt.get(1).content()).contains("[1] cv-content (international guidance)\ntext of cv-content#what-a-cv-is-for#0")
                .contains("[2] star-method (UK guidance)");
        assertThat(prompt.getLast().content()).contains("[3] cv-structure (international guidance)").contains("[4] star-method (UK guidance)")
                .endsWith("Student's question: " + LAYOUTS);
        // the grounding record lists the carried passage beside the retrieved ones, marked as carried
        String grounding = jdbc.queryForObject("SELECT grounding::text FROM messages WHERE sender = 'ASSISTANT' "
                + "ORDER BY message_id DESC LIMIT 1", String.class);
        assertThat(grounding).contains("cv-content#what-a-cv-is-for#0").contains("\"carried\": true");
        List<?> passages = JsonPath.read(grounding, "$.passages");
        assertThat(passages).hasSize(3);
        assertThat(JsonPath.<List<String>>read(grounding, "$.passages[?(@.carried == true)].passage_id"))
                .containsExactly("cv-content#what-a-cv-is-for#0");
        // the notes record each marker with its passage and whether it was current or carried; the invented one is counted
        String meta = jdbc.queryForObject("SELECT meta::text FROM messages WHERE sender = 'ASSISTANT' "
                + "ORDER BY message_id DESC LIMIT 1", String.class);
        assertThat(JsonPath.<Integer>read(meta, "$.first_passage")).isEqualTo(3);
        assertThat(JsonPath.<String>read(meta, "$.citations[0].from")).isEqualTo("current");
        assertThat(JsonPath.<String>read(meta, "$.citations[1].from")).isEqualTo("carried");
        assertThat(JsonPath.<Integer>read(meta, "$.citations_removed")).isEqualTo(1);
    }

    @Test
    void anAnswerWithNoMarkersIsStoredNotFailed() throws Exception {
        ask(amara, start(amara), COVERED).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Start with your contact details."))
                .andExpect(jsonPath("$.citations").isEmpty())
                .andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void aDeclineBuiltFromRetrievedPassagesGetsNoTellMeMoreAndTheClickIsRefusedWithNothingGenerated() throws Exception {
        long conversation = start(amara);
        generation.behaviour = messages -> new Generation("The passages do not answer this question.", "stop", 900, 9);
        ask(amara, conversation, COVERED).andExpect(status().isOk())
                .andExpect(jsonPath("$.retrievedFrom.length()").value(2))
                .andExpect(jsonPath("$.actions").isEmpty());
        int calls = generation.calls.get();

        askMore(amara, conversation).andExpect(status().isConflict());

        assertThat(generation.calls.get()).isEqualTo(calls);
    }

    // --- Item X2 / Decision 66(g): "Tell me more" ------------------------------------------------------------

    @Test
    void tellMeMoreIsOfferedUnderAnAnswerFromPassagesAndAnswersFromThemWithNoNewRetrievalOrQuestion() throws Exception {
        long conversation = start(amara);
        generation.behaviour = messages -> new Generation("Start with your contact details [1].", "stop", 900, 12);
        ask(amara, conversation, COVERED).andExpect(status().isOk())
                .andExpect(jsonPath("$.actions[0].kind").value("MORE"))
                .andExpect(jsonPath("$.actions[0].label").value("Tell me more"));
        embeddings.seen.clear();
        generation.behaviour = messages -> new Generation("There is more to say [1]. And more [2].", "stop", 1000, 60);

        askMore(amara, conversation)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("There is more to say [1]. And more [2]."))
                .andExpect(jsonPath("$.retrievedFrom.length()").value(2))
                .andExpect(jsonPath("$.citations.length()").value(2))
                .andExpect(jsonPath("$.actions").isEmpty());

        assertThat(embeddings.seen).as("no retrieval and no intent: nothing was embedded").isEmpty();
        assertThat(generation.caps).as("generated under app.assistant.answer.more-max-tokens").containsExactly(400);
        List<ChatMessage> prompt = generation.prompts.getLast();
        assertThat(prompt).extracting(ChatMessage::role).containsExactly("system", "user", "assistant", "user");
        assertThat(prompt.getLast().content()).isEqualTo("Student's request: Tell me more.\n(Answer the previous question "
                + "more fully, in about 200 words, using the numbered passages already given in this conversation. Add "
                + "what your last answer left out instead of repeating it. Every rule above still applies.)");
        // the student's message is the button's fixed words, marked by the button, never by an intent
        List<Map<String, Object>> stored = jdbc.queryForList("SELECT content, meta::text AS meta FROM messages "
                + "WHERE sender = 'STUDENT' ORDER BY message_id");
        assertThat(stored.getLast().get("content")).isEqualTo("Tell me more");
        assertThat((String) stored.getLast().get("meta")).contains("\"more\": true");
        // its grounding is the passages of the answer it extends
        String grounding = jdbc.queryForObject("SELECT grounding::text FROM messages WHERE sender = 'ASSISTANT' "
                + "ORDER BY message_id DESC LIMIT 1", String.class);
        assertThat(JsonPath.<List<String>>read(grounding, "$.passages[*].passage_id"))
                .containsExactly("cv-content#what-a-cv-is-for#0", "star-method#the-star-method#0");
    }

    @Test
    void tellMeMoreIsRefusedWithNothingGeneratedAfterAnAnswerThatWasItselfTellMeMoreAndAfterANotCoveredReply()
            throws Exception {
        long conversation = start(amara);
        generation.behaviour = messages -> new Generation("Start with your contact details [1].", "stop", 900, 12);
        ask(amara, conversation, COVERED).andExpect(status().isOk());
        askMore(amara, conversation).andExpect(status().isOk());
        int calls = generation.calls.get();

        askMore(amara, conversation).andExpect(status().isConflict());

        long uncovered = start(amara);
        ask(amara, uncovered, UNCOVERED).andExpect(status().isOk());
        askMore(amara, uncovered).andExpect(status().isConflict());
        askMore(amara, start(amara)).andExpect(status().isConflict());
        assertThat(generation.calls.get()).isEqualTo(calls);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM messages WHERE content = 'Tell me more'", Integer.class))
                .as("a refused request stores nothing").isEqualTo(1);
    }

    @Test
    void tellMeMoreInAnotherStudentsConversationDoesNotExist() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, COVERED).andExpect(status().isOk());
        String baraka = studentToken("baraka@strathmore.edu");

        askMore(baraka, conversation).andExpect(status().isNotFound());
    }

    @Test
    void aQuestionTheKnowledgeBaseDoesNotCoverStillMakesNoModelCallAfterAConversationWithCitations() throws Exception {
        long conversation = start(amara);
        ask(amara, conversation, COVERED).andExpect(status().isOk());
        int calls = generation.calls.get();

        ask(amara, conversation, UNCOVERED).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(notCovered.text()))
                .andExpect(jsonPath("$.actions").isEmpty());

        assertThat(generation.calls.get()).isEqualTo(calls);
    }

    // --- flows (items G1, G4): a conversation started in one -----------------------------------------------------------

    private static final String REVIEW_FEEDBACK = """
            {"content":[{"section":"Experience","quote":"Built a school website.","change":"Say what the website was for."}],
             "structure":[],"presentation":[],"relevance":null,
             "checks":{"produced":1,"kept":1,"quotesNotFound":0,"rewritesDropped":0,"wordingDropped":0,"skillsDowngraded":0,"labelsDropped":0}}""";

    private long startIn(String token, String body) throws Exception {
        String created = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.conversationId")).longValue();
    }

    @Test
    void aConversationStartedInOnboardingOpensWithTheFirstQuestionAndTheNextAnswerIsTheFlowsWithNoModelCallAndNothingSaved()
            throws Exception {
        embeddings.vectors.put("BBIT", embeddings.axis(0));

        long id = startIn(amara, "{\"flow\": \"onboarding\"}");

        mvc.perform(get("/api/conversations/" + id + "/messages").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sender").value("ASSISTANT"))
                .andExpect(jsonPath("$[0].content").value(org.hamcrest.Matchers.containsString("Which degree programme")));
        assertThat(jdbc.queryForObject("SELECT state->>'flow' FROM conversations WHERE conversation_id = ?", String.class, id))
                .isEqualTo("onboarding");

        ask(amara, id, "BBIT").andExpect(status().isOk()).andExpect(jsonPath("$.cards[0].action").value("SET_PROGRAMME"))
                .andExpect(jsonPath("$.cards[0].programme").value("BBIT"));

        assertThat(generation.calls.get()).as("the flow makes no model call").isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles", Integer.class))
                .as("the flow saves nothing: the student's press does").isZero();
    }

    @Test
    void aConversationAboutAReviewIsOpenedOnlyForItsOwnerAndOnlyTheOwnersPromptCarriesIt() throws Exception {
        String baraka = studentToken("baraka@strathmore.edu");
        long owner = jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, "amara@strathmore.edu");
        jdbc.update("INSERT INTO cv_reviews (user_id, career_id, submitted_cv, structured_feedback, grounding, created_at) "
                + "VALUES (?, NULL, 'Built a school website.', CAST(? AS jsonb), '{}'::jsonb, now())", owner, REVIEW_FEEDBACK);
        long review = jdbc.queryForObject("SELECT max(cv_review_id) FROM cv_reviews", Long.class);
        embeddings.vectors.put("Explain the first suggestion", embeddings.axis(0));

        long id = startIn(amara, "{\"flow\": \"cv-coaching\", \"cvReviewId\": " + review + "}");
        ask(amara, id, "Explain the first suggestion").andExpect(status().isOk());

        String rules = generation.prompts.getLast().get(0).content();
        assertThat(rules).contains("[review]").contains("Say what the website was for")
                .contains("Never write, rewrite or correct a line of the student's CV")
                .contains("rule 1 has one addition: you may also use the review");

        mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + baraka)
                .contentType(MediaType.APPLICATION_JSON).content("{\"flow\": \"cv-coaching\", \"cvReviewId\": " + review + "}"))
                .andExpect(status().isNotFound());
        long theirs = start(baraka);
        ask(baraka, theirs, COVERED).andExpect(status().isOk());
        assertThat(generation.prompts.getLast().get(0).content()).doesNotContain("[review]")
                .doesNotContain("Say what the website was for");
        mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"flow\": \"nonsense\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void aReviewTagTheModelWritesAsIfItWereACitationIsTakenOutBeforeTheAnswerIsStoredAndCounted() throws Exception {
        long owner = jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, "amara@strathmore.edu");
        jdbc.update("INSERT INTO cv_reviews (user_id, career_id, submitted_cv, structured_feedback, grounding, created_at) "
                + "VALUES (?, NULL, 'Built a school website.', CAST(? AS jsonb), '{}'::jsonb, now())", owner, REVIEW_FEEDBACK);
        long review = jdbc.queryForObject("SELECT max(cv_review_id) FROM cv_reviews", Long.class);
        embeddings.vectors.put("What should I fix first?", embeddings.axis(0));
        generation.behaviour = messages -> new Generation("Your review suggests saying what the website was for [review]. "
                + "It matters because a reader looks for results [1].", "stop", 900, 30);
        long id = startIn(amara, "{\"flow\": \"cv-coaching\", \"cvReviewId\": " + review + "}");

        ask(amara, id, "What should I fix first?").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Your review suggests saying what the website was for. "
                        + "It matters because a reader looks for results [1]."));

        assertThat(jdbc.queryForObject("SELECT meta->>'review_tags_removed' FROM messages WHERE conversation_id = ? "
                + "AND sender = 'ASSISTANT' ORDER BY message_id DESC LIMIT 1", String.class, id)).isEqualTo("1");
    }

    @Test
    void aWordingFailureInACoachingAnswerGetsItsOwnSentenceNotTheOneAboutWritingLines() throws Exception {
        long owner = jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, "amara@strathmore.edu");
        jdbc.update("INSERT INTO cv_reviews (user_id, career_id, submitted_cv, structured_feedback, grounding, created_at) "
                + "VALUES (?, NULL, 'Built a school website.', CAST(? AS jsonb), '{}'::jsonb, now())", owner, REVIEW_FEEDBACK);
        long review = jdbc.queryForObject("SELECT max(cv_review_id) FROM cv_reviews", Long.class);
        embeddings.vectors.put("How good is it?", embeddings.axis(0));
        generation.behaviour = messages -> new Generation("Your CV would score 7 out of 10.", "stop", 900, 12);
        long id = startIn(amara, "{\"flow\": \"cv-coaching\", \"cvReviewId\": " + review + "}");

        ask(amara, id, "How good is it?").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("I can't put that in terms of marks or chances. Ask me about any suggestion in "
                        + "your review, and I will explain it."));
    }

    @Test
    void anExplorationSaysTheAnswersBackInTheStudentsWordsWithNoModelCallThenTheSentenceTheCardsAndTheFlowEnds() throws Exception {
        long id = startIn(amara, "{\"flow\": \"exploration\"}");

        ask(amara, id, "drawing, football").andExpect(status().isOk());
        ask(amara, id, "maths").andExpect(status().isOk());
        ask(amara, id, "a steady income").andExpect(status().isOk());
        ask(amara, id, "I must stay in Nairobi").andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.startsWith("Here is what you told me, in your own words.\n"
                        + "What you enjoy: drawing, football\nWhat you feel confident doing: maths\n"
                        + "What you want a career to give you: a steady income\nWhat limits your choices: I must stay in Nairobi\n\n")))
                .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.endsWith("To see careers ranked from your profile, add what "
                        + "you want to keep below, then press Show me my career recommendations.")))
                .andExpect(jsonPath("$.cards[0].action").value("ADD_INTERESTS"))
                .andExpect(jsonPath("$.actions[0].label").value("Show me my career recommendations"))
                .andExpect(jsonPath("$.retrievedFrom").isEmpty());

        assertThat(generation.calls.get()).as("the exploration makes no model call (Decision 72)").isZero();
        assertThat(jdbc.queryForObject("SELECT state->>'flow' FROM conversations WHERE conversation_id = ?", String.class, id))
                .as("the flow ends").isEqualTo("guidance");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles", Integer.class))
                .as("nothing is saved without the student's press").isZero();
    }


    /**
     * Muiyuro's transcript of 2026-10-21 (where-to-start plan, §1), the part Phase 1 answers: after the four answers he gave,
     * "okay now what?" was refused as not covered, and "what should i do now?" asked the four questions again. Now both get the
     * answer built by rule from the student's progress, with no model call, and the exploration is not restarted. (The shallow
     * questions and the unchanged careers of the same transcript are Phase 2's, Decision 83.)
     */
    @Test
    void theWhereToStartTranscriptHasNoDeadEndAfterTheExplorationAndDoesNotRestartIt() throws Exception {
        long id = startIn(amara, "{\"flow\": \"exploration\"}");
        ask(amara, id, "chess").andExpect(status().isOk());
        ask(amara, id, "surveilance").andExpect(status().isOk());
        ask(amara, id, "a purpose").andExpect(status().isOk());
        ask(amara, id, "nothing").andExpect(status().isOk());

        for (String vague : List.of("okay now what?", "what should i do now?")) {
            ask(amara, id, vague).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.startsWith(
                            com.careerguidance.backend.assistant.WhatNext.AFTER_EXPLORATION)))
                    .andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.not(
                            org.hamcrest.Matchers.containsString("What kinds of activities do you enjoy"))))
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

    // --- helpers -------------------------------------------------------------------------------------------------

    private ResultActions askMore(String token, long conversation) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"Tell me more\", \"more\": true}"));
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

    private long start(String token) throws Exception {
        String body = mvc.perform(post("/api/conversations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.conversationId")).longValue();
    }

    private ResultActions ask(String token, long conversation, String question) throws Exception {
        return mvc.perform(post("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \"" + question + "\"}"));
    }

    private ResultActions answerStatus(String token) throws Exception {
        return mvc.perform(get("/api/conversations/answer-status").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    /** Polls the status call until it reports the expected state (or fails after ten seconds). */
    private void awaitState(String token, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String state = "";
        while (System.nanoTime() < deadline) {
            state = JsonPath.read(answerStatus(token).andReturn().getResponse().getContentAsString(), "$.state");
            if (expected.equals(state)) {
                return;
            }
            Thread.sleep(20);
        }
        assertThat(state).isEqualTo(expected);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private ResultActions messages(String token, long conversation) throws Exception {
        return mvc.perform(get("/api/conversations/" + conversation + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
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
