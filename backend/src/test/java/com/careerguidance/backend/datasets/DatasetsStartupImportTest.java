package com.careerguidance.backend.datasets;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.RealDatasets;
import com.careerguidance.backend.PostgresTestcontainersConfiguration;

/**
 * Part 2, rule 9: the backend runs the administrator's own import when it starts, then makes sure the recommender holds
 * the loaded careers. Shown by its effect on a fresh database (gotcha T24: a clean startup log is not evidence), with
 * the model server and the recommender stood in for. The import-on-startup setting is on here and off everywhere else.
 */
// The intent examples are embedded by the same encoder at start-up; this test counts what the import embeds.
@SpringBootTest(properties = { "app.datasets.import-on-startup=true", "app.assistant.intent.preload=false" })
@Import({PostgresTestcontainersConfiguration.class, DatasetImportIntegrationTest.Fakes.class})
class DatasetsStartupImportTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DatasetImportIntegrationTest.FakeEncoder encoder;

    @Autowired
    private DatasetImportIntegrationTest.FakeRecommender recommender;

    @Test
    void startingAgainstAnEmptyDatabaseLoadsBothHalvesAndGivesTheRecommenderTheCareers() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM career_records WHERE status = 'active'", Integer.class))
                .isEqualTo(RealDatasets.CAREERS);
        assertThat(jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class))
                .containsExactly(RealDatasets.DATASET_VERSION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class)).isGreaterThan(RealDatasets.DOCUMENTS);
        assertThat(encoder.texts.get()).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class));

        // Once: the import refreshed the recommender, so the start-up does not do it a second time.
        assertThat(recommender.heldVersion).isEqualTo(RealDatasets.DATASET_VERSION);
        assertThat(recommender.heldIds).hasSize(RealDatasets.CAREERS);
        assertThat(recommender.refreshes).isEqualTo(1);
    }
}
