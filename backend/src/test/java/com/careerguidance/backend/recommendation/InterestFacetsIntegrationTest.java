package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.assistant.StudentContext;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.interest.InterestFacets;
import com.careerguidance.backend.interest.InterestResults;
import com.careerguidance.backend.memory.MemoryStore;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Kept lines in the fused method kept for the freeze (Decisions 95 and 102(a); {@code fused-v2}), through the real security filter
 * chain and a real PostgreSQL, with the model and the recommender stubbed (no test calls Fireworks: AGENTS.md section 8). Since Sprint
 * 6C the lines a student keeps come from the adaptive check (its own test is {@code AdaptiveCheckIntegrationTest}); here a saved Mini-IP
 * result and kept lines are set up as a student who took the old check has them:
 * <ul>
 * <li>another student never reads or deletes them; deleting the result or the account deletes them;</li>
 * <li>kept lines reach the student block and order "Careers linked to your interests"; an against line is never a reason; an
 *     unlabelled line is neutral; the labelling job labels only what has no label;</li>
 * <li>a set-aside career stays out of the interest list and the note list.</li>
 * </ul>
 */
@SpringBootTest
@TestPropertySource(properties = "app.recommender.method=fused-v2")
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RecommendationEndpointIntegrationTest.FakeRecommenderConfig.class,
        InterestFacetsIntegrationTest.StubModelConfig.class})
class InterestFacetsIntegrationTest {

    /** Answers with the reply it is given, and keeps every prompt it was sent. */
    static class StubModel implements InterestQuestionModel {

        final List<List<ChatMessage>> prompts = new ArrayList<>();
        String reply;

