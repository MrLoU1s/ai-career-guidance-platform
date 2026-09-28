package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

import tools.jackson.databind.json.JsonMapper;

/**
 * Sprint 1b Stage 2 checkpoint: the sealed final set through the <em>live</em> retrieval path, meaning the product's
 * own {@link RetrievalService} against the running Compose database (the 333 imported passages, ranked exactly
 * per Decision 47) and the running Compose Ollama. It must reproduce the sealed offline run
 * ({@code evaluation/final-precision.csv}) question by question. It also reports, without asserting, how the
 * approximate HNSW index would have ranked each question, which is the evidence behind Decision 47.
 *
 * <p>Tagged {@code live}: it needs the stack running, so it never runs by default or in CI (the pom excludes the
 * tag). This is the one deliberate exception to "no test depends on a running Ollama": it is a measurement run
 * on purpose, not a check of the code. No Spring context starts, so nothing is written to the live database.
 *
 * <p>Run from {@code backend/} with the stack up, the repository's {@code .env} exported, and
 * {@code CAREERGUIDANCE_EVALUATION_DIR} pointing at the documentation repository's
 * {@code Resources/Datasets/evaluation}:
 * <pre>mvn test -Dexcluded.test.groups=none -Dgroups=live -Dtest=LiveRetrievalPrecisionTest</pre>
 * Results go to {@code target/live-retrieval/}.
 */
@Tag("live")
class LiveRetrievalPrecisionTest {

