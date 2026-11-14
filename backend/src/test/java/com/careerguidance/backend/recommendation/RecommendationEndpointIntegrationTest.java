package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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

import com.careerguidance.backend.RealDatasets;
import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.RankRequest;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;
import com.careerguidance.backend.recommendation.RecommenderClient.RefreshRequest;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * FR-04's acceptance tests, G-a 1 to 8 as amended by Decision 46 ({@code recommender-sprint-specification.md}
 * Part 4), through the real security filter chain, the real profile and careers endpoints and a real PostgreSQL.
 * The recommender service is stood in for by {@link FakeRecommender}, which holds what it was refreshed with and
 * ranks only those careers, so the backend's side of the conversation is real: its refresh, its retry, what it sends.
 * What the real recommender does with a request (the sealed arithmetic, ties by identifier, the refusals) is shown
 * by its own pytest suite, and the six sealed profiles by the live checkpoint.
 *
 * <p>"Nothing was stored" is a count of {@code recommendations} rows before and after, never an assumption.
 *
 * <p>These are the sealed method's tests (Decision 56), so the class runs it: {@code app.recommender.method} is {@code sealed-v1},
 * which Decision 94 keeps selectable for the freeze's comparison. The fused method's own tests are {@link FusedRecommendationIntegrationTest}.
 */
@SpringBootTest
@TestPropertySource(properties = "app.recommender.method=sealed-v1")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RecommendationEndpointIntegrationTest.FakeRecommenderConfig.class})
class RecommendationEndpointIntegrationTest {

    private static final String UNAVAILABLE =
            "Recommendations are temporarily unavailable. Nothing was saved. Please try again in a few minutes.";
    private static final String INSUFFICIENT =
            "Recommendations need your programme and at least one skill. Add them to your profile, then come back.";

    private static final String SUFFICIENT = """
            {"declaredSkills": ["Critical Thinking", "Writing"], "interests": ["courts"],
             "courseHistory": {"programme": "Bachelor of Laws", "courses": ["Contract Law"]},
             "personalConstraints": []}""";

    /** Stands in for the recommender service; every rule it follows is the real one's, in a simpler form. */
    static class FakeRecommender implements RecommenderClient {

        String heldVersion;
        List<String> heldIds = new ArrayList<>();
        final List<RefreshRequest> refreshes = new ArrayList<>();
        final List<RankRequest> ranks = new ArrayList<>();
        /** When set, answered whatever the profile, as the real service would answer a profile it ranked so. */
        List<Ranked> scripted;
        RuntimeException refreshFailure;
        RuntimeException rankFailure;
        boolean alwaysStale;
        /** Runs while a ranking is being produced: what happens to the student meanwhile. */
        Runnable whileRanking;

        void reset() {
            whileRanking = null;
            heldVersion = null;
            heldIds = new ArrayList<>();
            refreshes.clear();
            ranks.clear();
            scripted = null;
            refreshFailure = null;
            rankFailure = null;
            alwaysStale = false;
        }

        @Override
        public void refresh(RefreshRequest request) {
            if (refreshFailure != null) {
                throw refreshFailure;
            }
            refreshes.add(request);
            heldVersion = request.datasetVersion();
            heldIds = request.careers().stream().map(RecommenderClient.CareerText::careerId).toList();
        }

        @Override
        public List<Ranked> rank(RankRequest request) {
            ranks.add(request);
            if (whileRanking != null) {
                whileRanking.run();
            }
            if (rankFailure != null) {
                throw rankFailure;
            }
            if (alwaysStale || heldVersion == null || !heldVersion.equals(request.datasetVersion())) {
                throw new StaleException("not loaded");
            }
            return scripted != null ? scripted : ranking(request, heldIds);
        }

