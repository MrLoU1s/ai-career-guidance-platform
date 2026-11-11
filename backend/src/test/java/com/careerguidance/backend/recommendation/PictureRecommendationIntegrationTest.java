package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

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
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.picture.CareerPictures;
import com.careerguidance.backend.picture.PictureReader;
import com.careerguidance.backend.picture.StudentPicture;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Sprint 6B's done-when lines and item 6B.8's cases (Decision 102; v2 plan 6.20), under the picture method, the default, through the
 * real security filter chain, a real PostgreSQL and the real careers dataset with its pictures; the recommender and the model are
 * stubbed (no test calls Fireworks or Ollama: AGENTS.md section 8), and the picture's reader is run directly, since background work is
 * off in tests.
 * <ul>
 * <li>both lists come from the one scorer; a profile change moves the interest list (R-7);</li>
 * <li>a student with only a check, or only a profile, gets a list that says what would improve it (N-1);</li>
 * <li>a stored list and an explanation are tied to the picture's version and rebuilt when it changes (N-9);</li>
 * <li>a keep card's rulings set a career aside everywhere (N-3, N-2); an avoided kind is never a reason;</li>
 * <li>the reader sends only what is unread, as data, never a distress line, and keeps only allowed values;</li>
 * <li>the picture is the student's own: another's entry cannot be changed or removed; memory off takes away what came from memory.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RecommendationEndpointIntegrationTest.FakeRecommenderConfig.class,
        FusedRecommendationIntegrationTest.StubModelConfig.class, PictureRecommendationIntegrationTest.StubReaderConfig.class})
class PictureRecommendationIntegrationTest {

    /** The picture reader's model: answers with the replies queued, in order, and keeps every prompt. */
    static class StubReader implements InterestQuestionModel {

        final List<List<ChatMessage>> prompts = new ArrayList<>();
        final Deque<String> replies = new ArrayDeque<>();