        @Override
        public String complete(List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            prompts.add(messages);
            return reply;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StubModelConfig {

        @Bean
        @Primary
        StubModel stubInterestModel() {
            return new StubModel();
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
    private InterestResults results;
    @Autowired
    private InterestFacets facets;
    @Autowired
    private MemoryStore memory;
    @Autowired
    private StubModel model;
    @Autowired
    private RecommendationEndpointIntegrationTest.FakeRecommender recommender;
    @Autowired
    private CareerRanking ranking;
    @Autowired
    private StudentContext student;
    @Autowired
    private com.careerguidance.backend.interest.FacetLabels labels;

    private String amara;
    private String bola;
    private long amaraId;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        recommender.reset();
        ranking.refresh();
        model.prompts.clear();
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
        jdbc.update("UPDATE users SET memory_enabled = true WHERE role = 'STUDENT'");
    }

    /** Investigative and Conventional strongest, as a saved Mini-IP result. */
    private static final int[] ANALYST = {5, 20, 5, 5, 10, 15};

    /** The first kept with its label; the second edited, so it has none (Decision 102(a)). */
    private static final List<InterestFacets.Kept> KEPT = List.of(
            new InterestFacets.Kept("Prefers working out why systems fail to organising people",
                    new InterestFacets.Label(InterestFacets.Direction.FOR, InterestFacets.Strength.STRONG)),
            new InterestFacets.Kept("Likes quiet work with machines and data", null));

    /** A student who took the Mini-IP before Sprint 6C, with these lines kept from it (and their copies in memory). */
    private void keep(long userId, List<InterestFacets.Kept> kept) {
        results.save(userId, ANALYST, "mini-ip", "0-4");
        if (kept != null) {
            facets.replaceKept(userId, kept);
            memory.keepInterests(userId, kept.stream().map(k -> new MemoryStore.KeptInterest(k.text(), k.label() == null)).toList(),
                    MemoryStore.INTEREST_CHECK, true);
        }
    }

    private long idOf(String email) {
        return jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, email);
    }
    private static final String LABEL_SECOND = "{\"labels\": [{\"number\": 1, \"direction\": \"for\", \"strength\": \"mild\"}]}";

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    @Test
    void anotherStudentNeverReadsOrDeletesTheFacetsAndDeletingTheResultOrTheAccountDeletesThem() throws Exception {
        keep(amaraId, KEPT);
        long facetId = jdbc.queryForObject("SELECT min(facet_id) FROM interest_facets", Long.class);

        mvc.perform(get("/api/interests/facets").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete("/api/interests/facets/" + facetId).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isNotFound());
        assertThat(count("interest_facets")).isEqualTo(2);

        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        assertThat(count("interest_facets")).isZero();

        keep(amaraId, KEPT);
        jdbc.update("DELETE FROM users WHERE user_id = ?", amaraId);
        assertThat(count("interest_facets")).isZero();
    }

    @Test
    void aCardInAConversationAddsFacetsAfterThoseKept() throws Exception {
        keep(amaraId, KEPT);

        mvc.perform(post("/api/interests/facets").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"facets\": [\"Wants work outdoors\", \"wants work outdoors\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].source").value("conversation"));
        mvc.perform(post("/api/interests/facets").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"facets\": [\"" + "x".repeat(161) + "\"]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void keptFacetsReachTheStudentBlockAndOrderTheListWithTheFacetThatLiftedEachCareer() throws Exception {
        keep(amaraId, KEPT);
        model.reply = LABEL_SECOND;
        labels.label(amaraId);

        assertThat(student.blockFor(amaraId)).contains("The work they want most, from the interest check and what they kept: ")
                .contains("Prefers working out why systems fail to organising people");

        String list = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderedByFacets").value(true)).andReturn().getResponse()
                .getContentAsString();
        List<String> reasons = JsonPath.read(list, "$.results[*].reason");
        assertThat(reasons).anySatisfy(reason -> assertThat(reason).startsWith(
                "Why it is listed: It is among the careers closest to something you kept about the work you enjoy:"));
        // each facet was placed on its own, as a short text, never with anything else of the student's
        assertThat(recommender.ranks).filteredOn(request -> request.aspiration() != null).extracting(request -> request.aspiration())
                .contains("Prefers working out why systems fail to organising people", "Likes quiet work with machines and data");
    }

    // ---- Decision 102(a), R-1: a direction and a strength for every kept line -------------------------------------------------

    private List<Map<String, Object>> stored() {
        return jdbc.queryForList("SELECT content, direction, strength FROM interest_facets WHERE user_id = ? ORDER BY position", amaraId);
    }

    @Test
    void aLabelledLineKeepsItsLabelAndAnEditedOneIsLabelledByTheJobFromTheStudentsWords() throws Exception {
        keep(amaraId, KEPT);

        assertThat(stored()).extracting(row -> row.get("direction")).containsExactly("for", null);
        assertThat(stored()).extracting(row -> row.get("strength")).containsExactly("strong", null);

        model.prompts.clear();
        model.reply = LABEL_SECOND;
        assertThat(labels.label(amaraId)).isEqualTo(1);

        assertThat(stored()).extracting(row -> row.get("direction")).containsExactly("for", "for");
        assertThat(stored()).extracting(row -> row.get("content")).containsExactly(
                "Prefers working out why systems fail to organising people", "Likes quiet work with machines and data");
        // only the unlabelled line was sent, as data, with nothing that names the student
        String prompt = model.prompts.get(0).toString();
        assertThat(prompt).contains("1. Likes quiet work with machines and data").doesNotContain("Prefers working out")
                .doesNotContain("amara");
        // nothing left to label: no second call
        assertThat(labels.label(amaraId)).isZero();
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void aLineKeptFromAConversationCardIsLabelledByTheJobAndAFailedOrUnusableReplyLeavesItNeutral() throws Exception {
        mvc.perform(post("/api/interests/facets").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"facets\": [\"Would rather avoid long hours at a desk\"]}"))
                .andExpect(status().isOk());
        assertThat(stored()).extracting(row -> row.get("direction")).containsOnlyNulls();

        model.reply = "{\"labels\": [{\"number\": 1, \"direction\": \"neutral\", \"strength\": \"strong\"}]}";
        assertThat(labels.label(amaraId)).isZero();
        model.reply = "{\"labels\": [{\"number\": 1, \"direction\": \"against\", \"strength\": \"strong\"}]}";
        assertThat(labels.label(amaraId)).isEqualTo(1);
        assertThat(stored()).extracting(row -> row.get("direction")).containsExactly("against");
        // the sweep finds no one left on the current consent with a line to label
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_facets WHERE direction IS NULL", Long.class)).isZero();
    }

    @Test
    void anAgainstLineIsNeverAReasonIsShownAsAvoidedAndOnlyItsOwnOrderIsAsked() throws Exception {
        keep(amaraId, List.of(new InterestFacets.Kept("Prefers working out why systems fail to organising people",
                new InterestFacets.Label(InterestFacets.Direction.FOR, InterestFacets.Strength.STRONG)),
                new InterestFacets.Kept("Would rather avoid record-keeping",
                        new InterestFacets.Label(InterestFacets.Direction.AGAINST, InterestFacets.Strength.STRONG))));

        assertThat(student.blockFor(amaraId)).contains("Would rather avoid record-keeping (would rather avoid)")
                .contains("Kept about the work they enjoy or would rather avoid: ");
        String list = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderedByFacets").value(true)).andReturn().getResponse()
                .getContentAsString();
        List<String> reasons = JsonPath.read(list, "$.results[*].reason");
        assertThat(reasons).noneSatisfy(reason -> assertThat(reason).contains("record-keeping"));
        // the against line was placed on its own, to push down the careers close to it
        assertThat(recommender.ranks).filteredOn(request -> request.aspiration() != null).extracting(request -> request.aspiration())
                .contains("Would rather avoid record-keeping");
    }

    @Test
    void anUnlabelledLineIsNeutralNeverAskedForNorAReason() throws Exception {
        keep(amaraId, List.of(new InterestFacets.Kept("Would rather avoid record-keeping", null)));

        String list = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderedByFacets").value(false)).andReturn().getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(list, "$.results[*].reason")).noneSatisfy(reason -> assertThat(reason).contains(
                "record-keeping"));
        assertThat(recommender.ranks).filteredOn(request -> request.aspiration() != null).isEmpty();
    }

