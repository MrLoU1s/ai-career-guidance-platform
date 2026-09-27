package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;

import tools.jackson.databind.json.JsonMapper;

/**
 * The import against the deployment's own database image (pgvector), over the real datasets folder,
 * with a stubbed encoder: no Ollama needed. The live encoder's run is the Stage 1 checkpoint.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class KnowledgeBaseImporterIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private RetrievalRules rules;

    @Autowired
    private KnowledgeBaseProperties properties;

    @Autowired
    private JsonMapper json;

    @BeforeEach
    void emptyTable() {
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
    }

    /** A unit vector derived from the text, so equal texts embed equally and nothing is random between runs. */
    private List<float[]> fakeEmbeddings(List<String> texts, int dimensions) {
        List<float[]> vectors = new ArrayList<>();
        for (String text : texts) {
            Random random = new Random(text.hashCode());
            float[] v = new float[dimensions];
            double norm = 0;
            for (int i = 0; i < dimensions; i++) {
                v[i] = (float) random.nextGaussian();
                norm += v[i] * v[i];
            }
            for (int i = 0; i < dimensions; i++) {
                v[i] /= (float) Math.sqrt(norm);
            }
            vectors.add(v);
        }
        return vectors;
    }

    private KnowledgeBaseImporter importer(EmbeddingClient embeddings) {
        return new KnowledgeBaseImporter(rules, properties.datasetsDir(), embeddings, jdbc,
                new TransactionTemplate(transactions), json);
    }

    private KnowledgeBaseImporter working() {
        return importer(texts -> fakeEmbeddings(texts, rules.dimensions()));
    }

    @Test
    void loadsEveryPassageOfEveryRegisteredDocumentWithItsProvenance() {
        KnowledgeBaseImporter importer = working();
        int expected = importer.prepare().size();

        KnowledgeBaseImporter.Result result = importer.importAll();

        assertThat(result.imported()).isTrue();
        assertThat(result.passages()).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT document_id) FROM kb_passages", Integer.class))
                .isEqualTo(Csv.read(readRegister()).size());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages WHERE vector_dims(embedding) = ?",
                Integer.class, rules.dimensions())).isEqualTo(expected);

        Map<String, Object> row = jdbc.queryForMap("SELECT passage_key, document_id, provenance->>'document_title' AS title,"
                + " provenance->>'kb_version' AS kb_version, provenance->>'section' AS section,"
                + " jsonb_array_length(provenance->'licence_ids') AS licences"
                + " FROM kb_passages WHERE passage_key LIKE 'cv-content#%' ORDER BY passage_id LIMIT 1");
        assertThat((String) row.get("passage_key")).startsWith("cv-content#");
        assertThat(row.get("document_id")).isEqualTo("cv-content");
        assertThat((String) row.get("title")).isNotBlank();
        assertThat(row.get("kb_version")).isEqualTo(rules.kbVersion());
        assertThat((String) row.get("section")).isNotBlank();
        assertThat((Integer) row.get("licences")).isPositive();
    }

    @Test
    void aSecondImportOfTheSameVersionChangesNothing() {
        working().importAll();
        Long firstId = jdbc.queryForObject("SELECT min(passage_id) FROM kb_passages", Long.class);

        KnowledgeBaseImporter.Result again = working().importIfStale();

        assertThat(again.imported()).isFalse();
        assertThat(jdbc.queryForObject("SELECT min(passage_id) FROM kb_passages", Long.class)).isEqualTo(firstId);
    }

    @Test
    void anOlderVersionIsReplaced() {
        working().importAll();
        jdbc.update("UPDATE kb_passages SET provenance = jsonb_set(provenance, '{kb_version}', '\"0.0.1\"')");

        assertThat(working().importIfStale().imported()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages WHERE provenance->>'kb_version' = ?",
                Integer.class, rules.kbVersion())).isEqualTo(working().prepare().size());
    }

    @Test
    void aModelFailurePartWayThroughLeavesThePreviousPassagesUntouched() {
        working().importAll();
        String before = jdbc.queryForObject("SELECT string_agg(passage_key, ',' ORDER BY passage_id) FROM kb_passages",
                String.class);
        AtomicInteger calls = new AtomicInteger();
        KnowledgeBaseImporter failing = importer(texts -> {
            if (calls.incrementAndGet() == 3) {
                throw new ModelUnavailableException("model went away");
            }
            return fakeEmbeddings(texts, rules.dimensions());
        });

        assertThatThrownBy(failing::importAll).isInstanceOf(ModelUnavailableException.class);

        assertThat(jdbc.queryForObject("SELECT string_agg(passage_key, ',' ORDER BY passage_id) FROM kb_passages",
                String.class)).isEqualTo(before);
    }

    @Test
    void aVectorOfTheWrongWidthIsRefusedBeforeAnythingIsWritten() {
        KnowledgeBaseImporter wrongWidth = importer(texts -> fakeEmbeddings(texts, rules.dimensions() - 1));

        assertThatThrownBy(wrongWidth::importAll).isInstanceOf(ModelUnavailableException.class)
                .hasMessageContaining(String.valueOf(rules.dimensions()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isZero();
    }

    private String readRegister() {
        try {
            return java.nio.file.Files.readString(properties.datasetsDir().resolve("knowledge-base/documents.csv"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