        @Override
        public String complete(List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            prompts.add(messages);
            return replies.isEmpty() ? "{\"readings\": []}" : replies.removeFirst();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StubReaderConfig {

        @Bean
        @Primary
        StubReader stubReader() {
            return new StubReader();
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
    private CareersImporter importer;
    @Autowired
    private MemoryStore memory;
    @Autowired
    private StubReader reader;
    @Autowired
    private FusedRecommendationIntegrationTest.StubModel explainer;
    @Autowired
    private RecommendationEndpointIntegrationTest.FakeRecommender recommender;
    @Autowired
    private CareerRanking ranking;
    @Autowired
    private PictureReader pictureReader;
    @Autowired
    private StudentPicture picture;
    @Autowired
    private CareerPictures careerPictures;

    private String amara;
    private String bola;
    private long amaraId;
    private long bolaId;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        recommender.reset();
        ranking.refresh();
        reader.prompts.clear();
        reader.replies.clear();
        explainer.prompts.clear();
        explainer.replies.clear();
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = idOf("amara@strathmore.edu");
        bolaId = idOf("bola@strathmore.edu");
        jdbc.update("UPDATE users SET memory_enabled = true WHERE role = 'STUDENT'");
    }

    // ---- N-1: a list from whatever is known --------------------------------------------------------------------------------------

    @Test
    void aStudentWithOnlyACheckGetsAListThatSaysWhatWouldImproveIt() throws Exception {
        check(amara);

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$.results[*].careerId")).hasSize(5);
        assertThat(JsonPath.<String>read(body, "$.improve")).contains("programme and skills");
        // nothing the student brings, so no text was matched
        assertThat(recommender.ranks).noneMatch(r -> r.query() != null);
        assertThat(jdbc.queryForObject("SELECT ranking_config FROM recommendations", String.class)).contains("\"method\":\"picture-v3\"")
                .contains("picture_version");
        // the interest list is there too, and says it took in the lines kept from the check
        assertThat(JsonPath.<Boolean>read(interestList(amara), "$.orderedByFacets")).isTrue();
    }

    @Test
    void aStudentWithOnlyAProfileGetsAListThatSaysWhatWouldImproveIt() throws Exception {
        saveProfile(amara, "Bachelor of Science in Nursing", "Active Listening", null);

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$.results[*].careerId")).hasSize(5);
        assertThat(JsonPath.<String>read(body, "$.improve")).contains("interest check");
        assertThat(recommender.ranks).anyMatch(r -> r.query() != null && r.query().contains("Active Listening"));
        // a student about whom nothing is known is refused, and nothing is stored
        String refused = recommend(bola).andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertThat(refused).contains("interest check");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendations WHERE user_id = ?", Long.class, bolaId)).isZero();
    }

    // ---- R-7: both lists from the scorer; a profile change moves the interest list --------------------------------------------------

    @Test
    void aProfileChangeMovesTheInterestListAndItsReasonsNameTheMatchingWork() throws Exception {
        saveProfile(amara, null, null, "looking after patients");
        reader.replies.add(reading(1, "caring", "for", "strong", "looking after patients"));
        assertThat(pictureReader.read(amaraId)).isEqualTo(1);
        String first = interestList(amara);
        List<String> caring = JsonPath.read(first, "$.results[*].careerId");
        assertThat(JsonPath.<List<String>>read(first, "$.results[*].reason")).allSatisfy(reason -> assertThat(reason)
                .startsWith("Why it is listed: it involves caring for people's health"));

        saveProfile(amara, null, null, "building websites");
        reader.replies.add(reading(1, "computers", "for", "strong", "building websites"));
        assertThat(pictureReader.read(amaraId)).isEqualTo(1);
        String second = interestList(amara);

        assertThat(JsonPath.<List<String>>read(second, "$.results[*].careerId")).doesNotContainAnyElementsOf(caring);
        assertThat(JsonPath.<List<String>>read(second, "$.results[*].reason"))
                .allSatisfy(reason -> assertThat(reason).contains("working with computers and software"));
        // the main list reads the same picture: its first career is the interest list's first, since nothing else is known
        assertThat(JsonPath.<String>read(recommend(amara).andReturn().getResponse().getContentAsString(), "$.results[0].careerId"))
                .isEqualTo(JsonPath.<String>read(second, "$.results[0].careerId"));
    }

    @Test
    void anAvoidedKindPushesItsCareersDownAndIsNeverAReason() throws Exception {
        saveProfile(amara, null, null, "helping people, but not stuck at a desk");
        reader.replies.add("{\"readings\": [{\"number\": 1, \"work\": [{\"kind\": \"supporting\", \"direction\": \"for\", "
                + "\"strength\": \"strong\", \"words\": \"helping people\"}, {\"kind\": \"desk\", \"direction\": \"against\", "
                + "\"strength\": \"strong\", \"words\": \"not stuck at a desk\"}], \"facts\": [], \"constraints\": [], "
                + "\"rules_out\": [], \"rules_in\": []}]}");
        pictureReader.read(amaraId);

        String body = interestList(amara);

        assertThat(JsonPath.<List<String>>read(body, "$.results[*].reason"))
                .allSatisfy(reason -> assertThat(reason).doesNotContainIgnoringCase("desk"));
        // every listed career has less desk work than the most desk-bound career that supports people
        int desk = careerPictures.kinds().indexOf("desk");
        for (String id : JsonPath.<List<String>>read(body, "$.results[*].careerId")) {
            assertThat(careerPictures.of(id)[desk]).isLessThan(0.9);
        }
    }

    // ---- N-9: tied to the picture's version ----------------------------------------------------------------------------------------

    @Test
    void aStoredListAndAnExplanationAreRebuiltWhenThePictureChanges() throws Exception {
        check(amara);
        saveProfile(amara, "Bachelor of Science in Computer Science", "Programming", null);
        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String career = JsonPath.read(body, "$.results[0].careerId");
        explainer.replies.add(CLEAN);
        explain(amara, career).andExpect(status().isOk());
        explain(amara, career).andExpect(status().isOk());
        assertThat(explainer.prompts).hasSize(1);
        String prompt = explainer.prompts.get(0).get(1).content();
        assertThat(prompt).contains("[matching_work]").contains("Kinds of work they want");

        // the programme is read (mildly wanted): the picture changes, so the next list records a new version and the text is rewritten
        reader.replies.add(reading(1, "computers", "for", "mild", "Computer Science"));
        pictureReader.read(amaraId);
        recommend(amara).andExpect(status().isOk());
        List<String> versions = jdbc.queryForList("SELECT ranking_config FROM recommendations ORDER BY recommendation_id", String.class);
        assertThat(versions).hasSize(2);
        assertThat(versions.get(0)).isNotEqualTo(versions.get(1));
        explainer.replies.add(CLEAN);
        explain(amara, career).andExpect(status().isOk());
        assertThat(explainer.prompts).hasSize(2);
    }

    // ---- N-3 and N-2: a keep card's rulings set a career aside everywhere ----------------------------------------------------------

    @Test
    void aDecisionKeptFromACardSetsItsCareersAsideInEveryList() throws Exception {
        check(amara);
        List<String> before = JsonPath.read(recommend(amara).andReturn().getResponse().getContentAsString(), "$.results[*].careerId");
        String ruledOut = before.get(0);
        mvc.perform(post("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\": \"I have decided this career is not for me\", \"kind\": \"DECISION\", \"rulesOut\": [\""
                        + ruledOut + "\", \"C999\"]}"))
                .andExpect(status().isCreated());

        assertThat(JsonPath.<List<String>>read(recommend(amara).andReturn().getResponse().getContentAsString(), "$.results[*].careerId"))
                .doesNotContain(ruledOut);
        assertThat(JsonPath.<List<String>>read(interestList(amara), "$.results[*].careerId")).doesNotContain(ruledOut);
        // an identifier that is not an active career is not kept; another student's lists are untouched
        assertThat(jdbc.queryForList("SELECT value FROM student_picture WHERE entry_type = 'rules-out'", String.class))
                .containsExactly(ruledOut);
        check(bola);
        assertThat(JsonPath.<List<String>>read(recommend(bola).andReturn().getResponse().getContentAsString(), "$.results[*].careerId"))
                .contains(ruledOut);
        // deleting the decision brings the career back
        long item = jdbc.queryForObject("SELECT fact_id FROM student_facts WHERE user_id = ? AND kind = 'DECISION'", Long.class, amaraId);
        mvc.perform(delete("/api/memory/" + item).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        assertThat(JsonPath.<List<String>>read(recommend(amara).andReturn().getResponse().getContentAsString(), "$.results[*].careerId"))
                .contains(ruledOut);
    }

    // ---- the reader --------------------------------------------------------------------------------------------------------------

    @Test
    void theReaderSendsOnlyUnreadStatementsAsDataNeverADistressLineAndKeepsOnlyAllowedValues() throws Exception {
        memory.remember(amaraId, Memory.Kind.GOAL, "I want to run my own clinic one day");
        memory.remember(amaraId, Memory.Kind.CONSTRAINT, "I cannot afford a master's degree");
        memory.remember(amaraId, Memory.Kind.NOTE, "I want to kill myself");
        reader.replies.add("{\"readings\": ["
                + "{\"number\": 1, \"work\": [], \"facts\": [], \"constraints\": [\"no-masters\", \"no-such-limit\"], "
                + "\"rules_out\": [], \"rules_in\": []}, "
                + "{\"number\": 2, \"work\": [{\"kind\": \"caring\", \"direction\": \"for\", \"strength\": \"strong\", \"words\": \"clinic\"}, "
                + "{\"kind\": \"astronaut\", \"direction\": \"for\", \"strength\": \"strong\", \"words\": \"x\"}, "
                + "{\"kind\": \"business\", \"direction\": \"sideways\", \"strength\": \"strong\", \"words\": \"x\"}], "
                + "\"facts\": [], \"constraints\": [\"no-exam\"], \"rules_out\": [\"C001\"], \"rules_in\": []}]}");

        assertThat(pictureReader.read(amaraId)).isEqualTo(3);

        assertThat(reader.prompts).hasSize(1);
        String sent = reader.prompts.get(0).get(1).content();
        assertThat(sent).contains("[statements]").contains("master's degree").contains("own clinic").doesNotContain("kill myself");
        // only allowed values were kept: one kind, one limit, and nothing ruled out by a goal
        assertThat(jdbc.queryForList("SELECT kind FROM student_picture WHERE entry_type = 'work'", String.class)).containsExactly("caring");
        assertThat(jdbc.queryForList("SELECT value FROM student_picture WHERE entry_type = 'constraint'", String.class))
                .containsExactly("no-masters");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_picture WHERE entry_type = 'rules-out'", Long.class)).isZero();
        // read once: nothing new, no second call
        assertThat(pictureReader.read(amaraId)).isZero();
        assertThat(reader.prompts).hasSize(1);
    }

    @Test
    void moreStatementsThanOneCallTakesAreAllReadInOneJob() throws Exception {
        for (int i = 1; i <= 14; i++) {
            memory.remember(amaraId, Memory.Kind.GOAL, "Goal number " + i + " about teaching children");
        }
        reader.replies.add(readings(12));
        reader.replies.add(readings(2));

        assertThat(pictureReader.read(amaraId)).isEqualTo(14);

        assertThat(reader.prompts).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM picture_sources WHERE user_id = ?", Long.class, amaraId)).isEqualTo(14);
        assertThat(picture.current(amaraId).unread()).isEmpty();
    }

    private static String readings(int count) {
        List<String> each = new ArrayList<>();
        for (int n = 1; n <= count; n++) {
            each.add("{\"number\": " + n + ", \"work\": [{\"kind\": \"teaching\", \"direction\": \"for\", \"strength\": \"strong\", "
                    + "\"words\": \"teaching children\"}], \"facts\": [], \"constraints\": [], \"rules_out\": [], \"rules_in\": []}");
        }
        return "{\"readings\": [" + String.join(", ", each) + "]}";
    }

    // ---- the picture is the student's own --------------------------------------------------------------------------------------

    @Test
    void thePictureIsTheStudentsOwnAndAChangedEntryStaysWhenItsSourceGoes() throws Exception {
        Memory goal = memory.remember(amaraId, Memory.Kind.GOAL, "I want to work outdoors with animals").orElseThrow();
        reader.replies.add(reading(1, "nature", "for", "strong", "outdoors with animals"));
        pictureReader.read(amaraId);
        mvc.perform(get("/api/picture")).andExpect(status().isUnauthorized());
        String mine = mvc.perform(get("/api/picture").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(mine, "$.wanted[*].label")).containsExactly("Plants, animals and the land");
        long entry = ((Number) JsonPath.read(mine, "$.wanted[0].id")).longValue();
        assertThat(JsonPath.<List<Object>>read(mvc.perform(get("/api/picture").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andReturn().getResponse().getContentAsString(), "$.wanted")).isEmpty();

        // another student can neither change nor remove it
        change(bola, entry, "against", "strong").andExpect(status().isNotFound());
        mvc.perform(delete("/api/picture/" + entry).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNotFound());
        // the student turns it round; it becomes theirs and stays when the memory item it came from is deleted
        change(amara, entry, "against", "mild").andExpect(status().isNoContent());
        memory.delete(amaraId, goal.id());
        String after = mvc.perform(get("/api/picture").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andReturn().getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(after, "$.avoided[*].source")).containsExactly("you");
        mvc.perform(delete("/api/picture/" + entry).header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_picture WHERE user_id = ?", Long.class, amaraId)).isZero();
    }

    @Test
    void memorySwitchedOffTakesAwayWhatCameFromMemoryAndLeavesTheProfilesPart() throws Exception {
        memory.remember(amaraId, Memory.Kind.GOAL, "I want to teach");
        saveProfile(amara, null, null, "drawing and painting");
        reader.replies.add("{\"readings\": [{\"number\": 1, \"work\": [{\"kind\": \"creating\", \"direction\": \"for\", \"strength\": "
                + "\"strong\", \"words\": \"drawing\"}], \"facts\": [], \"constraints\": [], \"rules_out\": [], \"rules_in\": []}, "
                + "{\"number\": 2, \"work\": [{\"kind\": \"teaching\", \"direction\": \"for\", \"strength\": \"strong\", \"words\": "
                + "\"teach\"}], \"facts\": [], \"constraints\": [], \"rules_out\": [], \"rules_in\": []}]}");
        pictureReader.read(amaraId);
        assertThat(picture.current(amaraId).work()).extracting(StudentPicture.Entry::kind).containsExactlyInAnyOrder("creating", "teaching");

        mvc.perform(put("/api/memory/switch").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\": false}")).andExpect(status().isOk());

        assertThat(picture.current(amaraId).work()).extracting(StudentPicture.Entry::kind).containsExactly("creating");
    }

    // ---- Sprint 8E.3: the student adds a kind of work from the list ----------------------------------------------------------------

    @Test
    void aStudentAddsAKindOfWorkFromTheListAsTheirOwnAndOnlyForThemselves() throws Exception {
        mvc.perform(post("/api/picture").contentType(MediaType.APPLICATION_JSON).content("{\"kind\": \"outdoors\", \"direction\": \"for\"}"))
                .andExpect(status().isUnauthorized());
        // an administrator is refused: the picture is a student's
        String admin = JsonPath.read(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"admin@test.local\",\"password\":\"Test-Fixture-Value-7!\"}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        addKind(admin, "outdoors", "for").andExpect(status().isForbidden());

        String made = addKind(amara, "outdoors", "for").andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("outdoors"))
                .andExpect(jsonPath("$.label").value("Working outdoors")).andExpect(jsonPath("$.strength").value("strong"))
                .andExpect(jsonPath("$.source").value("you")).andReturn().getResponse().getContentAsString();
        long entry = ((Number) JsonPath.read(made, "$.id")).longValue();

        // it is the caller's: Amara's list holds it, Bola's holds nothing, and the row names Amara
        assertThat(jdbc.queryForList("SELECT user_id FROM student_picture WHERE entry_id = ?", Long.class, entry)).containsExactly(amaraId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_picture WHERE user_id = ?", Long.class, bolaId)).isZero();
        String mine = mvc.perform(get("/api/picture").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andReturn().getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(mine, "$.wanted[*].kind")).containsExactly("outdoors");
        // the sheet's list no longer offers it, and still offers the rest
        assertThat(JsonPath.<List<String>>read(mine, "$.available[*].kind")).doesNotContain("outdoors").contains("computers", "caring");
        String bolas = mvc.perform(get("/api/picture").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andReturn().getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(bolas, "$.available[*].kind")).contains("outdoors");

        // being the student's own, it stays when nothing about any source of it exists, and it is theirs to change or remove
        picture.current(amaraId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_picture WHERE entry_id = ?", Long.class, entry)).isEqualTo(1);
        change(amara, entry, "against", "mild").andExpect(status().isNoContent());
        change(bola, entry, "against", "mild").andExpect(status().isNotFound());
    }

    @Test
    void aKindThatIsNotOnTheListAndOneAlreadyHadAreRefused() throws Exception {
        // nothing typed: only the platform's kinds, and a direction
        addKind(amara, "my own invention", "for").andExpect(status().isBadRequest());
        addKind(amara, "", "for").andExpect(status().isBadRequest());
        addKind(amara, "caring", "sideways").andExpect(status().isBadRequest());
        addKind(amara, "caring", null).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_picture WHERE user_id = ?", Long.class, amaraId)).isZero();

        addKind(amara, "caring", "for").andExpect(status().isCreated());
        // a kind already in either list is a conflict, in the same direction or the other; nothing is added or changed
        addKind(amara, "caring", "for").andExpect(status().isConflict());
        addKind(amara, "caring", "against").andExpect(status().isConflict());
        assertThat(jdbc.queryForList("SELECT direction FROM student_picture WHERE user_id = ? AND kind = 'caring'", String.class, amaraId))
                .containsExactly("for");
        // a kind that came from somewhere else (a kept line, a mark) counts as had too
        jdbc.update("INSERT INTO student_picture (user_id, entry_type, kind, direction, strength, source, source_ref, source_digest, "
                + "created_at) VALUES (?, 'work', 'computers', 'for', 'mild', 'memory', '1', 'x', now())", amaraId);
        addKind(amara, "computers", "for").andExpect(status().isConflict());
    }

    @Test
    void anAddedKindMovesTheListsAndOnlyTheStudentsOwn() throws Exception {
        // with nothing known there is no list; once a kind is added there is one, made from it
        recommend(amara).andExpect(status().isConflict());
        addKind(amara, "computers", "for").andExpect(status().isCreated());
        addKind(bola, "caring", "for").andExpect(status().isCreated());

        String hers = interestList(amara);
        String his = interestList(bola);
        assertThat(JsonPath.<List<String>>read(hers, "$.results[*].reason"))
                .allSatisfy(reason -> assertThat(reason).contains("working with computers and software"));
        assertThat(JsonPath.<List<String>>read(his, "$.results[*].reason"))
                .allSatisfy(reason -> assertThat(reason).contains("caring for people's health"));
        assertThat(JsonPath.<List<String>>read(his, "$.results[*].careerId"))
                .doesNotContainAnyElementsOf(JsonPath.<List<String>>read(hers, "$.results[*].careerId"));
        // the main list reads the same picture, and the picture's version is what its stored copy is tied to
        String main = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(main, "$.results[0].careerId")).isEqualTo(JsonPath.<String>read(hers, "$.results[0].careerId"));
        assertThat(jdbc.queryForObject("SELECT ranking_config FROM recommendations WHERE user_id = ?", String.class, amaraId))
                .contains("picture_version");
    }

    private ResultActions addKind(String token, String kind, String direction) throws Exception {
        return mvc.perform(post("/api/picture").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\": " + (kind == null ? "null" : "\"" + kind + "\"") + ", \"direction\": "
                        + (direction == null ? "null" : "\"" + direction + "\"") + "}"));
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------------------

    private static final String CLEAN = "{\"why\": \"You said you enjoy building software, and this work is about designing and "
            + "writing programs.\", \"what_it_takes\": \"You have not shown testing yet; a course unit or a small project would build it.\"}";

    private static String reading(int number, String kind, String direction, String strength, String words) {
        return "{\"readings\": [{\"number\": " + number + ", \"work\": [{\"kind\": \"" + kind + "\", \"direction\": \"" + direction
                + "\", \"strength\": \"" + strength + "\", \"words\": \"" + words + "\"}], \"facts\": [], \"constraints\": [], "
                + "\"rules_out\": [], \"rules_in\": []}]}";
    }

    /**
     * Takes the adaptive interest check as a student who likes analysing (Decision 102, R-5): the opener's figures-and-records
     * choice and "I'd enjoy it" to finding patterns in survey answers, keeping the two lines it says back.
     */
    private void check(String token) throws Exception {
        mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"asked\": [{\"id\": \"Q00\", \"choice\": 3}, {\"id\": \"A046\", \"answer\": \"enjoy\"}], \"lines\": "
                        + "[{\"kind\": \"data\", \"direction\": \"for\", \"edited\": false}, {\"kind\": \"computers\", "
                        + "\"direction\": \"for\", \"edited\": false}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));
    }

    private void saveProfile(String token, String programme, String skill, String note) throws Exception {
        mvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"declaredSkills\": " + (skill == null ? "[]" : "[\"" + skill + "\"]") + ", \"interests\": [], "
                        + "\"courseHistory\": {\"programme\": " + (programme == null ? "null" : "\"" + programme + "\"")
                        + ", \"courses\": []}, \"personalConstraints\": [], \"aspiration\": " + (note == null ? "\"\"" : "\"" + note + "\"")
                        + "}"))
                .andExpect(status().isOk());
    }

    private ResultActions recommend(String token) throws Exception {
        return mvc.perform(post("/api/recommendations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String interestList(String token) throws Exception {
        return mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions explain(String token, String careerId) throws Exception {
        return mvc.perform(post("/api/recommendations/" + careerId + "/explanation").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions change(String token, long entry, String direction, String strength) throws Exception {
        return mvc.perform(put("/api/picture/" + entry).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"direction\": \"" + direction + "\", \"strength\": \"" + strength + "\"}"));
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
