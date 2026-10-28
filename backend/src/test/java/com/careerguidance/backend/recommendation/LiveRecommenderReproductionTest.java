package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.knowledge.Csv;
import com.careerguidance.backend.knowledge.RetrievalRules;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Task 5.3 Stage 1's key checkpoint: the six sealed recommender profiles through the <em>live</em> path, meaning the
 * product's own {@link CareerRanking} and {@link HttpRecommenderClient} against the running Compose recommender, its
 * Ollama and the careers the running backend loaded into the Compose database. Each top five must equal the sealed
 * {@code top5_embedding_without_constraints} ({@code evaluation/recommender-precision5.csv}) exactly, and the
 * macro-average precision@5 recomputed from the live lists against the sealed judgments must be 0.500. Route
 * preferences are never sent: the request has no field for them. The similarities are written out, so a near-tie
 * that orders differently can be reported with its numbers rather than "fixed".
 *
 * <p>It also runs the shared planted-fault fixture through the product's careers import against the live database:
 * refused, 30 errors, and the table unchanged.
 *
 * <p>Tagged {@code live}, like {@code LiveRetrievalPrecisionTest}: it needs the stack running and never runs by
 * default or in CI. Run from {@code backend/} with the stack up, the repository's {@code .env} exported, and
 * {@code CAREERGUIDANCE_EVALUATION_DIR} pointing at the documentation repository's
 * {@code Resources/Datasets/evaluation}:
 * <pre>mvn test -Dexcluded.test.groups=none -Dgroups=live -Dtest=LiveRecommenderReproductionTest</pre>
 * Results go to {@code target/live-recommender/}.
 */
