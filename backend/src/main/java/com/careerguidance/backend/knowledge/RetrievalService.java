package com.careerguidance.backend.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * FR-03's retrieval rules (G-e point 1): embed the question with the frozen encoder, take the top k
 * passages by cosine similarity from pgvector, and keep only those that clear the similarity threshold.
 * The grounding core that CV review and interview practice will call too (Section 3.7.1).
 */
public class RetrievalService {

    /**
     * Exact ranking by cosine <em>distance</em> (Decision 47): ascending distance is descending similarity, and
     * similarity is {@code 1 - distance}. {@code cosine_distance()} is the function behind pgvector's {@code <=>}
     * operator, so it computes the same value; unlike the operator, the HNSW index cannot serve it, so every
     * passage is compared and the top k are always the true top k, as in the sealed evaluation. The index stays in
     * the schema for a deliberate, measured switch if the knowledge base ever grows large enough to need it.
     */
    static final String RANK_SQL = """
            SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text,
                   1 - cosine_distance(embedding, CAST(? AS vector)) AS similarity
            FROM kb_passages
            ORDER BY cosine_distance(embedding, CAST(? AS vector))
            LIMIT ?""";

    private final RetrievalRules rules;
    private final EmbeddingClient embeddings;
    private final JdbcTemplate jdbc;

    public String kbVersion() {
        return rules.kbVersion();
    }

    public RetrievalService(RetrievalRules rules, EmbeddingClient embeddings, JdbcTemplate jdbc) {
        this.rules = rules;
        this.embeddings = embeddings;
        this.jdbc = jdbc;
    }

    /** One retrieved passage; {@code rank} is its 1-based place in the top k before the threshold is applied. */
    public record RetrievedPassage(String passageKey, String documentId, String documentTitle, String text, int rank,
            double similarity) {
    }

    /**
     * The passages that cleared the threshold, in rank order, and the knowledge-base version they came from.
     * Empty means the knowledge base does not cover the question: no model call may follow (G-e point 2).
     */
    public record Retrieval(List<RetrievedPassage> passages, String kbVersion) {

        public boolean covered() {
            return !passages.isEmpty();
        }
    }

    public Retrieval retrieve(String question) {
        return new Retrieval(clearingThreshold(rank(question), rules.similarityThreshold()), rules.kbVersion());
    }

    /**
     * A follow-up in a conversation (G-e point 5; Decision 48(e)): two searches, one on the question alone and one
     * on the previous student question joined with it. Each passage keeps its higher similarity, the top k are
     * taken by that score, and the threshold applies to it. A short follow-up ("What should I study to become
     * one?") is found through the joined search; a change of topic is found at full strength through its own.
     */
    public Retrieval retrieve(String question, String previousQuestion) {
        if (previousQuestion == null || previousQuestion.isBlank()) {
            return retrieve(question);
        }
        List<float[]> vectors = embeddings.embed(List.of(question, joined(previousQuestion, question)));
        List<RetrievedPassage> merged = merge(rank(vectors.get(0)), rank(vectors.get(1)), rules.k());
        return new Retrieval(clearingThreshold(merged, rules.similarityThreshold()), rules.kbVersion());
    }

    public static String joined(String previousQuestion, String question) {
        return previousQuestion.strip() + " " + question.strip();
    }

    /**
     * The union of two top-k lists, each passage at its higher similarity, re-ranked 1..k. Taking the union of the
     * two top-k lists loses nothing: a passage outside both cannot outscore k passages that are inside one of them.
     */
    static List<RetrievedPassage> merge(List<RetrievedPassage> first, List<RetrievedPassage> second, int k) {
        Map<String, RetrievedPassage> best = new LinkedHashMap<>();
        for (List<RetrievedPassage> list : List.of(first, second)) {
            for (RetrievedPassage p : list) {
                best.merge(p.passageKey(), p, (kept, other) -> other.similarity() > kept.similarity() ? other : kept);
            }
        }
        List<RetrievedPassage> sorted = best.values().stream()
                .sorted(Comparator.comparingDouble(RetrievedPassage::similarity).reversed()
                        .thenComparing(RetrievedPassage::passageKey))
                .limit(k)
                .toList();
        List<RetrievedPassage> ranked = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            RetrievedPassage p = sorted.get(i);
            ranked.add(new RetrievedPassage(p.passageKey(), p.documentId(), p.documentTitle(), p.text(), i + 1,
                    p.similarity()));
        }
        return ranked;
    }

    /**
     * The top k by similarity, before the threshold: what precision@k is measured on (NFR-01), exactly as the
     * sealed evaluation scored the ranking.
     */
    public List<RetrievedPassage> rank(String question) {
        return rank(embeddings.embed(List.of(question)).get(0));
    }

    List<RetrievedPassage> rank(float[] questionVector) {
        String vector = KnowledgeBaseImporter.vectorLiteral(questionVector);
        int[] rank = {0};
        List<RetrievedPassage> ranked = jdbc.query(RANK_SQL, (rs, row) -> new RetrievedPassage(
                rs.getString("passage_key"), rs.getString("document_id"), rs.getString("document_title"),
                rs.getString("source_text"), ++rank[0], rs.getDouble("similarity")), vector, vector, rules.k());
        if (ranked.isEmpty()) {
            // An empty table is not "not covered": the knowledge base was never loaded, and saying it covers
            // nothing would be false. FR-03's exception path (a retry message) applies instead.
            throw new KnowledgeBaseUnavailableException("kb_passages is empty; the knowledge base has not been loaded");
        }
        return ranked;
    }

    /**
     * CV review's grounding (FR-05; G-b point 5; Decision 58, R4): every passage of one knowledge-base category and,
     * when a document is named, every passage of that document, in the order they were loaded, each with its similarity
     * to the given vector. There is no top k and no threshold: G-b names the material, and a whole CV is a poor
     * similarity query (measured 2026-10-10). The similarities are recorded for the audit, not used to choose.
     */
    static final String GROUNDING_SQL = """
            SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text,
                   1 - cosine_distance(embedding, CAST(? AS vector)) AS similarity
            FROM kb_passages
            WHERE provenance->>'category' = ? OR document_id = ?
            ORDER BY (document_id = ?), passage_id""";

    public List<RetrievedPassage> everyPassageOf(String category, String documentId, float[] vector) {
        String literal = KnowledgeBaseImporter.vectorLiteral(vector);
        int[] rank = {0};
        return jdbc.query(GROUNDING_SQL, (rs, row) -> new RetrievedPassage(rs.getString("passage_key"),
                rs.getString("document_id"), rs.getString("document_title"), rs.getString("source_text"), ++rank[0],
                rs.getDouble("similarity")), literal, category, documentId, documentId);
    }

    /**
     * Keeps a passage whose similarity is at or above the threshold. {@code curation-rules.json} defines the
     * threshold as the point <em>below</em> which there is no good match, so a passage exactly at it clears it.
     */
    static List<RetrievedPassage> clearingThreshold(List<RetrievedPassage> ranked, double threshold) {
        return ranked.stream().filter(p -> p.similarity() >= threshold).toList();
    }
}
