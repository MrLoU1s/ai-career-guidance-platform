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
import com.careerguidance.backend.interest.InterestItems;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * Sprint 4A's done-when lines and privacy cases (v2 plan 6.10; Decision 95), through the real security filter chain and a real
 * PostgreSQL, with the model and the recommender stubbed (no test calls Fireworks: AGENTS.md section 8):
 * <ul>
 * <li>a student goes from the check to kept facets, seen in the memory panel;</li>
 * <li>nothing is saved without a click: the questions write nothing, a check that ends without a say-back leaves the facets as they
 *     were, and only the facets sent on Finish are kept;</li>
 * <li>an own-words answer that suggests distress makes no model call;</li>
 * <li>with memory off the facets stay on the profile and no item is written;</li>
 * <li>another student never reads or deletes them; deleting the result or the account deletes them;</li>
 * <li>kept facets reach the student block and order "Careers linked to your interests".</li>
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

    /** The first question contrasts people, things, ideas and data, so it has four choices (Decision 100(c)). */
    private static final String QUESTION = "{\"done\": false, \"question\": "
            + "{\"text\": \"Which Tuesday would you rather have?\", \"choices\": [\"Helping a classmate settle into campus\", "
            + "\"Tracing why a network is slow\", \"Sketching an idea for a new app\", \"Sorting a club's accounts\"]}, \"facets\": []}";
    private static final String FACETS = "{\"done\": true, \"question\": {\"text\": \"\", "
            + "\"choices\": []}, \"facets\": [{\"text\": \"Prefers working out why systems fail to organising people\", \"from\": [1]}, "
            + "{\"text\": \"Likes quiet, focused work with machines\", \"from\": [1]}]}";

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
    private InterestItems instrument;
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
        model.reply = QUESTION;
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
        amaraId = jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class);
        jdbc.update("UPDATE users SET memory_enabled = true WHERE role = 'STUDENT'");
    }

    /** Investigative and Conventional strongest. */
    private List<Integer> analyst() {
        int[] perType = {0, 4, 1, 1, 2, 3};
        List<Integer> list = new ArrayList<>();
        for (InterestItems.Item item : instrument.items()) {
            list.add(perType[item.type().ordinal()]);
        }
        return list;
    }

    private static final String ONE_ASKED = "[{\"question\": \"Which Tuesday would you rather have?\", \"choices\": [\"Tracing why a "
            + "network is slow\", \"Planning a school event\"], \"choice\": 0}]";

    private ResultActions questions(String token, String asked, boolean finish) throws Exception {
        return mvc.perform(post("/api/interests/questions").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"answers\": " + analyst() + ", \"asked\": " + asked + ", \"finish\": " + finish + "}"));
    }

    private ResultActions save(String token, String facets) throws Exception {
        return mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"answers\": " + analyst() + (facets == null ? "" : ", \"facets\": " + facets) + "}"));
    }

    /** The first in the model's words with the model's label; the second edited, so its label is not kept (Decision 102(a)). */
    private static final String KEPT = "[{\"text\": \"Prefers working out why systems fail to organising people\", \"edited\": false, "
            + "\"direction\": \"for\", \"strength\": \"strong\"}, "
            + "{\"text\": \"Likes quiet work with machines and data\", \"edited\": true, \"direction\": \"against\", "
            + "\"strength\": \"strong\"}]";
    private static final String LABEL_SECOND = "{\"labels\": [{\"number\": 1, \"direction\": \"for\", \"strength\": \"mild\"}]}";

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    @Test
    void aStudentGoesFromTheCheckToKeptFacetsSeenInTheMemoryPanel() throws Exception {
        questions(amara, "[]", false).andExpect(status().isOk()).andExpect(jsonPath("$.next").value("question"))
                .andExpect(jsonPath("$.question.number").value(1)).andExpect(jsonPath("$.question.choices.length()").value(4));

        model.reply = FACETS;
        questions(amara, ONE_ASKED, false).andExpect(status().isOk()).andExpect(jsonPath("$.next").value("facets"))
                .andExpect(jsonPath("$.facets[0].from[0]").value(1)).andExpect(jsonPath("$.facets.length()").value(2));

        save(amara, KEPT).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.facets.length()").value(2)).andExpect(jsonPath("$.facets[0].source").value("check"));

        String panel = mvc.perform(get("/api/memory").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> interests = JsonPath.read(panel, "$.notes[?(@.kind == 'INTEREST')]");
        assertThat(interests).extracting(item -> item.get("content")).containsExactlyInAnyOrder(
                "Prefers working out why systems fail to organising people", "Likes quiet work with machines and data");
        assertThat(interests).allSatisfy(item -> assertThat(item.get("status")).isEqualTo("KEPT"));
        // the one the student changed counts as their own words
        assertThat(interests).extracting(item -> item.get("source")).containsExactlyInAnyOrder("INFERRED", "STATED");
    }

    @Test
    void theQuestionsWriteNothingAndTheModelIsSentNoNameOrEmail() throws Exception {
        long results = count("interest_results");
        long facets = count("interest_facets");
        long items = count("student_facts");

        questions(amara, "[]", false).andExpect(status().isOk());
        model.reply = FACETS;
        questions(amara, ONE_ASKED, true).andExpect(status().isOk());

        assertThat(count("interest_results")).isEqualTo(results);
        assertThat(count("interest_facets")).isEqualTo(facets);
        assertThat(count("student_facts")).isEqualTo(items);
        assertThat(model.prompts).hasSize(2);
        String prompt = model.prompts.get(1).toString();
        assertThat(prompt).doesNotContain("amara").contains("[careers]").contains(InterestQuestions.FINISH);
    }

    @Test
    void anOwnWordsAnswerSuggestingDistressGetsTheFixedReplyAndNoModelCall() throws Exception {
        String asked = "[{\"question\": \"Which Tuesday would you rather have?\", \"choices\": [\"a\", \"b\"], "
                + "\"ownWords\": \"I want to kill myself\"}]";

        questions(amara, asked, false).andExpect(status().isOk()).andExpect(jsonPath("$.next").value("distress"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("counselling service")));

        assertThat(model.prompts).isEmpty();
    }

    @Test
    void nothingIsSavedWithoutAClick() throws Exception {
        save(amara, KEPT).andExpect(status().isOk());

        // a check that ended without a say-back leaves the facets the student had
        save(amara, null).andExpect(status().isOk()).andExpect(jsonPath("$.facets.length()").value(2));
        // a say-back where the student kept none replaces them with none
        save(amara, "[]").andExpect(status().isOk()).andExpect(jsonPath("$.facets.length()").value(0));
        assertThat(count("interest_facets")).isZero();
        // the earlier check's items are no longer current, not deleted behind the student's back
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_facts WHERE kind = 'INTEREST' AND status = 'RETIRED'", Long.class))
                .isEqualTo(2);
    }

    @Test
    void withMemoryOffTheFacetsStayOnTheProfileAndNoItemIsWritten() throws Exception {
        jdbc.update("UPDATE users SET memory_enabled = false WHERE user_id = ?", amaraId);

        save(amara, KEPT).andExpect(status().isOk()).andExpect(jsonPath("$.facets.length()").value(2));

        assertThat(count("student_facts")).isZero();
    }

    @Test
    void anotherStudentNeverReadsOrDeletesTheFacetsAndDeletingTheResultOrTheAccountDeletesThem() throws Exception {
        save(amara, KEPT).andExpect(status().isOk());
        long facetId = jdbc.queryForObject("SELECT min(facet_id) FROM interest_facets", Long.class);

        mvc.perform(get("/api/interests/facets").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete("/api/interests/facets/" + facetId).header(HttpHeaders.AUTHORIZATION, "Bearer " + bola))
                .andExpect(status().isNotFound());
        assertThat(count("interest_facets")).isEqualTo(2);

        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        assertThat(count("interest_facets")).isZero();

        save(amara, KEPT).andExpect(status().isOk());
        jdbc.update("DELETE FROM users WHERE user_id = ?", amaraId);
        assertThat(count("interest_facets")).isZero();
    }

    @Test
    void aCardInAConversationAddsFacetsAfterThoseKeptUpToSix() throws Exception {
        save(amara, KEPT).andExpect(status().isOk());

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
        save(amara, KEPT).andExpect(status().isOk());
        model.reply = LABEL_SECOND;
        labels.label(amaraId);

        assertThat(student.blockFor(amaraId)).contains("Interest check leans towards: investigating")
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
    void aLineKeptInTheModelsWordsKeepsItsLabelAndAnEditedOneIsLabelledAgainFromTheStudentsWords() throws Exception {
        save(amara, KEPT).andExpect(status().isOk());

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
        save(amara, "[{\"text\": \"Prefers working out why systems fail to organising people\", \"edited\": false, "
                + "\"direction\": \"for\", \"strength\": \"strong\"}, {\"text\": \"Would rather avoid record-keeping\", "
                + "\"edited\": false, \"direction\": \"against\", \"strength\": \"strong\"}]").andExpect(status().isOk());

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
        save(amara, "[{\"text\": \"Would rather avoid record-keeping\", \"edited\": true}]").andExpect(status().isOk());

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
        save(amara, null).andExpect(status().isOk());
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
        save(bola, null).andExpect(status().isOk());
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