@Tag("live")
class LiveRecommenderReproductionTest {

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is not set: export the repository's .env before this run");
        }
        return value;
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asString()));
        return values;
    }

    @Test
    void theSixSealedProfilesReproduceOnTheLivePath() throws IOException {
        Path evaluation = Path.of(env("CAREERGUIDANCE_EVALUATION_DIR"));
        Path out = Files.createDirectories(Path.of("target/live-recommender"));
        JsonMapper json = JsonMapper.builder().build();
        Path datasets = Path.of("../datasets");

        DriverManagerDataSource db = new DriverManagerDataSource(
                "jdbc:postgresql://localhost:" + env("POSTGRES_PORT") + "/" + env("POSTGRES_DB"),
                env("POSTGRES_USER"), env("POSTGRES_PASSWORD"));
        JdbcTemplate jdbc = new JdbcTemplate(db);
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5))
                        .build());
        requests.setReadTimeout(Duration.ofSeconds(120));
        RestClient rest = RestClient.builder().baseUrl("http://localhost:" + env("RECOMMENDER_PORT"))
                .requestFactory(requests).build();
        RecommenderRules rules = RecommenderRules.load(datasets, RetrievalRules.load(datasets, json), json);
        CareerRanking ranking = new CareerRanking(new HttpRecommenderClient(rest, rest), jdbc, rules);

        // What is loaded is what the sealed run ranked: the 18 active careers of dataset 0.2.0.
        assertThat(jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class))
                .containsExactly("0.2.0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'active'", Integer.class))
                .isEqualTo(18);

        Map<String, String> sealed = new HashMap<>();
        for (Map<String, String> row : Csv.read(Files.readString(evaluation.resolve("recommender-precision5.csv")))) {
            sealed.put(row.get("profile_id"), row.get("top5_embedding_without_constraints"));
        }
        Map<String, Set<String>> relevant = new HashMap<>();
        // The trailing rationale column holds unquoted commas, which Python's DictReader tolerates; the four columns
        // read here come before it, so they are taken by position: profile_id, career_id, career_title, relevant.
        List<List<String>> judgments = Csv.records(Files.readString(evaluation.resolve("recommender-judgments.csv")));
        assertThat(judgments.get(0).subList(0, 4)).containsExactly("profile_id", "career_id", "career_title", "relevant");
        for (List<String> row : judgments.subList(1, judgments.size())) {
            if (row.size() >= 4 && "true".equals(row.get(3).strip().toLowerCase(Locale.ROOT))) {
                relevant.computeIfAbsent(row.get(0), p -> new HashSet<>()).add(row.get(1));
            }
        }

        StringBuilder report = new StringBuilder(
                "profile_id,sealed_top5,live_top5,identical,precision5_live,rank,career_id,similarity\n");
        List<String> mismatches = new ArrayList<>();
        double sum = 0;
        JsonNode profiles = json.readTree(Files.readString(evaluation.resolve("recommender-profiles.json")))
                .required("profiles");
        for (JsonNode p : profiles) {
            String id = p.required("profile_id").asString();
            ProfileAttributes attributes = new ProfileAttributes(p.required("programme").asString(),
                    strings(p.required("course_history")), strings(p.required("declared_skills")),
                    strings(p.required("interests")));

            CareerRanking.Ranking result = ranking.rank(attributes);

            List<String> ids = result.results().stream().map(Ranked::careerId).toList();
            String live = String.join(";", ids);
            long hits = ids.stream().filter(c -> relevant.getOrDefault(id, Set.of()).contains(c)).count();
            double precision = hits / 5.0;
            sum += precision;
            boolean identical = live.equals(sealed.get(id));
            if (!identical) {
                mismatches.add(id + ": sealed " + sealed.get(id) + ", live " + live);
            }
            for (int r = 0; r < result.results().size(); r++) {
                Ranked ranked = result.results().get(r);
                report.append(String.join(",", id, sealed.get(id), live, Boolean.toString(identical),
                        Double.toString(precision), Integer.toString(r + 1), ranked.careerId(),
                        Double.toString(ranked.similarity()))).append('\n');
            }
            System.out.printf("%s  sealed %-29s live %-29s %s  P@5=%.1f%n", id, sealed.get(id), live,
                    identical ? "IDENTICAL" : "DIFFERENT", precision);
        }
        Files.writeString(out.resolve("live-rankings.csv"), report.toString());
        double macro = sum / profiles.size();
        System.out.printf("Macro-average precision@5 (live): %.3f%n", macro);

        assertThat(mismatches).as("live top five differing from the sealed run").isEmpty();
        assertThat(Math.round(macro * 1000) / 1000.0).isEqualTo(0.5);
    }

    @Test
    void theSharedFixtureIsRefusedByTheLiveImportAndChangesNothing() {
        DriverManagerDataSource db = new DriverManagerDataSource(
                "jdbc:postgresql://localhost:" + env("POSTGRES_PORT") + "/" + env("POSTGRES_DB"),
                env("POSTGRES_USER"), env("POSTGRES_PASSWORD"));
        JdbcTemplate jdbc = new JdbcTemplate(db);
        CareersImporter importer = new CareersImporter(Path.of("../datasets"), JsonMapper.builder().build(), jdbc,
                new TransactionTemplate(new DataSourceTransactionManager(db)));
        String fingerprint = "SELECT count(*) || ':' || md5(string_agg(t::text, '|' ORDER BY career_id)) "
                + "FROM career_records t";
        String before = jdbc.queryForObject(fingerprint, String.class);

        CareersImporter.Result result = importer.importFrom(Path.of("../datasets/fixtures/careers-invalid"));

        System.out.printf("Fixture: %s, %d errors, %d warnings; career_records before %s, after %s%n",
                result.outcome(), result.errors().size(), result.warnings().size(), before,
                jdbc.queryForObject(fingerprint, String.class));
        assertThat(result.outcome()).isEqualTo(CareersImporter.Outcome.REFUSED);
        assertThat(result.errors()).hasSize(30);
        assertThat(jdbc.queryForObject(fingerprint, String.class)).isEqualTo(before);
    }
}