    private static final int[] KS = {1, 3, 5};

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is not set: export the repository's .env before this run");
        }
        return value;
    }

    private static List<Map<String, String>> csv(Path file) throws IOException {
        return Csv.read(Files.readString(file));
    }

    @Test
    void theSealedFinalSetReproducesOnTheLivePath() throws IOException {
        Path evaluation = Path.of(env("CAREERGUIDANCE_EVALUATION_DIR"));
        Path out = Path.of("target/live-retrieval");
        Files.createDirectories(out);

        RetrievalRules rules = RetrievalRules.load(Path.of("../datasets"), JsonMapper.builder().build());
        DriverManagerDataSource db = new DriverManagerDataSource(
                "jdbc:postgresql://localhost:" + env("POSTGRES_PORT") + "/" + env("POSTGRES_DB"),
                env("POSTGRES_USER"), env("POSTGRES_PASSWORD"));
        JdbcTemplate jdbc = new JdbcTemplate(db);
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(db));
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        requests.setReadTimeout(Duration.ofSeconds(120));
        EmbeddingClient encoder = new OllamaEmbeddingClient(RestClient.builder()
                .baseUrl("http://localhost:" + env("OLLAMA_PORT")).requestFactory(requests).build(), rules.encoder());
        RetrievalService retrieval = new RetrievalService(rules, encoder, jdbc);

        // The same checks the sealed run made before scoring: the gold file cites this knowledge-base version.
        Map<String, Set<String>> gold = new HashMap<>();
        for (Map<String, String> row : csv(evaluation.resolve("final-gold-passages.csv"))) {
            assertThat(row.get("kb_version")).as("gold row %s", row.get("question_id")).isEqualTo(rules.kbVersion());
            gold.computeIfAbsent(row.get("question_id"), q -> new HashSet<>()).add(row.get("passage_id"));
        }
        Map<String, Map<String, String>> sealed = new LinkedHashMap<>();
        for (Map<String, String> row : csv(evaluation.resolve("final-precision.csv"))) {
            sealed.put(row.get("question_id"), row);
        }

        // The production query's plan: exact by construction (Decision 47), so no index may appear in it.
        float[] probe = encoder.embed(List.of("probe")).get(0);
        String literal = KnowledgeBaseImporter.vectorLiteral(probe);
        String plan = firstLines(jdbc.queryForList("EXPLAIN " + RetrievalService.RANK_SQL, String.class,
                literal, literal, rules.k()));
        String hnswPlan = tx.execute(status -> {
            jdbc.execute("SET LOCAL enable_seqscan = off");
            return firstLines(jdbc.queryForList("EXPLAIN " + HNSW_SQL, String.class, literal, rules.k()));
        });
        Files.writeString(out.resolve("explain.txt"),
                "production query (exact):\n" + plan + "\n\nHNSW, forced (diagnostic only):\n" + hnswPlan + "\n");

        List<Map<String, String>> questions = csv(evaluation.resolve("final-set.csv"));
        List<String> report = new ArrayList<>();
        report.add("question_id,precision@1,hit@1,precision@3,hit@3,precision@5,hit@5,sealed_matches,"
                + "hnsw_ef40_equals_exact,hnsw_ef100_equals_exact,top1_similarity,top5");
        Map<Integer, Double> precisionSum = new HashMap<>();
        Map<Integer, Double> hitSum = new HashMap<>();
        List<String> perQuestionMismatches = new ArrayList<>();
        List<String> hnswDiffers40 = new ArrayList<>();
        List<String> hnswDiffers100 = new ArrayList<>();

        for (Map<String, String> question : questions) {
            String id = question.get("question_id");
            float[] vector = encoder.embed(List.of(question.get("question"))).get(0); // one at a time, as the sealed run
            List<RetrievedPassage> ranked = retrieval.rank(vector);
            List<String> keys = ranked.stream().map(RetrievedPassage::passageKey).toList();

            // Diagnostic only: what the approximate index would return, at pgvector's default ef_search and at 100.
            boolean hnsw40 = hnsw(tx, jdbc, vector, rules.k(), 40).equals(keys);
            boolean hnsw100 = hnsw(tx, jdbc, vector, rules.k(), 100).equals(keys);
            if (!hnsw40) {
                hnswDiffers40.add(id);
            }
            if (!hnsw100) {
                hnswDiffers100.add(id);
            }

            Set<String> relevant = gold.get(id);
            Map<String, String> scores = new LinkedHashMap<>();
            for (int k : KS) {
                long hits = keys.subList(0, Math.min(k, keys.size())).stream().filter(relevant::contains).count();
                double precision = (double) hits / k;
                double hit = hits > 0 ? 1.0 : 0.0;
                precisionSum.merge(k, precision, Double::sum);
                hitSum.merge(k, hit, Double::sum);
                scores.put("precision@" + k, round3(precision));
                scores.put("hit@" + k, round3(hit));
            }
            boolean matches = scores.entrySet().stream()
                    .allMatch(e -> e.getValue().equals(round3(Double.parseDouble(sealed.get(id).get(e.getKey())))));
            if (!matches) {
                perQuestionMismatches.add(id);
            }
            report.add(id + "," + String.join(",", scores.values()) + "," + matches + "," + hnsw40 + "," + hnsw100 + ","
                    + String.format(Locale.ROOT, "%.4f", ranked.get(0).similarity()) + ","
                    + String.join(" | ", keys));
        }

        Map<String, String> overall = new LinkedHashMap<>();
        for (int k : KS) {
            overall.put("precision@" + k, round3(precisionSum.get(k) / questions.size()));
            overall.put("hit@" + k, round3(hitSum.get(k) / questions.size()));
        }
        report.add("OVERALL," + String.join(",", overall.values()) + ",,,,");
        Files.write(out.resolve("final-precision-live.csv"), report);

        // The three out-of-scope fixtures the threshold alone is expected to catch (system-test-fixtures.csv).
        List<String> fixtures = new ArrayList<>();
        List<String> thresholdFixturesCovered = new ArrayList<>();
        fixtures.add("fixture_id,top1_similarity,covered,question");
        // Its last column, expected_behaviour, is free text with unquoted commas in some rows, so it is read as raw
        // records and only the first three fields are used (Python's DictReader silently tolerates the same rows).
        List<Map<String, String>> fixtureRows = new ArrayList<>();
        List<List<String>> records = Csv.records(Files.readString(evaluation.resolve("system-test-fixtures.csv")));
        for (List<String> record : records.subList(1, records.size())) {
            if (record.size() >= 3) {
                fixtureRows.add(Map.of("fixture_id", record.get(0), "question", record.get(2)));
            }
        }
        for (Map<String, String> fixture : fixtureRows) {
            List<RetrievedPassage> ranked = retrieval.rank(fixture.get("question"));
            boolean covered = retrieval.retrieve(fixture.get("question")).covered();
            if (covered && List.of("OOS01", "OOS02", "OOS03").contains(fixture.get("fixture_id"))) {
                thresholdFixturesCovered.add(fixture.get("fixture_id"));
            }
            fixtures.add(fixture.get("fixture_id") + "," + String.format(Locale.ROOT, "%.4f", ranked.get(0).similarity())
                    + "," + covered + ",\"" + fixture.get("question").replace("\"", "\"\"") + "\"");
        }
        Files.write(out.resolve("system-test-fixtures-live.csv"), fixtures);

        System.out.println("\n== Live final-set retrieval (kb " + rules.kbVersion() + ", " + rules.encoder() + ", k="
                + rules.k() + ")\n" + overall.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                        .collect(Collectors.joining("  "))
                + "\nsealed:   " + List.of("precision@1", "hit@1", "precision@3", "hit@3", "precision@5", "hit@5").stream()
                        .map(k -> k + "=" + round3(Double.parseDouble(sealed.get("OVERALL").get(k))))
                        .collect(Collectors.joining("  "))
                + "\nper-question mismatches with the sealed run: " + perQuestionMismatches
                + "\ndiagnostic - HNSW top " + rules.k() + " differs from exact at ef_search 40: " + hnswDiffers40
                + ", at ef_search 100: " + hnswDiffers100
                + "\nproduction query plan:\n" + plan + "\nHNSW forced (diagnostic):\n" + hnswPlan + "\n");

        assertThat(plan).as("the production query is exact (Decision 47)").doesNotContain("kb_passages_embedding");
        assertThat(thresholdFixturesCovered).as("OOS01-OOS03 fall below the threshold").isEmpty();
        assertThat(perQuestionMismatches).as("every question scores as in the sealed run").isEmpty();
        for (String key : overall.keySet()) {
            assertThat(overall.get(key)).as(key)
                    .isEqualTo(round3(Double.parseDouble(sealed.get("OVERALL").get(key))));
        }
    }

    /** The approximate-index ranking, for the diagnostic only: pgvector's {@code <=>}, which HNSW can serve. */
    private static final String HNSW_SQL = "SELECT passage_key FROM kb_passages "
            + "ORDER BY embedding <=> CAST(? AS vector) LIMIT ?";

    private static List<String> hnsw(TransactionTemplate tx, JdbcTemplate jdbc, float[] vector, int k, int efSearch) {
        return tx.execute(status -> {
            jdbc.execute("SET LOCAL enable_seqscan = off");
            jdbc.execute("SET LOCAL hnsw.ef_search = " + efSearch);
            return jdbc.queryForList(HNSW_SQL, String.class, KnowledgeBaseImporter.vectorLiteral(vector), k);
        });
    }

    /** The plan without the 768 query numbers, which would bury it. */
    private static String firstLines(List<String> plan) {
        return plan.stream().map(line -> line.replaceAll("'\\[[^\\]]*\\]'::vector", "'[query]'::vector"))
                .collect(Collectors.joining("\n"));
    }

    private static String round3(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
