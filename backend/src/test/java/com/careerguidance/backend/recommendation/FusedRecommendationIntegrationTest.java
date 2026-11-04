package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.memory.Memory;
import com.careerguidance.backend.recommendation.RecommenderClient.RankRequest;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Sprint 4B's done-when lines and item 4B.9's cases (v2 plan 6.12; Decisions 94 and 96), through the real security filter chain, a
 * real PostgreSQL and the real careers dataset, with the recommender and the model stubbed (no test calls Fireworks or Ollama: AGENTS.md
 * section 8). The fused method is the default, so this class sets nothing.
 * <ul>
 * <li>determinism: the same data gives the same list;</li>
 * <li>a kept goal, a kept facet and an "Interested" mark each change the list, and what the recommender is sent shows why;</li>
 * <li>a "Not for me" career and a career a kept decision rules out are never listed, nor offered as the different direction;</li>
 * <li>another student's marks never reach a list;</li>
 * <li>a pending item, a constraint and a concern never reach the query; a kept constraint adds a note quoting the route;</li>
 * <li>the non-outputs: no score in the list, and an explanation with a score, a percentage or a fit label is never shown;</li>
 * <li>marks need memory; an explanation is kept for its data and written for one student only.</li>
 * </ul>
 */
@SpringBootTest
@TestPropertySource(properties = "app.recommender.method=fused-v2")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RecommendationEndpointIntegrationTest.FakeRecommenderConfig.class,
        FusedRecommendationIntegrationTest.StubModelConfig.class})
class FusedRecommendationIntegrationTest {

    /** Answers with the replies queued, in order, and keeps every prompt it was sent. */
    static class StubModel implements RecommendationModel {

        final List<List<ChatMessage>> prompts = new ArrayList<>();
        final Deque<String> replies = new ArrayDeque<>();

        @Override
        public String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            prompts.add(messages);
            return replies.isEmpty() ? "{}" : replies.removeFirst();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StubModelConfig {

        @Bean
        @Primary
        StubModel stubRecommendationModel() {
            return new StubModel();
        }
    }

    private static final String PROFILE = """
            {"declaredSkills": ["Programming", "Critical Thinking"], "interests": ["computers"],
             "courseHistory": {"programme": "Bachelor of Science in Computer Science", "courses": ["Data Structures"]},
             "personalConstraints": []}""";
    private static final String CLEAN = "{\"why\": \"You said you enjoy taking systems apart to see how they fail, and this work is "
            + "about finding weaknesses in networks before others do.\", \"what_it_takes\": \"You have not shown network security "
            + "yet; a course unit on networks and a capture-the-flag club would build it.\"}";
    private static final String SCORED = "{\"why\": \"You are a 90% match for this career.\", \"what_it_takes\": \"You have a "
            + "strong chance.\"}";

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
    private com.careerguidance.backend.interest.InterestResults interestResults;
    @Autowired
    private InterestFacets interestFacets;
    @Autowired
    private MemoryStore memoryStore;
    @Autowired
    private MemoryStore memory;
    @Autowired
    private StubModel model;
    @Autowired
    private RecommendationEndpointIntegrationTest.FakeRecommender recommender;
    @Autowired
    private CareerRanking ranking;
    @Autowired
    private com.careerguidance.backend.picture.StudentPicture picture;

    /** Writes an entry as the picture's reader would have read it from a kept item, under the item's digest. */
    private void readAs(Memory item, String type, String value) {
        jdbc.update("INSERT INTO student_picture (user_id, entry_type, value, words, source, source_ref, source_digest, created_at) "
                + "VALUES (?, ?, ?, ?, 'memory', ?, ?, now())", amaraId, type, value, item.content(),
                Long.toString(item.id()), com.careerguidance.backend.picture.StudentPicture.memoryDigest(item.kind(), item.content()));
    }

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
        model.prompts.clear();
        model.replies.clear();
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = idOf("amara@strathmore.edu");
        bolaId = idOf("bola@strathmore.edu");
        jdbc.update("UPDATE users SET memory_enabled = true WHERE role = 'STUDENT'");
        saveProfile(amara);
        saveProfile(bola);
    }

    // ---- determinism and what changes a list ---------------------------------------------------------------------------------------

    @Test
    void theSameDataGivesTheSameListStoredWithTheFusedConfiguration() throws Exception {
        List<String> first = listed(amara);
        List<String> second = listed(amara);

        assertThat(first).hasSize(5).isEqualTo(second);
        List<String> configs = jdbc.queryForList("SELECT ranking_config FROM recommendations", String.class);
        assertThat(configs).hasSize(2).allSatisfy(c -> assertThat(c).contains("\"method\":\"fused-v2\"").contains("\"rerank\":false"));
        // The text signal is a composed query, never the sealed profile request.
        assertThat(recommender.ranks).allSatisfy(r -> assertThat(r.profile()).isNull());
    }

