package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.RealDatasets;
import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.careers.CareersImporter;
import com.careerguidance.backend.recommendation.RecommenderClient.ProfileAttributes;
import com.careerguidance.backend.recommendation.RecommenderClient.RankRequest;
import com.careerguidance.backend.recommendation.RecommenderClient.Ranked;
import com.careerguidance.backend.recommendation.RecommenderClient.RefreshRequest;

/**
 * What the backend sends the recommender and when (G-a E1; Decision 56, R3), against the real loaded careers, with
 * the recommender itself stubbed: no test needs it or Ollama.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class CareerRankingIntegrationTest {

    private static final ProfileAttributes PROFILE = new ProfileAttributes("Bachelor of Laws", List.of(),
            List.of("Critical Thinking"), List.of());

    @Autowired
    private CareersImporter importer;

    @Autowired
    private RecommenderRules rules;

    @Autowired
    private JdbcTemplate jdbc;

    /** A recommender that answers as told and records what it was sent. */
    static class StubRecommender implements RecommenderClient {
        final List<RefreshRequest> refreshes = new ArrayList<>();
        final List<RankRequest> ranks = new ArrayList<>();
        final List<RuntimeException> rankFailures = new ArrayList<>();
        RuntimeException refreshFailure;

        @Override
        public void refresh(RefreshRequest request) {
            if (refreshFailure != null) {
                throw refreshFailure;
            }
            refreshes.add(request);
        }

        @Override
        public List<Ranked> rank(RankRequest request) {
            ranks.add(request);
            if (!rankFailures.isEmpty()) {
                throw rankFailures.remove(0);
            }
            return List.of(new Ranked("C010", 0.7));
        }
    }

    private StubRecommender stub;
    private CareerRanking ranking;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE recommendation_items, recommendations, career_records CASCADE");
        importer.importCopy();
        stub = new StubRecommender();
        ranking = new CareerRanking(stub, jdbc, rules);
    }

    @Test
    void aRefreshSendsTheActiveCareersEncodedFieldsAndTheFrozenConfiguration() {
        jdbc.update("UPDATE career_records SET status = 'retired' WHERE career_id = 'C017'");

        assertThat(ranking.refresh()).isEqualTo(RealDatasets.DATASET_VERSION);

        RefreshRequest sent = stub.refreshes.get(0);
        assertThat(sent.datasetVersion()).isEqualTo(RealDatasets.DATASET_VERSION);
        assertThat(sent.encoder()).isEqualTo("nomic-embed-text");
        assertThat(sent.dimensions()).isEqualTo(768);
        assertThat(sent.encodedFields()).containsExactly("title", "description", "required_skills", "related_fields");
        assertThat(sent.profileFields()).containsExactly("programme", "courses", "declared_skills", "interests");
        // G-a test 2: a retired career is never sent, so it can never be ranked.
        assertThat(sent.careers()).hasSize(RealDatasets.CAREERS - 1).noneMatch(c -> c.careerId().equals("C017"));
        assertThat(sent.careers().get(0).title()).isEqualTo("Software Engineer");
    }

    @Test
    void aRankingAsksForTheLoadedVersionAndTheFrozenNumberOfResults() {
        CareerRanking.Ranking result = ranking.rank(PROFILE);

        assertThat(result.datasetVersion()).isEqualTo(RealDatasets.DATASET_VERSION);
        assertThat(result.results()).containsExactly(new Ranked("C010", 0.7));
        assertThat(stub.ranks).singleElement().satisfies(r -> {
            assertThat(r.datasetVersion()).isEqualTo(RealDatasets.DATASET_VERSION);
            assertThat(r.topN()).isEqualTo(25); // Decision 78: the pool; the list is its first five that keep to the cap
            assertThat(r.profile()).isEqualTo(PROFILE);
        });
        assertThat(stub.refreshes).isEmpty();
    }

    @Test
    void aStaleRecommenderIsRefreshedOnceAndAskedAgain() {
        stub.rankFailures.add(new RecommenderClient.StaleException("not loaded"));

        CareerRanking.Ranking result = ranking.rank(PROFILE);

        assertThat(result.results()).containsExactly(new Ranked("C010", 0.7));
        assertThat(stub.refreshes).hasSize(1);
        assertThat(stub.ranks).hasSize(2);
    }

    @Test
    void stillStaleAfterTheRefreshIsUnavailable() {
        stub.rankFailures.add(new RecommenderClient.StaleException("not loaded"));
        stub.rankFailures.add(new RecommenderClient.StaleException("not loaded"));

        assertThatThrownBy(() -> ranking.rank(PROFILE)).isInstanceOf(CareerRanking.UnavailableNowException.class);
        assertThat(stub.refreshes).hasSize(1);
    }

    @Test
    void aRefreshThatFailsMakesTheRankingUnavailable() {
        stub.rankFailures.add(new RecommenderClient.StaleException("not loaded"));
        stub.refreshFailure = new RecommenderClient.UnavailableException("encoder unavailable");

        assertThatThrownBy(() -> ranking.rank(PROFILE)).isInstanceOf(CareerRanking.UnavailableNowException.class);
    }

    @Test
    void anUnavailableRecommenderIsUnavailableWithoutARefresh() {
        stub.rankFailures.add(new RecommenderClient.UnavailableException("down"));

        assertThatThrownBy(() -> ranking.rank(PROFILE)).isInstanceOf(CareerRanking.UnavailableNowException.class);
        assertThat(stub.refreshes).isEmpty();
    }

    @Test
    void withNoActiveCareersNothingIsAsked() {
        jdbc.update("UPDATE career_records SET status = 'retired'");

        assertThatThrownBy(() -> ranking.rank(PROFILE)).isInstanceOf(CareerRanking.UnavailableNowException.class);
        assertThatThrownBy(() -> ranking.refresh()).isInstanceOf(CareerRanking.UnavailableNowException.class);
        assertThat(stub.ranks).isEmpty();
        assertThat(stub.refreshes).isEmpty();
    }
}