        /**
         * A deterministic stand-in for similarity that depends on the profile, so two profiles rank differently:
         * descending, ties by identifier, at most {@code topN}. Pure, so a test can compute what to expect.
         */
        static List<Ranked> ranking(RankRequest request, List<String> ids) {
            ProfileAttributes p = request.profile();
            List<Ranked> all = new ArrayList<>();
            for (String id : ids) {
                // SHA-256 of everything that was asked: a linear hash only rotates one ordering for every profile.
                // A composed query (Decision 94) ranks by its own text; careers to be like put those careers first, as the real
                // service does (each is its own nearest), and the rest by a hash of the list.
                String input = p != null ? String.join("|", p.programme(), String.valueOf(p.courses()),
                        String.valueOf(p.declaredSkills()), String.valueOf(p.interests()), id)
                        : request.query() != null ? String.join("|", "query", request.query(), id)
                        : request.like() != null ? String.join("|", "like", String.valueOf(request.like()), id)
                        : String.join("|", "aspiration", request.aspiration(), id);
                byte[] digest = sha256(input);
                int value = ((digest[0] & 0xff) << 16 | (digest[1] & 0xff) << 8 | (digest[2] & 0xff)) % 100_000;
                all.add(new Ranked(id, request.like() != null && request.like().contains(id) ? 1.0 : value / 100_000.0));
            }
            all.sort(java.util.Comparator.comparingDouble((Ranked r) -> -r.similarity())
                    .thenComparing(Ranked::careerId));
            return all.subList(0, Math.min(request.topN(), all.size()));
        }
    }

    private static byte[] sha256(String input) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(input.getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeRecommenderConfig {

        @Bean
        @Primary
        FakeRecommender fakeRecommender() {
            return new FakeRecommender();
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
    private RecommenderRules rules;

    @Autowired
    private FakeRecommender recommender;

    private String amara;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        recommender.reset();
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
    }

    // ===== access (NFR-05) ===================================================================================

    @Test
    void anAnonymousCallerIsRefusedAndSoIsAnAdministrator() throws Exception {
        saveProfile(amara, SUFFICIENT);

        mvc.perform(post("/api/recommendations")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/recommendations").header(HttpHeaders.AUTHORIZATION, "Bearer "
                + token("admin@test.local", "Test-Fixture-Value-7!"))).andExpect(status().isForbidden());

        assertThat(recommender.ranks).isEmpty();
        assertThat(recommendationCount()).isZero();
    }

    // ===== G-f 2 / UC-04: an insufficient profile is directed to the profile ===================================

    @Test
    void aStudentWithNoProfileAtAllIsDirectedToTheProfile() throws Exception {
        recommend(amara).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(INSUFFICIENT));

        assertNothingWasSentOrStored();
    }

    @Test
    void aProfileWithoutAProgrammeIsDirectedToTheProfile() throws Exception {
        saveProfile(amara, "{\"declaredSkills\": [\"Writing\"], \"interests\": [\"courts\"]}");

        recommend(amara).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(INSUFFICIENT));