    @Test
    void theRecommenderHoldsEachCareersWholeTextWithTheEncodersTaskLabels() {
        RecommenderClient.RefreshRequest refresh = recommender.refreshes.get(recommender.refreshes.size() - 1);
        assertThat(refresh.encodedFields()).containsExactly("document");
        assertThat(refresh.documentPrefix()).isEqualTo("search_document: ");
        assertThat(refresh.queryPrefix()).isEqualTo("search_query: ");
        RecommenderClient.CareerText software = refresh.careers().stream().filter(c -> c.careerId().equals("C001")).findFirst()
                .orElseThrow();
        assertThat(software.document()).startsWith("Software Engineer. ").contains("Tasks: ").contains("Skills: Programming")
                .contains("Entry route: A qualification in Computer Science or a related field.");
    }

    @Test
    void aKeptGoalAKeptFacetAndAnInterestedMarkEachChangeTheList() throws Exception {
        List<String> before = listed(amara);

        memory.remember(amaraId, Memory.Kind.GOAL, "Protect wildlife in national parks");
        List<String> withGoal = listed(amara);
        assertThat(lastQuery()).contains("My goals: Protect wildlife in national parks.");
        assertThat(withGoal).isNotEqualTo(before);

        interests(amara, "[{\"text\": \"Wants outdoor work with animals\", \"edited\": false, \"direction\": \"for\", "
                + "\"strength\": \"strong\"}]");
        List<String> withFacet = listed(amara);
        assertThat(lastQuery()).startsWith("Work I would enjoy: Wants outdoor work with animals.");
        assertThat(withFacet).isNotEqualTo(withGoal);

        String chosen = notIn(withFacet);
        mark(amara, chosen, "\"interested\"").andExpect(status().isNoContent());
        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.results[*].careerId")).isNotEqualTo(withFacet);
        assertThat(recommender.ranks.stream().filter(r -> r.like() != null).map(RankRequest::like)).contains(List.of(chosen));
        // A marked career that is listed says so on its card.
        recommender.scripted = scripted(chosen, "C001", "C006", "C007", "C028", "C063");
        body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.results[?(@.careerId == '" + chosen + "')].mark")).containsExactly("interested");
    }

    // ---- what the student refused ------------------------------------------------------------------------------------------------

