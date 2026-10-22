package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/**
 * Retrieval against real pgvector with passages whose similarities are known in advance. The point is
 * the direction of cosine distance: ordering it the wrong way still returns rows, just the least similar
 * ones first. And the ranking must stay exact (Decision 47), never served by the approximate index.
 */
@SpringBootTest
@Import(PostgresTestcontainersConfiguration.class)
class RetrievalIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RetrievalRules rules;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactions;

    @BeforeEach
    void emptyTable() {
        jdbc.execute("TRUNCATE kb_passages RESTART IDENTITY");
    }

    /** A unit vector in the plane of the first two axes, at the given cosine to the first axis. */
    private float[] atCosine(double cosine) {
        float[] v = new float[rules.dimensions()];
        v[0] = (float) cosine;
        v[1] = (float) Math.sqrt(1 - cosine * cosine);
        return v;
    }

    private void insert(String key, float[] embedding) {
        jdbc.update("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                + "VALUES (?, 'doc', ?, '{\"document_title\": \"Doc\"}'::jsonb, CAST(? AS vector))",
                key, "text of " + key, KnowledgeBaseImporter.vectorLiteral(embedding));
    }

    private void insertGuide(String key, float[] embedding) {
        jdbc.update("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                + "VALUES (?, 'platform-guide', ?, '{\"document_title\": \"Guide\", \"category\": \"platform-guide\"}'::jsonb, "
                + "CAST(? AS vector))", key, "text of " + key, KnowledgeBaseImporter.vectorLiteral(embedding));
    }

    /**
     * Decision 85, on real pgvector: the guide's passages are ranked apart from the rest and join only when the guide's best
     * passage beats the best other passage by the rule file's margin. A guide passage that is nearest by less is left out, and the
     * other documents fill the list as they ranked before the guide existed.
     */
    @Test
    void theGuideJoinsOnlyWhenItClearlyLeadsAndOtherwiseTheOtherDocumentsRankAlone() {
        assertThat(rules.platformGuide()).isNotNull();
        double margin = rules.platformGuide().margin();
        insert("a", atCosine(0.80));
        insert("b", atCosine(0.70));
        insertGuide("guide-close", atCosine(0.80 + margin / 2));

        assertThat(askingAtFirstAxis().rank("any question")).extracting(RetrievedPassage::passageKey).containsExactly("a", "b");

        insertGuide("guide-clear", atCosine(0.80 + margin * 1.5));
        List<RetrievedPassage> ranked = askingAtFirstAxis().rank("any question");
        assertThat(ranked).extracting(RetrievedPassage::passageKey).containsExactly("guide-clear", "guide-close", "a", "b");
        assertThat(ranked).extracting(RetrievedPassage::rank).containsExactly(1, 2, 3, 4);
    }

    private RetrievalService askingAtFirstAxis() {
        return new RetrievalService(rules, texts -> List.of(atCosine(1.0)), jdbc);
    }

    @Test
    void theMostSimilarPassagesComeFirstWithSimilarityOneMinusDistance() {
        // Inserted out of order on purpose, with more passages than k.
        insert("far", atCosine(-1.0));
        insert("c", atCosine(0.65));
        insert("a", atCosine(1.0));
        insert("e", atCosine(0.10));
        insert("b", atCosine(0.80));
        insert("d", atCosine(0.40));
        insert("f", atCosine(0.0));

        List<RetrievedPassage> ranked = askingAtFirstAxis().rank("any question");

        assertThat(ranked).hasSize(rules.k());
        assertThat(ranked).extracting(RetrievedPassage::passageKey).containsExactly("a", "b", "c", "d", "e");
        assertThat(ranked).extracting(RetrievedPassage::rank).containsExactly(1, 2, 3, 4, 5);
        assertThat(ranked.get(0).similarity()).isCloseTo(1.0, within(1e-6));
        assertThat(ranked.get(1).similarity()).isCloseTo(0.80, within(1e-6));
        assertThat(ranked.get(2).similarity()).isCloseTo(0.65, within(1e-6));
        assertThat(ranked.get(0).documentTitle()).isEqualTo("Doc");
    }

    @Test
    void retrieveKeepsOnlyThePassagesThatClearTheThreshold() {
        insert("a", atCosine(0.90));
        insert("b", atCosine(0.70));
        insert("c", atCosine(0.50));

        RetrievalService.Retrieval retrieval = askingAtFirstAxis().retrieve("any question");

        assertThat(retrieval.covered()).isTrue();
        assertThat(retrieval.passages()).extracting(RetrievedPassage::passageKey).containsExactly("a", "b");
        assertThat(retrieval.kbVersion()).isEqualTo(rules.kbVersion());
    }

    @Test
    void aQuestionNothingClearsIsNotCovered() {
        insert("a", atCosine(0.55));
        insert("b", atCosine(0.30));

        RetrievalService.Retrieval retrieval = askingAtFirstAxis().retrieve("What is the capital of France?");

        assertThat(retrieval.covered()).isFalse();
        assertThat(retrieval.passages()).isEmpty();
    }

    @Test
    void rankingNeverUsesTheApproximateIndexEvenWhenThePlannerIsPushedTowardsIt() {
        insert("a", atCosine(0.90));
        String vector = KnowledgeBaseImporter.vectorLiteral(atCosine(1.0));

        List<String> plan = new org.springframework.transaction.support.TransactionTemplate(transactions)
                .execute(status -> {
                    jdbc.execute("SET LOCAL enable_seqscan = off");
                    return jdbc.queryForList("EXPLAIN " + RetrievalService.RANK_SQL, String.class, vector, vector,
                            rules.k());
                });

        assertThat(String.join("\n", plan)).doesNotContain("kb_passages_embedding").contains("Seq Scan on kb_passages");
    }

    @Test
    void anEmptyStoreIsUnavailableNotNotCovered() {
        assertThatThrownBy(() -> askingAtFirstAxis().retrieve("any question"))
                .isInstanceOf(KnowledgeBaseUnavailableException.class);
    }
}
