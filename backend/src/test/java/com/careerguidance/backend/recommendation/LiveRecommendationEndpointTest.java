package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

import com.careerguidance.backend.knowledge.Csv;
import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Task 5.3 Stage 2's checkpoint on the running local stack: the real backend over HTTP, the real recommender, the
 * real Ollama and the real database. It makes throwaway students (random addresses and passwords, never printed),
 * works through the public endpoints exactly as a browser would, and deletes the students at the end, which also shows
 * the FR-10 cascade on a live database.
 *
 * <p>Tagged {@code live}, like {@code LiveRecommenderReproductionTest}: it needs the stack running and never runs by
 * default or in CI. Run from {@code backend/} with the repository's {@code .env} exported and
 * {@code CAREERGUIDANCE_EVALUATION_DIR} set to the documentation repository's {@code Resources/Datasets/evaluation}:
 * <pre>mvn test -Dexcluded.test.groups=none -Dgroups=live -Dtest='LiveRecommendationEndpointTest#sixProfiles*'</pre>
 * The unavailable case needs the recommender stopped first ({@code docker compose stop recommender}) and is its own
 * test method. Results go to {@code target/live-recommendations/}.
 */
@Tag("live")
class LiveRecommendationEndpointTest {

    private static final String PREFIX = "live-stage2-";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is not set: export the repository's .env before this run");
        }
        return value;
    }

    private final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:postgresql://localhost:" + env("POSTGRES_PORT") + "/" + env("POSTGRES_DB"),
            env("POSTGRES_USER"), env("POSTGRES_PASSWORD")));
    private final String backend = "http://localhost:" + env("BACKEND_PORT");

    /** A signed-in throwaway student. The password lives only in this object. */
    private record Student(long userId, String email, String token) {
    }

    private Student newStudent() throws IOException, InterruptedException {
        String email = PREFIX + UUID.randomUUID().toString().substring(0, 8) + "@strathmore.edu";
        String password = UUID.randomUUID() + "-Aa1";
        jdbc.update("INSERT INTO users (email, password_hash, role, active, token_version, consented_at) "
                + "VALUES (?, ?, 'STUDENT', true, 0, now())", email,
                PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password));
        long id = jdbc.queryForObject("SELECT user_id FROM users WHERE email = ?", Long.class, email);
        HttpResponse<String> login = send("POST", "/api/auth/login", null,
                JSON.writeValueAsString(Map.of("email", email, "password", password)));
        assertThat(login.statusCode()).isEqualTo(200);
        return new Student(id, email, JsonPath.read(login.body(), "$.accessToken"));
    }

    private HttpResponse<String> send(String method, String path, String token, String body)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(backend + path))
                .timeout(Duration.ofSeconds(150));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void deleteLiveStudents() {
        jdbc.update("DELETE FROM users WHERE email LIKE ?", PREFIX + "%");
    }

    private int recommendationsOf(Student student) {
        return jdbc.queryForObject("SELECT count(*) FROM recommendations r JOIN student_profiles p "
                + "USING (student_profile_id) WHERE p.user_id = ?", Integer.class, student.userId());
    }

    /** The sealed profile, as the Profile screen would save it, with the given route preferences ticked. */
    private void saveSealedProfile(Student student, JsonNode sealed, List<String> ticked)
            throws IOException, InterruptedException {
        Map<String, Object> body = new HashMap<>();
        body.put("declaredSkills", JsonPath.<List<String>>read(sealed.toString(), "$.declared_skills"));
        body.put("interests", JsonPath.<List<String>>read(sealed.toString(), "$.interests"));
        body.put("courseHistory", Map.<String, Object>of("programme", sealed.get("programme").asString(),
                "courses", JsonPath.<List<String>>read(sealed.toString(), "$.course_history")));
        body.put("personalConstraints", ticked);
        HttpResponse<String> saved = send("PUT", "/api/profile", student.token(), JSON.writeValueAsString(body));
        assertThat(saved.statusCode()).as("saving a sealed profile").isEqualTo(200);
    }

    private static List<String> careerIds(String json) {
        return JsonPath.read(json, "$.results[*].careerId");
    }

    @Test
    void sixProfilesThroughTheEndpointReproduceTheSealedRankings() throws Exception {
        Path evaluation = Path.of(env("CAREERGUIDANCE_EVALUATION_DIR"));
        Path out = Files.createDirectories(Path.of("target/live-recommendations"));
        Map<String, String> sealed = new HashMap<>();
        for (Map<String, String> row : Csv.read(Files.readString(evaluation.resolve("recommender-precision5.csv")))) {
            sealed.put(row.get("profile_id"), row.get("top5_embedding_without_constraints"));
        }
        JsonNode profiles = JSON.readTree(Files.readString(evaluation.resolve("recommender-profiles.json")))
                .required("profiles");
        deleteLiveStudents();
        List<Long> created = new ArrayList<>();
        try {
            StringBuilder summary = new StringBuilder("profile_id,sealed_top5,endpoint_top5,identical\n");
            String firstRaw = null;
            for (JsonNode profile : profiles) {
                String id = profile.required("profile_id").asString();
                Student student = newStudent();
                created.add(student.userId());
                saveSealedProfile(student, profile, List.of());
                assertThat(recommendationsOf(student)).as("saving a profile creates no recommendation (G-f 5)").isZero();

                HttpResponse<String> response = send("POST", "/api/recommendations", student.token(), null);
                assertThat(response.statusCode()).as("%s", id).isEqualTo(200);
                String live = String.join(";", careerIds(response.body()));
                boolean identical = live.equals(sealed.get(id));
                summary.append(String.join(",", id, sealed.get(id), live, Boolean.toString(identical))).append('\n');
                System.out.printf("%s  sealed %-29s endpoint %-29s %s%n", id, sealed.get(id), live,
                        identical ? "IDENTICAL" : "DIFFERENT");
                assertThat(live).as("%s through the endpoint", id).isEqualTo(sealed.get(id));
                if (firstRaw == null) {
                    firstRaw = response.body();
                }

                // G-a 4, on the live database: one stored recommendation, its rows in the returned order, with the
                // version and the configuration, and the scores that no response carries.
                assertThat(recommendationsOf(student)).isEqualTo(1);
                Map<String, Object> row = jdbc.queryForMap("SELECT r.recommendation_id, r.dataset_version, "
                        + "r.ranking_config FROM recommendations r JOIN student_profiles p USING (student_profile_id) "
                        + "WHERE p.user_id = ?", student.userId());
                assertThat(row.get("dataset_version")).isEqualTo("0.2.0");
                assertThat((String) row.get("ranking_config")).contains("\"top_n\":5")
                        .contains("\"encode_personal_constraints\":false");
                List<Map<String, Object>> items = jdbc.queryForList("SELECT career_id, rank, similarity_score FROM "
                        + "recommendation_items WHERE recommendation_id = ? ORDER BY rank", row.get("recommendation_id"));
                assertThat(items).extracting(i -> i.get("career_id")).containsExactlyElementsOf(careerIds(response.body()));
                assertThat(items).extracting(i -> ((Number) i.get("rank")).intValue()).containsExactly(1, 2, 3, 4, 5);
                assertThat(items).allSatisfy(i -> assertThat(((Number) i.get("similarity_score")).doubleValue())
                        .isBetween(0.0, 1.0));
                for (Map<String, Object> item : items) {
                    assertThat(response.body()).doesNotContain(String.valueOf(item.get("similarity_score")));
                }
            }
            Files.writeString(out.resolve("endpoint-rankings.csv"), summary.toString());

            // G-a 3 on the real response: the raw JSON, its keys, and no number or word that names a score.
            Files.writeString(out.resolve("raw-first-response.json"), firstRaw);
            System.out.println("RAW (first result, first response): "
                    + JSON.writeValueAsString(JSON.readTree(firstRaw).get("results").get(0)));
            Map<String, Object> top = JsonPath.read(firstRaw, "$");
            List<Map<String, Object>> results = JsonPath.read(firstRaw, "$.results");
            System.out.println("top-level keys: " + top.keySet() + "; result keys: "
                    + new TreeSet<>(results.get(0).keySet()));
            assertThat(top.keySet()).containsExactly("results");
            assertThat(results).allSatisfy(r -> assertThat(new TreeSet<>(r.keySet())).containsExactlyInAnyOrder(
                    "rank", "careerId", "title", "industry", "description", "requiredSkills", "entryRoutes",
                    "routeNotes"));
            assertThat(firstRaw).doesNotContainIgnoringCase("similarity").doesNotContainIgnoringCase("score")
                    .doesNotContainIgnoringCase("percent").doesNotContain("%");

            // The sealed Business and Administration profile (P24) ranks Accountant first. G-a 8 and 7 live: with
            // every preference ticked the ranking is identical, and Accountant carries exactly one note, the exam one.
            JsonNode p24 = null;
            for (JsonNode profile : profiles) {
                if (profile.required("profile_id").asString().equals("P24")) {
                    p24 = profile;
                }
            }
            Student ticker = newStudent();
            created.add(ticker.userId());
            saveSealedProfile(ticker, p24, List.of());
            String none = send("POST", "/api/recommendations", ticker.token(), null).body();
            saveSealedProfile(ticker, p24, List.of("avoid-internship", "avoid-exam"));
            String all = send("POST", "/api/recommendations", ticker.token(), null).body();
            String again = send("POST", "/api/recommendations", ticker.token(), null).body();
            System.out.println("P24 none : " + careerIds(none) + " notes " + JsonPath.<List<List<String>>>read(none,
                    "$.results[*].routeNotes").stream().map(List::size).toList());
            System.out.println("P24 both : " + careerIds(all) + " notes " + JsonPath.<List<List<String>>>read(all,
                    "$.results[*].routeNotes").stream().map(List::size).toList());
            assertThat(careerIds(all)).isEqualTo(careerIds(none));
            assertThat(again).as("the same profile, version and configuration: the same response (G-a 6)")
                    .isEqualTo(all);
            assertThat(JsonPath.<List<List<String>>>read(none, "$.results[*].routeNotes")).allSatisfy(n -> assertThat(n).isEmpty());
            int accountant = careerIds(all).indexOf("C002");
            assertThat(accountant).isGreaterThanOrEqualTo(0);
            List<String> notes = JsonPath.read(all, "$.results[" + accountant + "].routeNotes");
            System.out.println("Accountant's note: " + notes);
            assertThat(notes).hasSize(1);
            assertThat(notes.get(0)).startsWith("You said: Avoid extra professional or licensure exams after my degree. "
                    + "This career's recorded route: “CPA(K): KASNEB");
            assertThat(recommendationsOf(ticker)).isEqualTo(3);

            // FR-10 on a live database: deleting the students removes their recommendations and items, and no career.
            int careers = jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class);
            int before = jdbc.queryForObject("SELECT count(*) FROM recommendations", Integer.class);
            int itemsBefore = jdbc.queryForObject("SELECT count(*) FROM recommendation_items", Integer.class);
            System.out.printf("before deleting the %d throwaway students: %d recommendations, %d items, %d careers%n",
                    created.size(), before, itemsBefore, careers);
        } finally {
            deleteLiveStudents();
        }
        int after = jdbc.queryForObject("SELECT count(*) FROM recommendations", Integer.class);
        int itemsAfter = jdbc.queryForObject("SELECT count(*) FROM recommendation_items", Integer.class);
        System.out.printf("after: %d recommendations, %d items, %d careers%n", after, itemsAfter,
                jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email LIKE ?", Integer.class, PREFIX + "%"))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records", Integer.class)).isEqualTo(18);
    }

    @Test
    void theEndpointIsUnavailableWithTheRecommenderStoppedAndStoresNothing() throws Exception {
        deleteLiveStudents();
        try {
            Student student = newStudent();
            JsonNode any = JSON.readTree(Files.readString(Path.of(env("CAREERGUIDANCE_EVALUATION_DIR"))
                    .resolve("recommender-profiles.json"))).required("profiles").get(0);
            saveSealedProfile(student, any, List.of());
            int before = jdbc.queryForObject("SELECT count(*) FROM recommendations", Integer.class);

            HttpResponse<String> response = send("POST", "/api/recommendations", student.token(), null);

            System.out.println("with the recommender stopped: HTTP " + response.statusCode() + " "
                    + JsonPath.read(response.body(), "$.detail"));
            assertThat(response.statusCode()).isEqualTo(503);
            assertThat((String) JsonPath.read(response.body(), "$.detail")).isEqualTo("Recommendations are "
                    + "temporarily unavailable. Nothing was saved. Please try again in a few minutes.");
            assertThat(response.body()).doesNotContain("results");
            int after = jdbc.queryForObject("SELECT count(*) FROM recommendations", Integer.class);
            System.out.printf("recommendations stored: before %d, after %d%n", before, after);
            assertThat(after).isEqualTo(before);
            assertThat(recommendationsOf(student)).isZero();
        } finally {
            deleteLiveStudents();
        }
    }
}