        assertNothingWasSentOrStored();
    }

    @Test
    void aProfileWithoutASkillIsDirectedToTheProfile() throws Exception {
        saveProfile(amara, "{\"courseHistory\": {\"programme\": \"Bachelor of Laws\"}, \"interests\": [\"courts\"]}");

        recommend(amara).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(INSUFFICIENT));

        assertNothingWasSentOrStored();
    }

    @Test
    void aProgrammeAndOneSkillIsEnough() throws Exception {
        saveProfile(amara, "{\"courseHistory\": {\"programme\": \"Bachelor of Laws\"}, "
                + "\"declaredSkills\": [\"Writing\"]}");

        recommend(amara).andExpect(status().isOk()).andExpect(jsonPath("$.results.length()").value(5));
        // The first answer is refused as stale and retried, so the same request was sent twice.
        assertThat(recommender.ranks).hasSize(2).allSatisfy(r -> {
            assertThat(r.profile().programme()).isEqualTo("Bachelor of Laws");
            assertThat(r.profile().declaredSkills()).containsExactly("Writing");
            assertThat(r.profile().courses()).isEmpty();
            assertThat(r.profile().interests()).isEmpty();
        });
    }

    // ===== G-a test 1: the number of results, and their order ===================================================

    @Test
    void returnsTheTopFiveInTheOrderTheRecommenderRanked() throws Exception {
        saveProfile(amara, SUFFICIENT);

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        List<String> ids = JsonPath.read(body, "$.results[*].careerId");
        List<Integer> ranks = JsonPath.read(body, "$.results[*].rank");
        assertThat(ids).hasSize(5).doesNotHaveDuplicates();
        assertThat(ranks).containsExactly(1, 2, 3, 4, 5);
        // Exactly what was asked for, in exactly the order the recommender gave it.
        RankRequest asked = recommender.ranks.get(recommender.ranks.size() - 1);
        // Decision 78: the recommender is asked for the pool; the list is its first five that keep to the cap per unit group.
        assertThat(asked.topN()).isEqualTo(25);
        assertThat(ids).isEqualTo(FakeRecommender.ranking(asked, recommender.heldIds).stream()
                .map(Ranked::careerId).limit(5).toList());
    }

    @Test
    void returnsAllOfThemWhenFewerThanFiveAreActive() throws Exception {
        jdbc.update("UPDATE career_records SET status = 'retired' WHERE career_id NOT IN ('C001', 'C002', 'C003')");
        saveProfile(amara, SUFFICIENT);

        recommend(amara).andExpect(status().isOk()).andExpect(jsonPath("$.results.length()").value(3));
    }

    // ===== G-a test 2: a retired career never appears ===========================================================

    @Test
    void aRetiredCareerIsNeverSentToTheRecommenderSoItNeverAppears() throws Exception {
        jdbc.update("UPDATE career_records SET status = 'retired' WHERE career_id IN ('C001', 'C002', 'C003', 'C004')");
        saveProfile(amara, SUFFICIENT);

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(recommender.refreshes).singleElement().satisfies(refresh -> assertThat(refresh.careers())
                .hasSize(RealDatasets.CAREERS - 4).extracting(RecommenderClient.CareerText::careerId)
                .doesNotContain("C001", "C002", "C003", "C004"));
        assertThat(JsonPath.<List<String>>read(body, "$.results[*].careerId"))
                .doesNotContain("C001", "C002", "C003", "C004");
    }

    @Test
    void aRankingThatNamesARetiredCareerIsRefusedWholeAndStoresNothing() throws Exception {
        jdbc.update("UPDATE career_records SET status = 'retired' WHERE career_id = 'C017'");
        saveProfile(amara, SUFFICIENT);
        recommender.scripted = ranked("C010", "C017", "C001", "C014", "C018");

        recommend(amara).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail").value(UNAVAILABLE));

        assertThat(recommendationCount()).isZero();
    }

    // ===== G-a test 3: no score, percentage, label or explanation =============================================

    @Test
    void theResponseHoldsOnlyTheListedFieldsAndNoScore() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.scripted = List.of(new Ranked("C010", 0.987654321), new Ranked("C011", 0.876543219),
                new Ranked("C001", 0.765432198), new Ranked("C014", 0.654321987), new Ranked("C018", 0.543219876));

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        Map<String, Object> top = JsonPath.read(body, "$");
        // Decision 94 adds the "something different" career, the careers set aside and whether marking is possible; none is a
        // number. Under the sealed method the first two are empty and marking is off. Decision 102(d), N-1, adds the line saying what
        // would improve the list, which the sealed method leaves empty.
        assertThat(top.keySet()).containsExactly("results", "different", "setAside", "marking", "improve");
        List<Map<String, Object>> results = JsonPath.read(body, "$.results");
        assertThat(results).hasSize(5).allSatisfy(result -> assertThat(new TreeSet<>(result.keySet()))
                .containsExactlyInAnyOrder("rank", "careerId", "title", "industry", "description", "requiredSkills",
                        "entryRoutes", "routeNotes", "mark", "knowledge", "tools", "activities", "reasons", "field"));
        // Not the number, in any form, and not a word that would name one. (No career's own text holds these words
        // today; if the dataset ever does, this check should be narrowed, not the response widened.)
        assertThat(body).doesNotContain("987654").doesNotContain("0.98").doesNotContain("98.7")
                .doesNotContainIgnoringCase("similarity").doesNotContainIgnoringCase("score")
                .doesNotContainIgnoringCase("percent").doesNotContainIgnoringCase("match")
                .doesNotContainIgnoringCase("explanation").doesNotContain("%");
        // The view type itself has no such component to fill in by mistake.
        assertThat(Arrays.stream(RecommendationView.Result.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("rank", "careerId", "title", "industry", "description", "requiredSkills",
                        "entryRoutes", "routeNotes", "mark", "knowledge", "tools", "activities", "reasons", "field");
        assertThat(Arrays.stream(RecommendationView.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("results", "different", "setAside", "marking", "improve");
        assertThat(Arrays.stream(RecommendationView.SetAside.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("careerId", "title");
    }

    @Test
    void eachResultCarriesItsRecordFieldsExactlyAsTheDatasetHoldsThem() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.scripted = ranked("C010", "C011", "C001", "C014", "C018");

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        // Compared with the careers file read here, independently of the importer and the service.
        List<Map<String, String>> file = Csv.read(Files.readString(Path.of("../datasets/careers.csv")));
        List<String> ids = List.of("C010", "C011", "C001", "C014", "C018");
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            Map<String, String> row = file.stream().filter(r -> r.get("career_id").equals(id)).findFirst().orElseThrow();
            String at = "$.results[" + i + "].";
            assertThat(JsonPath.<Integer>read(body, at + "rank")).isEqualTo(i + 1);
            assertThat(JsonPath.<String>read(body, at + "careerId")).isEqualTo(id);
            assertThat(JsonPath.<String>read(body, at + "title")).isEqualTo(row.get("title"));
            assertThat(JsonPath.<String>read(body, at + "industry")).isEqualTo(row.get("industry"));
            assertThat(JsonPath.<String>read(body, at + "description")).isEqualTo(row.get("description"));
            assertThat(JsonPath.<String>read(body, at + "entryRoutes")).isEqualTo(row.get("entry_routes"));
            assertThat(JsonPath.<List<String>>read(body, at + "requiredSkills"))
                    .containsExactly(row.get("required_skills").split("; "));
            assertThat(JsonPath.<List<String>>read(body, at + "routeNotes")).isEmpty();
            // Decision 147: the field is the one the career's KeSCO code places it in, by the file's own prefixes
            assertThat(JsonPath.<String>read(body, at + "field")).isEqualTo(fieldByPrefix(row.get("kesco_code")));
        }
    }

    // ===== Decision 148: one career read on its own, for the detail view's own address ===========================================

    @Test
    void oneCareerIsReadOnItsOwnWithTheCardsFieldsRankedNowhereAndStoringNothing() throws Exception {
        mvc.perform(get("/api/recommendations/careers/C010")).andExpect(status().isUnauthorized());

        String body = mvc.perform(get("/api/recommendations/careers/C010").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        Map<String, String> row = Csv.read(Files.readString(Path.of("../datasets/careers.csv"))).stream()
                .filter(r -> r.get("career_id").equals("C010")).findFirst().orElseThrow();
        assertThat(JsonPath.<Map<String, Object>>read(body, "$").keySet()).containsExactly("career", "marking");
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.career").keySet()).containsExactlyInAnyOrder("rank", "careerId",
                "title", "industry", "description", "requiredSkills", "entryRoutes", "routeNotes", "mark", "knowledge", "tools",
                "activities", "reasons", "field");
        assertThat(JsonPath.<Integer>read(body, "$.career.rank")).isZero();
        assertThat(JsonPath.<String>read(body, "$.career.title")).isEqualTo(row.get("title"));
        assertThat(JsonPath.<String>read(body, "$.career.entryRoutes")).isEqualTo(row.get("entry_routes"));
        assertThat(JsonPath.<String>read(body, "$.career.field")).isEqualTo(fieldByPrefix(row.get("kesco_code")));
        assertThat(body).doesNotContainIgnoringCase("score").doesNotContainIgnoringCase("similarity").doesNotContain("%");
        // a read: the recommender was not asked and no list was stored
        assertThat(recommender.ranks).isEmpty();
        assertThat(recommendationCount()).isZero();

        mvc.perform(get("/api/recommendations/careers/C999").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value(CareerNotListedException.MESSAGE));
    }

    /** The field a KeSCO code belongs to, read straight from the strand file's prefixes (independent of the service). */
    private static String fieldByPrefix(String kescoCode) throws Exception {
        tools.jackson.databind.JsonNode root = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(Files.readString(Path.of("../datasets/field-strands.json")));
        for (tools.jackson.databind.JsonNode field : root.get("fields")) {
            for (tools.jackson.databind.JsonNode prefix : field.get("kesco_prefixes")) {
                if (kescoCode.startsWith(prefix.asString())) {
                    return field.get("id").asString();
                }
            }
        }
        return null;
    }

    // ===== G-a test 4: stored rows match, with the version and the configuration ================================

    @Test
    void storedRowsMatchTheReturnedOrderAndCarryTheVersionAndTheConfiguration() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.scripted = List.of(new Ranked("C010", 0.91), new Ranked("C011", 0.82), new Ranked("C001", 0.73),
                new Ranked("C014", 0.64), new Ranked("C018", 0.55));
        Instant before = Instant.now().minusSeconds(1);

        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(recommendationCount()).isEqualTo(1);
        Map<String, Object> stored = jdbc.queryForMap("SELECT r.dataset_version, r.ranking_config, r.created_at, "
                + "p.user_id FROM recommendations r JOIN student_profiles p USING (student_profile_id)");
        assertThat(stored.get("dataset_version")).isEqualTo(RealDatasets.DATASET_VERSION);
        assertThat((String) stored.get("ranking_config")).isEqualTo(rules.rankingConfig())
                .contains("\"encode_personal_constraints\":false").contains("\"top_n\":5")
                .contains("\"encoder\":\"nomic-embed-text\"");
        assertThat(((java.sql.Timestamp) stored.get("created_at")).toInstant()).isBetween(before,
                Instant.now().plusSeconds(1));
        assertThat(((Number) stored.get("user_id")).longValue())
                .isEqualTo(users.findByEmail("amara@strathmore.edu").orElseThrow().getId());

        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT career_id, rank, similarity_score FROM recommendation_items ORDER BY rank");
        assertThat(items).extracting(i -> i.get("career_id"))
                .containsExactlyElementsOf(JsonPath.<List<String>>read(body, "$.results[*].careerId"));
        assertThat(items).extracting(i -> ((Number) i.get("rank")).intValue()).containsExactly(1, 2, 3, 4, 5);
        // The scores are stored, for evaluation, and are in no response.
        assertThat(items).extracting(i -> ((Number) i.get("similarity_score")).doubleValue())
                .containsExactly(0.91, 0.82, 0.73, 0.64, 0.55);
    }

    @Test
    void everyRequestIsComputedFreshAndStoredAsItsOwnRow() throws Exception {
        saveProfile(amara, SUFFICIENT);

        recommend(amara).andExpect(status().isOk());
        recommend(amara).andExpect(status().isOk());

        assertThat(recommendationCount()).isEqualTo(2);
        assertThat(recommender.ranks).hasSize(3); // the first was refused as stale and retried after the refresh
    }

    // ===== G-a test 5: unavailable means unavailable, and nothing is stored =====================================

    @Test
    void anUnrefreshedRecommenderIsRefreshedOnceAndThenRanks() throws Exception {
        saveProfile(amara, SUFFICIENT);
        assertThat(recommender.heldVersion).isNull();

        recommend(amara).andExpect(status().isOk());

        assertThat(recommender.refreshes).hasSize(1);
        assertThat(recommender.heldVersion).isEqualTo(RealDatasets.DATASET_VERSION);
        assertThat(recommendationCount()).isEqualTo(1);
    }

    @Test
    void anUnrefreshedRecommenderThatCannotBeRefreshedIsUnavailableAndStoresNothing() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.refreshFailure = new RecommenderClient.UnavailableException("encoder unavailable");

        recommend(amara).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail").value(UNAVAILABLE));

        assertThat(recommendationCount()).isZero();
    }

    @Test
    void aRecommenderThatStaysOnAnotherVersionIsUnavailableAndStoresNothing() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.alwaysStale = true;

        recommend(amara).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail").value(UNAVAILABLE));

        assertThat(recommender.refreshes).hasSize(1); // one refresh, one retry, no more
        assertThat(recommender.ranks).hasSize(2);
        assertThat(recommendationCount()).isZero();
    }

    @Test
    void aRecommenderThatCannotBeReachedIsUnavailableAndStoresNothing() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.rankFailure = new RecommenderClient.UnavailableException("down");

        recommend(amara).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail").value(UNAVAILABLE));

        assertThat(recommender.refreshes).isEmpty();
        assertThat(recommendationCount()).isZero();
    }

    @Test
    void withNoActiveCareersTheAnswerIsTheSameUnavailableMessage() throws Exception {
        jdbc.update("UPDATE career_records SET status = 'retired'");
        saveProfile(amara, SUFFICIENT);

        recommend(amara).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail").value(UNAVAILABLE));

        assertThat(recommender.ranks).isEmpty();
        assertThat(recommendationCount()).isZero();
    }

    @Test
    void aRankingThatNamesAnUnknownCareerIsRefusedWholeAndStoresNothing() throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommender.scripted = ranked("C010", "C011", "C999", "C014", "C018");

        recommend(amara).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail").value(UNAVAILABLE));

        assertThat(recommendationCount()).isZero();
    }

    // ===== G-a test 6: the same input, the same ranking ========================================================

    @Test
    void theSameProfileGivesTheSameRankingEveryTime() throws Exception {
        saveProfile(amara, SUFFICIENT);

        String first = recommend(amara).andReturn().getResponse().getContentAsString();
        String second = recommend(amara).andReturn().getResponse().getContentAsString();
        String third = recommend(amara).andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(third).isEqualTo(first);
    }

    @Test
    void aDifferentProfileIsRankedOnItsOwn() throws Exception {
        saveProfile(amara, SUFFICIENT);
        String laws = recommend(amara).andReturn().getResponse().getContentAsString();
        saveProfile(amara, "{\"declaredSkills\": [\"SQL\"], \"courseHistory\": {\"programme\": \"BSc Computer Science\"}}");

        String computing = recommend(amara).andReturn().getResponse().getContentAsString();

        // The recommendation follows the stored profile and nothing else: a different profile is a different request.
        assertThat(recommender.ranks.get(recommender.ranks.size() - 1).profile().programme())
                .isEqualTo("BSc Computer Science");
        assertThat(computing).isNotEqualTo(laws);
    }

    // ===== Decision 73: the list "Careers close to what you said you enjoy" ===================================

    private static final String NOTE = "I love wildlife and field study, and working with data";

    private ResultActions closeToWhatYouEnjoy(String token) throws Exception {
        return mvc.perform(post("/api/recommendations/aspiration").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    @Test
    void withoutASavedNoteThereIsNoSecondListAndNothingIsSentOrStored() throws Exception {
        saveProfile(amara, SUFFICIENT);

        closeToWhatYouEnjoy(amara).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(AspirationMissingException.MESSAGE));

        assertNothingWasSentOrStored();
    }

    @Test
    void aSavedNoteIsRankedOnItsOwnAndReturnedAsTheSameViewWithNoScoreAndNothingStored() throws Exception {
        saveProfile(amara, "{\"aspiration\": \"" + NOTE + "\"}");

        closeToWhatYouEnjoy(amara).andExpect(status().isOk())
                .andExpect(jsonPath("$.results.length()").value(5))
                .andExpect(jsonPath("$.results[0].rank").value(1))
                .andExpect(jsonPath("$.results[0].similarity").doesNotExist())
                .andExpect(jsonPath("$.results[0].routeNotes").isEmpty());

        // The first answer is refused as stale and retried, so the same request was sent twice: the note, and no profile.
        assertThat(recommender.ranks).hasSize(2).allSatisfy(r -> {
            assertThat(r.aspiration()).isEqualTo(NOTE);
            assertThat(r.profile()).isNull();
        });
        assertThat(recommendationCount()).as("the second list is not stored").isZero();
    }

    @Test
    void theNoteIsNeverPartOfTheMainRankingAndTheMainRankingIsNeverPartOfTheNote() throws Exception {
        saveProfile(amara, "{\"declaredSkills\": [\"Writing\"], \"courseHistory\": {\"programme\": \"Bachelor of Laws\"}, "
                + "\"aspiration\": \"" + NOTE + "\"}");

        recommend(amara).andExpect(status().isOk());

        assertThat(recommender.ranks).isNotEmpty().allSatisfy(r -> {
            assertThat(r.aspiration()).isNull();
            assertThat(r.profile().programme()).isEqualTo("Bachelor of Laws");
        });
    }

    @Test
    void aSaveThatSaysNothingAboutTheNoteKeepsItAndAnEmptyOneRemovesIt() throws Exception {
        saveProfile(amara, "{\"aspiration\": \"" + NOTE + "\"}");
        saveProfile(amara, SUFFICIENT);
        assertThat(jdbc.queryForObject("SELECT aspiration FROM student_profiles", String.class)).isEqualTo(NOTE);

        saveProfile(amara, "{\"aspiration\": \"   \"}");
        assertThat(jdbc.queryForObject("SELECT aspiration FROM student_profiles", String.class)).isNull();
        closeToWhatYouEnjoy(amara).andExpect(status().isConflict());
    }

    @Test
    void aNoteLongerThanTheCapIsRefusedWithTheFieldNamedAndTheStoredNoteIsUnchanged() throws Exception {
        saveProfile(amara, "{\"aspiration\": \"" + NOTE + "\"}");

        mvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"aspiration\": \"" + "x".repeat(401) + "\"}"))
                .andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT aspiration FROM student_profiles", String.class)).isEqualTo(NOTE);
    }

    @Test
    void aStudentIsOnlyEverRankedOnTheirOwnNote() throws Exception {
        saveProfile(amara, "{\"aspiration\": \"" + NOTE + "\"}");
        String bruno = studentToken("bruno@strathmore.edu");

        closeToWhatYouEnjoy(bruno).andExpect(status().isConflict());

        assertThat(recommender.ranks).as("Bruno's request ranked nothing, least of all Amara's note").isEmpty();
        mvc.perform(post("/api/recommendations/aspiration")).andExpect(status().isUnauthorized());
    }

    @Test
    void theNoteIsErasedWithTheAccount() throws Exception {
        saveProfile(amara, "{\"aspiration\": \"" + NOTE + "\"}");

        jdbc.update("DELETE FROM users WHERE email = ?", "amara@strathmore.edu");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_profiles WHERE aspiration IS NOT NULL", Integer.class)).isZero();
    }

    // ===== G-a test 7: a note only for a ticked, matching flag ================================================

    @Test
    void aNoteAppearsOnlyForATickedPreferenceWhoseFlagIsTrue() throws Exception {
        // Medical Practitioner (internship), Nurse (both), Accountant (exam), Advocate (both), Software Engineer (neither).
        recommender.scripted = ranked("C018", "C003", "C002", "C010", "C001");

        assertThat(notesPerCareer("[]")).containsExactly(0, 0, 0, 0, 0);
        assertThat(notesPerCareer("[\"avoid-internship\"]")).containsExactly(1, 1, 0, 1, 0);
        assertThat(notesPerCareer("[\"avoid-exam\"]")).containsExactly(0, 1, 1, 1, 0);
        assertThat(notesPerCareer("[\"avoid-internship\", \"avoid-exam\"]")).containsExactly(1, 2, 1, 2, 0);
    }

    @Test
    void aNoteQuotesTheCareersOwnRouteWithTheStudentsOwnWords() throws Exception {
        recommender.scripted = ranked("C002", "C001", "C003", "C010", "C018");
        putProfile("[\"avoid-exam\"]");

        recommend(amara).andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].routeNotes.length()").value(1))
                .andExpect(jsonPath("$.results[0].routeNotes[0]").value("You said: Avoid extra professional or "
                        + "licensure exams after my degree. This career's recorded route: “CPA(K): KASNEB sets the "
                        + "curriculum and examinations, and completing the course is required for ICPAK "
                        + "registration.”"))
                .andExpect(jsonPath("$.results[1].routeNotes").isEmpty());
    }

    // ===== G-a test 8: preferences never change the ranking ===================================================

    @Test
    void theRankingIsIdenticalWithEveryPreferenceTickedAndWithNone() throws Exception {
        putProfile("[]");
        String none = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        putProfile("[\"avoid-internship\", \"avoid-exam\"]");
        String all = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(all, "$.results[*].careerId"))
                .isEqualTo(JsonPath.<List<String>>read(none, "$.results[*].careerId"));
        // What the recommender was sent is identical (the last two requests: the first answer's retry, and the
        // second), and could not have carried a preference: the request types hold no such field.
        List<RankRequest> sent = recommender.ranks.subList(recommender.ranks.size() - 2, recommender.ranks.size());
        assertThat(sent.get(1)).isEqualTo(sent.get(0));
        assertThat(Arrays.stream(RankRequest.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("datasetVersion", "topN", "profile", "aspiration", "query", "like"); // exactly one; none is a preference
        assertThat(Arrays.stream(ProfileAttributes.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("programme", "courses", "declaredSkills", "interests");
        // Stored in the same order too.
        List<List<String>> stored = jdbc.queryForList("SELECT recommendation_id FROM recommendations ORDER BY 1",
                Long.class).stream().map(id -> jdbc.queryForList(
                        "SELECT career_id FROM recommendation_items WHERE recommendation_id = ? ORDER BY rank",
                        String.class, id)).toList();
        assertThat(stored).hasSize(2);
        assertThat(stored.get(1)).isEqualTo(stored.get(0));
    }

    // ===== FR-10: the recommendations go with the student =====================================================

    @Test
    void deletingAStudentRemovesTheirRecommendationsAndNotAnotherStudents() throws Exception {
        String ben = studentToken("ben@strathmore.edu");
        saveProfile(amara, SUFFICIENT);
        saveProfile(ben, SUFFICIENT);
        recommend(amara).andExpect(status().isOk());
        recommend(ben).andExpect(status().isOk());
        recommend(ben).andExpect(status().isOk());
        assertThat(recommendationCount()).isEqualTo(3);
        String careersBefore = careersFingerprint();
        Long amaraId = users.findByEmail("amara@strathmore.edu").orElseThrow().getId();

        mvc.perform(delete("/api/admin/students/" + amaraId).header(HttpHeaders.AUTHORIZATION,
                "Bearer " + token("admin@test.local", "Test-Fixture-Value-7!"))).andExpect(status().isNoContent());

        assertThat(recommendationCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_items", Integer.class)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT p.user_id) FROM recommendations r JOIN student_profiles p "
                + "USING (student_profile_id)", Integer.class)).isEqualTo(1);
        assertThat(careersFingerprint()).isEqualTo(careersBefore);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void aRankingFinishedAfterTheStudentWasDeletedStoresNothing(CapturedOutput output) throws Exception {
        saveProfile(amara, SUFFICIENT);
        recommend(amara).andExpect(status().isOk()); // the recommender is loaded; the next one is a single call
        Long amaraId = users.findByEmail("amara@strathmore.edu").orElseThrow().getId();
        int before = recommendationCount();
        // The administrator deletes the student while their ranking is being computed (FR-10; specification A9).
        recommender.whileRanking = () -> jdbc.update("DELETE FROM users WHERE user_id = ?", amaraId);

        int status = recommend(amara).andReturn().getResponse().getStatus();

        assertThat(status).isGreaterThanOrEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE user_id = ?", Integer.class, amaraId)).isZero();
        // The earlier recommendation went with the student, and the late one did not come back.
        assertThat(recommendationCount()).isZero().isLessThan(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_items", Integer.class)).isZero();
        assertThat(output.getAll()).doesNotContain("amara@strathmore.edu").doesNotContain("Bachelor of Laws")
                .doesNotContain("Critical Thinking");
    }

    // ===== helpers ============================================================================================

    private ResultActions recommend(String token) throws Exception {
        return mvc.perform(post("/api/recommendations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private void saveProfile(String token, String body) throws Exception {
        mvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    /** The sufficient profile with the given route preferences ticked. */
    private void putProfile(String personalConstraints) throws Exception {
        saveProfile(amara, SUFFICIENT.replace("\"personalConstraints\": []",
                "\"personalConstraints\": " + personalConstraints));
    }

    /** How many notes each of the five scripted careers carries when the given preferences are ticked. */
    private List<Integer> notesPerCareer(String personalConstraints) throws Exception {
        putProfile(personalConstraints);
        String body = recommend(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<List<String>> notes = JsonPath.read(body, "$.results[*].routeNotes");
        return notes.stream().map(List::size).toList();
    }

    private static List<Ranked> ranked(String... ids) {
        List<Ranked> ranked = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            ranked.add(new Ranked(ids[i], 0.9 - i * 0.1));
        }
        return ranked;
    }

    private void assertNothingWasSentOrStored() {
        assertThat(recommender.ranks).isEmpty();
        assertThat(recommender.refreshes).isEmpty();
        assertThat(recommendationCount()).isZero();
    }

    private int recommendationCount() {
        return jdbc.queryForObject("SELECT count(*) FROM recommendations", Integer.class);
    }

    private String careersFingerprint() {
        return jdbc.queryForObject("SELECT count(*) || ':' || md5(string_agg(t::text, '|' ORDER BY career_id)) "
                + "FROM career_records t", String.class);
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