    // ---- Decision 102(j), N-2: a set-aside career stays out of every list -------------------------------------------------------

    @Test
    void aCareerSetAsideStaysOutOfTheInterestListAndTheNoteListUntilShownAgain() throws Exception {
        keep(amaraId, null);
        String first = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> before = JsonPath.read(first, "$.results[*].careerId");
        String setAside = before.get(0);

        mvc.perform(put("/api/recommendations/" + setAside + "/mark").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"mark\": \"not-for-me\"}")).andExpect(status().isNoContent());

        String again = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(again, "$.results[*].careerId")).doesNotContain(setAside).hasSameSizeAs(before);
        // another student's mark is not theirs
        keep(idOf("bola@strathmore.edu"), null);
        String hers = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(hers, "$.results[*].careerId")).contains(setAside);

        // the note list too: the career the note is closest to is left out once it is set aside
        mvc.perform(put("/api/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"declaredSkills\": [\"Programming\"], \"interests\": [], \"courseHistory\": {\"programme\": "
                        + "\"BSc Computer Science\", \"courses\": []}, \"personalConstraints\": [], "
                        + "\"aspiration\": \"I like finding out why networks fail\"}"))
                .andExpect(status().isOk());
        String note = mvc.perform(post("/api/recommendations/aspiration").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String nearest = JsonPath.<List<String>>read(note, "$.results[*].careerId").get(0);
        mvc.perform(put("/api/recommendations/" + nearest + "/mark").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"mark\": \"not-for-me\"}")).andExpect(status().isNoContent());
        String noteAgain = mvc.perform(post("/api/recommendations/aspiration").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(noteAgain, "$.results[*].careerId")).doesNotContain(nearest);

        // "Show again" brings the first one back
        mvc.perform(put("/api/recommendations/" + setAside + "/mark").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)
                .contentType(MediaType.APPLICATION_JSON).content("{\"mark\": null}")).andExpect(status().isNoContent());
        String shown = mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(shown, "$.results[*].careerId")).contains(setAside);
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
