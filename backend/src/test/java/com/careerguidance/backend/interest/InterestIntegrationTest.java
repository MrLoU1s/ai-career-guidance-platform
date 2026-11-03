package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The interest check and the list it makes (Decision 83), through the real security filter chain and a real PostgreSQL. It shows the
 * acceptance of the specification and the privacy cases: a result is the caller's own and no other student's, an administrator is
 * refused, a flat profile and a malformed answer save nothing, retaking replaces, deleting a student removes the result (FR-10),
 * and the list names its reasons, shows no score, keeps to the cap, lists only active careers and stores nothing.
 */
@SpringBootTest
// Decision 83(b)'s six-number list, which only the fused and sealed methods keep (Decision 103(f)); the picture method's own list is
// tested in PictureRecommendationIntegrationTest.
@TestPropertySource(properties = "app.recommender.method=fused-v2")
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class InterestIntegrationTest {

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
    private OccupationInterests occupations;

    private String amara;
    private String bola;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        bootstrap.run(null);
        amara = studentToken("amara@strathmore.edu");
        bola = studentToken("bola@strathmore.edu");
    }

    /** Answers that give each type the value (0 to 4) at its place in {@link InterestType#values()}: five items, so 5 times it. */
    private String answers(int... perType) {
        List<Integer> list = new ArrayList<>();
        for (InterestItems.Item item : instrument.items()) {
            list.add(perType[item.type().ordinal()]);
        }
        return "{\"answers\": " + list + "}";
    }

    /** Investigative and Conventional strongest, as a student who likes analysing and organising would answer. */
    private String analyst() {
        return answers(0, 4, 1, 1, 2, 3);
    }

    /** Social and Artistic strongest. */
    private String helper() {
        return answers(1, 0, 3, 4, 2, 0);
    }

    // ===== access (NFR-05) =====================================================================================

    @Test
    void anAnonymousCallerAndAnAdministratorAreRefusedEverywhere() throws Exception {
        String admin = token("admin@test.local", "Test-Fixture-Value-7!");

        mvc.perform(get("/api/interests")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/interests/check")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/interests").contentType(MediaType.APPLICATION_JSON).content(analyst()))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/interests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/recommendations/interests")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(get("/api/interests/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(analyst())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isForbidden());
        assertThat(resultCount()).isZero();
    }

    // ===== the check =========================================================================================

    @Test
    void theCheckHoldsThirtyActivitiesFiveAnswersAndTheLicencesAttributionButNoTypes() throws Exception {
        String body = mvc.perform(get("/api/interests/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<Map<String, Object>>>read(body, "$.items")).hasSize(30)
                .allSatisfy(item -> assertThat(item.keySet()).containsExactlyInAnyOrder("position", "text"));
        assertThat(JsonPath.<List<String>>read(body, "$.answers[*].label"))
                .containsExactly("Strongly dislike", "Dislike", "Unsure", "Like", "Strongly like");
        assertThat(JsonPath.<String>read(body, "$.items[0].text")).isEqualTo("Build kitchen cabinets");
        // Decision 83(a), word for word, from the source register
        assertThat(JsonPath.<String>read(body, "$.attribution")).isEqualTo("This page includes information from the O*NET Career "
                + "Exploration Tools by the U.S. Department of Labor, Employment and Training Administration (USDOL/ETA). Used "
                + "under the CC BY-ND 4.0 license. O*NET® is a trademark of USDOL/ETA.");
    }

    // ===== saving, reading, retaking, deleting ===============================================================

    @Test
    void aResultIsSixSumsOutOfTwentyAndTheDateAndNothingElse() throws Exception {
        save(amara, analyst()).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.result.outOf").value(20));

        String body = mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<Integer>>read(body, "$.scores[*].score")).containsExactly(0, 20, 5, 5, 10, 15);
        assertThat(JsonPath.<List<String>>read(body, "$.scores[*].type")).containsExactly("R", "I", "A", "S", "E", "C");
        assertThat(JsonPath.<String>read(body, "$.scores[1].label"))
                .isEqualTo("investigating: studying and working out answers to problems (Investigative)");
        assertThat(JsonPath.<Map<String, Object>>read(body, "$").keySet()).containsExactlyInAnyOrder("takenAt", "outOf", "scores");
        // the table holds the six sums, the instrument, its scale and the date, and was written once
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM interest_results");
        assertThat(row).containsEntry("score_i", 20).containsEntry("instrument", "mini-ip").containsEntry("scale", "5-point");
        assertThat(resultCount()).isEqualTo(1);
    }

    @Test
    void takingTheCheckAgainReplacesTheEarlierResult() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        save(amara, helper()).andExpect(status().isOk());

        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.scores[3].score").value(20)).andExpect(jsonPath("$.scores[1].score").value(0));
        assertThat(resultCount()).isEqualTo(1);
    }

    @Test
    void aFlatProfileSavesNothingAndLeavesAnEarlierResultAsItWas() throws Exception {
        save(amara, answers(2, 2, 2, 2, 2, 2)).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false))
                .andExpect(jsonPath("$.result").doesNotExist());
        assertThat(resultCount()).isZero();

        save(amara, analyst()).andExpect(status().isOk());
        save(amara, answers(4, 4, 4, 4, 4, 4)).andExpect(jsonPath("$.saved").value(false));

        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.scores[1].score").value(20));
        assertThat(resultCount()).isEqualTo(1);
    }

    @Test
    void aMalformedAnswerListIsRefusedAndNothingChanges() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        String twentyNine = "{\"answers\": " + Arrays.toString(new int[29]) + "}";
        String five = answers(0, 0, 0, 0, 0, 0).replaceFirst("0", "5");

        save(amara, twentyNine).andExpect(status().isBadRequest());
        save(amara, five).andExpect(status().isBadRequest());
        save(amara, "{\"answers\": null}").andExpect(status().isBadRequest());
        save(amara, "{}").andExpect(status().isBadRequest());
        save(amara, answers(0, 0, 0, 0, 0, 0).replaceFirst("0", "null")).andExpect(status().isBadRequest());

        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.scores[1].score").value(20));
    }

    @Test
    void deletingTheResultRemovesItAndSoDoesDeletingTheAccount() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isNoContent());
        assertThat(resultCount()).isZero();

        // FR-10: deleting the student removes the row, with nothing else done
        save(amara, analyst()).andExpect(status().isOk());
        save(bola, helper()).andExpect(status().isOk());
        jdbc.update("DELETE FROM users WHERE email = 'amara@strathmore.edu'");

        assertThat(resultCount()).isEqualTo(1);
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isOk());
    }

    @Test
    void aStudentReadsReplacesAndDeletesOnlyTheirOwnResult() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNoContent());

        save(bola, helper()).andExpect(status().isOk());
        mvc.perform(delete("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + bola)).andExpect(status().isNoContent());

        // Amara's is as she left it, though Bola took the check, retook and deleted
        mvc.perform(get("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.scores[1].score").value(20));
        assertThat(resultCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT user_id FROM interest_results", Long.class))
                .isEqualTo(jdbc.queryForObject("SELECT user_id FROM users WHERE email = 'amara@strathmore.edu'", Long.class));
    }

    // ===== the list: Careers linked to your interests ==========================================================

    @Test
    void withoutAResultThereIsNoListAndTheStudentIsToldToTakeTheCheck() throws Exception {
        linked(amara).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(
                "You have not taken the interest check yet. Take it to see careers linked to your interests."));
    }

    @Test
    void theListNamesItsReasonsShowsNoScoreAndStoresNothing() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        long stored = jdbc.queryForObject("SELECT (SELECT count(*) FROM recommendations) + (SELECT count(*) FROM recommendation_items)",
                Long.class);

        String body = linked(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        Map<String, Object> top = JsonPath.read(body, "$");
        assertThat(top.keySet()).containsExactlyInAnyOrder("takenAt", "orderedByFacets", "results");
        assertThat(top).containsEntry("orderedByFacets", false);
        List<Map<String, Object>> results = JsonPath.read(body, "$.results");
        assertThat(results).hasSizeBetween(1, 5).allSatisfy(result -> {
            // exactly the first list's card fields and the reason, and no field a score could travel in
            assertThat(new TreeSet<>(result.keySet())).containsExactlyInAnyOrder("rank", "careerId", "title", "industry",
                    "description", "requiredSkills", "entryRoutes", "routeNotes", "reason");
            assertThat((String) result.get("reason")).startsWith("Why it is listed: your strongest interests are investigating: "
                    + "studying and working out answers to problems (Investigative) and organising information, records and "
                    + "procedures (Conventional). The O*NET database, from the United States, rates the closest occupation it describes (");
        });
        assertThat(JsonPath.<List<Integer>>read(body, "$.results[*].rank")).isEqualTo(
                java.util.stream.IntStream.rangeClosed(1, results.size()).boxed().toList());
        assertThat(body).doesNotContain("correlation").doesNotContain("similarity").doesNotContain("score");
        // nothing was stored, and the recommender was not needed
        assertThat(jdbc.queryForObject("SELECT (SELECT count(*) FROM recommendations) + (SELECT count(*) FROM recommendation_items)",
                Long.class)).isEqualTo(stored);
    }

    @Test
    void theListIsInOrderOfHowCloselyTheCareersOccupationFollowsTheStudentsInterests() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        int[] scores = {0, 20, 5, 5, 10, 15};

        List<String> ids = JsonPath.read(linked(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.results[*].careerId");

        List<Double> correlations = ids.stream().map(id -> InterestScoring.correlation(scores, occupations.of(id).ratings())).toList();
        assertThat(correlations).isSortedAccordingTo(java.util.Comparator.reverseOrder()).allMatch(r -> r > 0);
        // and none of the careers left out correlates better than the last one listed
        double last = correlations.getLast();
        occupations.all().stream().filter(o -> !ids.contains(o.careerId()))
                .forEach(o -> assertThat(InterestScoring.correlation(scores, o.ratings())).isLessThanOrEqualTo(last + 1e-12)
                        .as("%s is not listed", o.careerId()));
    }

    @Test
    void atMostTwoCareersOfOneUnitGroupAreListed() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());

        List<String> ids = JsonPath.read(linked(amara).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.results[*].careerId");

        Map<String, Long> perGroup = new java.util.HashMap<>();
        for (String id : ids) {
            perGroup.merge(jdbc.queryForObject("SELECT substr(kesco_code, 1, 4) FROM career_records WHERE career_id = ?", String.class,
                    id), 1L, Long::sum);
        }
        assertThat(perGroup.values()).allMatch(count -> count <= 2);
    }

    @Test
    void aRetiredCareerIsNeverListed() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        List<String> first = JsonPath.read(linked(amara).andReturn().getResponse().getContentAsString(), "$.results[*].careerId");

        jdbc.update("UPDATE career_records SET status = 'retired' WHERE career_id = ?", first.get(0));

        assertThat(JsonPath.<List<String>>read(linked(amara).andReturn().getResponse().getContentAsString(), "$.results[*].careerId"))
                .doesNotContain(first.get(0)).isNotEmpty();
    }

    @Test
    void twoStudentsWithDifferentResultsAreListedDifferentCareersAndNeitherSeesTheOthersReason() throws Exception {
        save(amara, analyst()).andExpect(status().isOk());
        save(bola, helper()).andExpect(status().isOk());

        String forAmara = linked(amara).andReturn().getResponse().getContentAsString();
        String forBola = linked(bola).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(forAmara, "$.results[*].careerId"))
                .isNotEqualTo(JsonPath.<List<String>>read(forBola, "$.results[*].careerId"));
        assertThat(JsonPath.<List<String>>read(forBola, "$.results[*].reason")).allSatisfy(reason -> assertThat(reason)
                .startsWith("Why it is listed: your strongest interests are helping: teaching, advising and caring for people "
                        + "(Social) and creating: designing and expressing ideas (Artistic)."));
    }

    // ===== helpers ===========================================================================================

    private ResultActions save(String token, String body) throws Exception {
        return mvc.perform(put("/api/interests")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions linked(String token) throws Exception {
        return mvc.perform(post("/api/recommendations/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private long resultCount() {
        return jdbc.queryForObject("SELECT count(*) FROM interest_results", Long.class);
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