    @Test
    void aNotForMeCareerAndACareerAKeptDecisionRulesOutAreNeverListedNorOfferedAsDifferent() throws Exception {
        interests(amara, null);
        List<String> before = listed(amara);
        String refused = before.get(0);
        String ruledOut = before.get(1);
        mark(amara, refused, "\"not-for-me\"").andExpect(status().isNoContent());
        // Decision 102(c), N-3: the careers a decision rules out are fields (here, as its keep card showed them), not cue words
        Memory decision = memory.remember(amaraId, Memory.Kind.DECISION, "I have decided against becoming a " + title(ruledOut))
                .orElseThrow();
        picture.keepCardRulings(amaraId, decision, List.of(ruledOut), List.of());

        for (int visit = 0; visit < 2; visit++) {
            String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(JsonPath.<List<String>>read(body, "$.results[*].careerId")).hasSize(5).doesNotContain(refused, ruledOut);
            assertThat((Object) JsonPath.read(body, "$.different.careerId")).isNotIn(refused, ruledOut);
            assertThat(JsonPath.<List<String>>read(body, "$.setAside[*].careerId")).containsExactly(refused);
        }
        // Brought back from the set-aside list: the mark is cleared and the career may be listed again.
        mark(amara, refused, "null").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE user_id = ? AND topic LIKE 'notfor:%'", Long.class,
                amaraId)).isZero();
    }

    @Test
    void anotherStudentsMarksNeverReachAList() throws Exception {
        List<String> before = listed(amara);
        mark(bola, before.get(0), "\"not-for-me\"").andExpect(status().isNoContent());
        mark(bola, notIn(before), "\"interested\"").andExpect(status().isNoContent());
        recommender.ranks.clear();

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$.results[*].careerId")).isEqualTo(before);
        assertThat(JsonPath.<List<Object>>read(body, "$.setAside")).isEmpty();
        assertThat(recommender.ranks).allSatisfy(r -> assertThat(r.like()).isNull());
        // and Bola's own list does hold her marks
        assertThat(listed(bola)).doesNotContain(before.get(0));
    }

    @Test
    void aPendingItemAConstraintAndAConcernNeverReachTheQueryAndAKeptConstraintAddsANote() throws Exception {
        memory.suggest(amaraId, List.of(new MemoryStore.Suggestion(Memory.Proposal.ADD, Memory.Kind.GOAL, "Pending goal zebra", null)),
                "conversation:1");
        Memory constraint = memory.remember(amaraId, Memory.Kind.CONSTRAINT, "I cannot afford a master's degree").orElseThrow();
        // N-3: the model read the constraint as stating the "no-masters" limit; the reading is written as the reader writes it
        readAs(constraint, "constraint", "no-masters");
        memory.remember(amaraId, Memory.Kind.CONCERN, "Worried about hospitals");
        memory.remember(amaraId, Memory.Kind.GOAL, "Study disease in communities");
        // C134 (Epidemiologist) is the career whose recorded route names a master's level.
        recommender.scripted = scripted("C134", "C001", "C006", "C007", "C028", "C063");

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(lastQuery()).contains("Study disease in communities").doesNotContain("zebra").doesNotContain("master")
                .doesNotContain("hospital").doesNotContainIgnoringCase("not for me");
        assertThat(JsonPath.<List<String>>read(body, "$.results[?(@.careerId == 'C134')].routeNotes[*]")).containsExactly(
                "You said: I cannot afford a master's degree. This career's recorded route: “Extended tertiary training in "
                        + "specialized medical education at Masters level and above (KeSCO).”");
    }

    // ---- the non-outputs ------------------------------------------------------------------------------------------------------------

    @Test
    void theListCarriesNoScoreAndTheDifferentCareerIsFromAnotherFamily() throws Exception {
        interests(amara, null);
        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContainIgnoringCase("similarity").doesNotContainIgnoringCase("score")
                .doesNotContainIgnoringCase("percent").doesNotContain("%");
        List<String> families = JsonPath.<List<String>>read(body, "$.results[*].careerId").stream().map(this::subMajor).toList();
        String different = JsonPath.read(body, "$.different.careerId");
        assertThat(families).doesNotContain(subMajor(different));
        assertThat(JsonPath.<Boolean>read(body, "$.marking")).isTrue();
    }

    @Test
    void anExplanationWithAScoreIsWrittenAgainAndKeptForItsDataOnly() throws Exception {
        model.replies.addAll(List.of(SCORED, CLEAN));

        explain(amara, "C064").andExpect(status().isOk())
                .andExpect(jsonPath("$.why").value(JsonPath.<String>read(CLEAN, "$.why")))
                .andExpect(jsonPath("$.skillsNotShown").isArray())
                .andExpect(jsonPath("$.entryRoutes").isString());
        assertThat(model.prompts).hasSize(2);
        // the second attempt was told why the first was refused
        assertThat(model.prompts.get(1).get(model.prompts.get(1).size() - 1).content()).contains("could not be used");

        explain(amara, "C064").andExpect(status().isOk());
        assertThat(model.prompts).as("kept for the same data: no second call").hasSize(2);

        memory.remember(amaraId, Memory.Kind.GOAL, "Defend hospital networks");
        model.replies.add(CLEAN);
        explain(amara, "C064").andExpect(status().isOk());
        assertThat(model.prompts).as("new data, written again").hasSize(3);

        model.replies.add(CLEAN);
        explain(bola, "C064").andExpect(status().isOk());
        assertThat(model.prompts).as("never shared between students").hasSize(4);
        String bolaPrompt = model.prompts.get(3).get(1).content();
        assertThat(bolaPrompt).doesNotContain("Defend hospital networks");
    }

    @Test
    void anExplanationThatKeepsAScoreIsRefusedAndNothingIsKept() throws Exception {
        model.replies.addAll(List.of(SCORED, SCORED));

        explain(amara, "C064").andExpect(status().isServiceUnavailable());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_explanations", Long.class)).isZero();
        explain(amara, "C999").andExpect(status().isNotFound());
    }

    @Test
    void marksNeedMemoryAnActiveCareerAndAKnownMark() throws Exception {
        mark(amara, "C001", "\"maybe\"").andExpect(status().isConflict());
        mark(amara, "C999", "\"interested\"").andExpect(status().isConflict());
        jdbc.update("UPDATE users SET memory_enabled = false WHERE user_id = ?", amaraId);
        mark(amara, "C001", "\"interested\"").andExpect(status().isConflict());
        recommend(amara).andExpect(status().isOk()).andExpect(jsonPath("$.marking").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE user_id = ?", Long.class, amaraId)).isZero();
    }

    @Test
    void repeatedMarkClicksAtOnceAllSucceedAndLeaveOneMark() throws Exception {
        // Ledger V-31: clicks sent while one was saving raced to the topic's unique index and answered 500.
        List<java.util.concurrent.Future<Integer>> clicks = new ArrayList<>();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(6)) {
            for (int i = 0; i < 12; i++) {
                String mark = i % 2 == 0 ? "\"interested\"" : "\"not-for-me\"";
                clicks.add(pool.submit(() -> mark(amara, "C001", mark).andReturn().getResponse().getStatus()));
            }
            for (var click : clicks) {
                assertThat(click.get()).isEqualTo(204);
            }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE user_id = ? AND topic LIKE '%:C001'",
                Long.class, amaraId)).isEqualTo(1);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------------------

    // ---- Decision 102(a), R-1 ----------------------------------------------------------------------------------------------------

    @Test
    void anAgainstFacetAndItsCopyInMemoryNeverReachTheQueryAndItsOwnOrderPushesCareersDown() throws Exception {
        interests(amara, "[{\"text\": \"Wants outdoor work with animals\", \"edited\": false, \"direction\": \"for\", "
                + "\"strength\": \"strong\"}, {\"text\": \"Would rather avoid record-keeping\", \"edited\": false, "
                + "\"direction\": \"against\", \"strength\": \"mild\"}]");
        // memory is on, so a copy of each was kept as an interest item
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE user_id = ? AND kind = 'INTEREST' AND status = 'KEPT'",
                Long.class, amaraId)).isEqualTo(2);

        List<String> listed = listed(amara);

        assertThat(lastQuery()).startsWith("Work I would enjoy: Wants outdoor work with animals.").doesNotContain("record-keeping");
        assertThat(recommender.ranks.stream().map(RankRequest::aspiration).filter(Objects::nonNull))
                .containsExactly("Would rather avoid record-keeping");
        assertThat(listed).hasSize(5);
        // the same data, the same list
        assertThat(listed(amara)).isEqualTo(listed);
    }

    private ResultActions recommend(String token) throws Exception {
        return mvc.perform(post("/api/recommendations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private List<String> listed(String token) throws Exception {
        String body = recommend(token).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.results[*].careerId");
    }

    private ResultActions mark(String token, String careerId, String mark) throws Exception {
        return mvc.perform(put("/api/recommendations/" + careerId + "/mark").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"mark\": " + mark + "}"));
    }

    private ResultActions explain(String token, String careerId) throws Exception {
        return mvc.perform(post("/api/recommendations/" + careerId + "/explanation")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /**
     * A student who took the Mini-IP before Sprint 6C (the fused method reads its six scores) with these lines kept from it, given as
     * the old say-back sent them, and their copies in memory.
     */
    private void interests(String token, String facets) throws Exception {
        long userId = Long.parseLong(JsonPath.read(new String(java.util.Base64.getUrlDecoder().decode(token.split("[.]")[1]),
                java.nio.charset.StandardCharsets.UTF_8), "$.sub"));
        interestResults.save(userId, new int[] {20, 5, 0, 15, 5, 0}, "mini-ip", "5-point");
        if (facets != null) {
            List<Map<String, Object>> sent = JsonPath.read(facets, "$");
            List<InterestFacets.Kept> kept = sent.stream().map(f -> new InterestFacets.Kept((String) f.get("text"),
                    Boolean.TRUE.equals(f.get("edited")) ? null
                            : InterestFacets.Label.of((String) f.get("direction"), (String) f.get("strength")))).toList();
            interestFacets.replaceKept(userId, kept);
            memoryStore.keepInterests(userId, kept.stream().map(k -> new MemoryStore.KeptInterest(k.text(), k.label() == null))
                    .toList(), MemoryStore.INTEREST_CHECK, true);
        }
    }

    private void saveProfile(String token) throws Exception {
        mvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(PROFILE)).andExpect(status().isOk());
    }

    private static List<RecommenderClient.Ranked> scripted(String... ids) {
        List<RecommenderClient.Ranked> ranked = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            ranked.add(new RecommenderClient.Ranked(ids[i], 0.9 - i * 0.1));
        }
        return ranked;
    }

    private String lastQuery() {
        return recommender.ranks.stream().map(RankRequest::query).filter(Objects::nonNull).reduce((a, b) -> b).orElseThrow();
    }

    private String notIn(List<String> listed) {
        return jdbc.queryForList("SELECT career_id FROM career_records WHERE status = 'active' ORDER BY career_id DESC", String.class)
                .stream().filter(id -> !listed.contains(id)).findFirst().orElseThrow();
    }

    private String title(String careerId) {
        return jdbc.queryForObject("SELECT title FROM career_records WHERE career_id = ?", String.class, careerId);
    }

    private String subMajor(String careerId) {
        return jdbc.queryForObject("SELECT substring(kesco_code, 1, 2) FROM career_records WHERE career_id = ?", String.class, careerId);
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
