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

    /** The same ranking over one category's passages only (Decision 85: the platform guide). */
    static final String RANK_IN_CATEGORY_SQL = """
            SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text,
                   1 - cosine_distance(embedding, CAST(? AS vector)) AS similarity
            FROM kb_passages
            WHERE provenance->>'category' = ?
            ORDER BY cosine_distance(embedding, CAST(? AS vector))
            LIMIT ?""";

    /** The same ranking over every passage outside one category. */
    static final String RANK_OUTSIDE_CATEGORY_SQL = """
            SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text,
                   1 - cosine_distance(embedding, CAST(? AS vector)) AS similarity
            FROM kb_passages
            WHERE provenance->>'category' IS DISTINCT FROM ?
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
    public record Retrieval(List<RetrievedPassage> passages, String kbVersion, List<RetrievedPassage> considered) {

        /** @param considered the top k before the threshold: what the question came nearest to, covered or not */
        public Retrieval {
            considered = considered == null ? passages : considered;
        }

        public Retrieval(List<RetrievedPassage> passages, String kbVersion) {
            this(passages, kbVersion, passages);
        }

        public boolean covered() {
            return !passages.isEmpty();
        }
    }

    public Retrieval retrieve(String question) {
        return retrieve(embeddings.embed(List.of(question)));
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
        return retrieve(embeddings.embed(List.of(question, joined(previousQuestion, question))));
    }

    /**
     * The same retrieval from vectors the caller has already made, so the assistant embeds a message once and uses
     * the question's vector for its intent as well (design record 3.1). One vector is a search on the question alone;
     * several are searches whose results are merged, each passage at its highest similarity (as above).
     *
     * @param searchVectors the question's own vector first, then the vectors of any joined or widened searches
     */
    public Retrieval retrieve(List<float[]> searchVectors) {
        List<RetrievedPassage> found;
        if (searchVectors.size() == 1) {
            found = rank(searchVectors.get(0));
        } else {
            found = merge(searchVectors.stream().map(this::rank).toList(), rules.k());
        }
        return new Retrieval(clearingThreshold(found, rules.similarityThreshold()), rules.kbVersion(), found);
    }

    /**
     * The assistant's search of one category (Decision 92(b)): the top k of that category's passages alone, by the same exact
     * ranking, with the same threshold. A null or blank category is {@link #retrieve(List)} on the one vector, the platform
     * guide's margin included.
     */
    public Retrieval retrieveIn(float[] vector, String category) {
        if (category == null || category.isBlank()) {
            return retrieve(List.of(vector));
        }
        String literal = KnowledgeBaseImporter.vectorLiteral(vector);
        List<RetrievedPassage> found = query(RANK_IN_CATEGORY_SQL, literal, category, literal, rules.k());
        return new Retrieval(clearingThreshold(found, rules.similarityThreshold()), rules.kbVersion(), found);
    }

    /** Every passage of one document, in the order it was loaded, ranked from 1 in that order; empty if it is not in the index. */
    public List<RetrievedPassage> passagesOfDocument(String documentId) {
        int[] rank = {0};
        return jdbc.query("SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text "
                + "FROM kb_passages WHERE document_id = ? ORDER BY passage_id", (rs, row) -> new RetrievedPassage(
                        rs.getString("passage_key"), rs.getString("document_id"), rs.getString("document_title"),
                        rs.getString("source_text"), ++rank[0], 1.0), documentId);
    }

    /** The similarity a passage must reach to count as covering a question (the frozen threshold). */
    public double similarityThreshold() {
        return rules.similarityThreshold();
    }

    public static String joined(String previousQuestion, String question) {
        return previousQuestion.strip() + " " + question.strip();
    }

    /**
     * The union of two top-k lists, each passage at its higher similarity, re-ranked 1..k. Taking the union of the
     * two top-k lists loses nothing: a passage outside both cannot outscore k passages that are inside one of them.
     */
    static List<RetrievedPassage> merge(List<RetrievedPassage> first, List<RetrievedPassage> second, int k) {
        return merge(List.of(first, second), k);
    }

    /** The same for any number of searches. */
    static List<RetrievedPassage> merge(List<List<RetrievedPassage>> searches, int k) {
        Map<String, RetrievedPassage> best = new LinkedHashMap<>();
        for (List<RetrievedPassage> list : searches) {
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
        RetrievalRules.PlatformGuide guide = rules.platformGuide();
        List<RetrievedPassage> ranked;
        if (guide == null) {
            ranked = query(RANK_SQL, vector, vector, rules.k());
        } else {
            ranked = withPlatformGuide(query(RANK_OUTSIDE_CATEGORY_SQL, vector, guide.category(), vector, rules.k()),
                    query(RANK_IN_CATEGORY_SQL, vector, guide.category(), vector, rules.k()), guide.margin(), rules.k());
        }
        if (ranked.isEmpty()) {
            // An empty table is not "not covered": the knowledge base was never loaded, and saying it covers
            // nothing would be false. FR-03's exception path (a retry message) applies instead.
            throw new KnowledgeBaseUnavailableException("kb_passages is empty; the knowledge base has not been loaded");
        }
        return ranked;
    }

    private List<RetrievedPassage> query(String sql, Object... arguments) {
        int[] rank = {0};
        return jdbc.query(sql, (rs, row) -> new RetrievedPassage(rs.getString("passage_key"), rs.getString("document_id"),
                rs.getString("document_title"), rs.getString("source_text"), ++rank[0], rs.getDouble("similarity")), arguments);
    }

    /**
     * Decision 85: the platform guide's passages join only when the guide is clearly what the question is about, that is when its
     * best passage beats the best passage of every other document by at least {@code margin}; then the two lists are ranked
     * together. Otherwise the other documents' top k stand alone, exactly as they ranked before the guide existed, so a question
     * about writing a CV gets CV guidance and not the guide's account of the CV Review screen.
     *
     * @param others the top k outside the guide, ranked
     * @param guide the guide's own top k, ranked
     */
    static List<RetrievedPassage> withPlatformGuide(List<RetrievedPassage> others, List<RetrievedPassage> guide, double margin,
            int k) {
        if (guide.isEmpty()) {
            return others;
        }
        if (!others.isEmpty() && guide.get(0).similarity() - others.get(0).similarity() < margin) {
            return others;
        }
        return merge(List.of(others, guide), k);
    }

    /**
     * CV review's grounding (FR-05; G-b point 5; Decision 58, R4; Decision 60 and 68(h)): every passage of the named
     * documents and, when a profile document is named, every passage of it, in the order they were loaded, each with its
     * similarity to the given vector. There is no top k and no threshold: G-b names the material, and a whole CV is a
     * poor similarity query (measured 2026-10-10). The similarities are recorded for the audit, not used to choose. The
     * documents are named, not found by category, so the knowledge base can grow without lengthening the prompt.
     */
    public List<RetrievedPassage> passagesOfDocuments(List<String> documentIds, String profileDocumentId, float[] vector) {
        String literal = KnowledgeBaseImporter.vectorLiteral(vector);
        String placeholders = String.join(", ", java.util.Collections.nCopies(documentIds.size(), "?"));
        String sql = "SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text, "
                + "1 - cosine_distance(embedding, CAST(? AS vector)) AS similarity FROM kb_passages "
                + "WHERE document_id IN (" + placeholders + ") OR document_id = ? "
                + "ORDER BY (document_id = ?), passage_id";
        List<Object> arguments = new java.util.ArrayList<>();
        arguments.add(literal);
        arguments.addAll(documentIds);
        arguments.add(profileDocumentId);
        arguments.add(profileDocumentId);
        int[] rank = {0};
        return jdbc.query(sql, (rs, row) -> new RetrievedPassage(rs.getString("passage_key"),
                rs.getString("document_id"), rs.getString("document_title"), rs.getString("source_text"), ++rank[0],
                rs.getDouble("similarity")), arguments.toArray());
    }

    /**
     * The passages of named sections (Decision 69(b), (c)): a section key is {@code document#section-slug}, and every chunk of the
     * section is returned, in the order the keys are given and then the chunks' own order, ranked from 1 in that order, each with
     * its similarity to the given vector. There is no threshold: the flow that names the material has chosen it, and the
     * similarity is recorded for the audit or used to choose between the passages of several sections. A section that is not in
     * the index gives nothing, so the caller sees a shortfall instead of a guess.
     */
    public List<RetrievedPassage> passagesOfSections(List<String> sectionKeys, float[] vector) {
        if (sectionKeys.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(sectionKeys.size(), "?"));
        List<Object> arguments = new java.util.ArrayList<>();
        arguments.add(KnowledgeBaseImporter.vectorLiteral(vector));
        arguments.addAll(sectionKeys);
        List<RetrievedPassage> found = jdbc.query("SELECT passage_key, document_id, provenance->>'document_title' AS document_title, "
                + "source_text, 1 - cosine_distance(embedding, CAST(? AS vector)) AS similarity FROM kb_passages "
                + "WHERE regexp_replace(passage_key, '#[0-9]+$', '') IN (" + placeholders + ") ORDER BY passage_id",
                (rs, row) -> new RetrievedPassage(rs.getString("passage_key"), rs.getString("document_id"),
                        rs.getString("document_title"), rs.getString("source_text"), 0, rs.getDouble("similarity")),
                arguments.toArray());
        List<RetrievedPassage> ordered = found.stream()
                .sorted(Comparator.comparingInt((RetrievedPassage p) -> sectionKeys.indexOf(sectionOf(p.passageKey())))
                        .thenComparing(RetrievedPassage::passageKey))
                .toList();
        List<RetrievedPassage> ranked = new ArrayList<>(ordered.size());
        for (int i = 0; i < ordered.size(); i++) {
            RetrievedPassage p = ordered.get(i);
            ranked.add(new RetrievedPassage(p.passageKey(), p.documentId(), p.documentTitle(), p.text(), i + 1, p.similarity()));
        }
        return ranked;
    }

    /** {@code document#section-slug#2} is in section {@code document#section-slug}. */
    static String sectionOf(String passageKey) {
        return passageKey.replaceAll("#[0-9]+$", "");
    }

    /**
     * The passages with the given keys, as they are now in the index, for rebuilding the prompt an earlier turn was
     * answered with (Decision 65). Rank and similarity are not known here; the caller has them from the grounding
     * record. A key no longer in the index is absent from the result.
     */
    public Map<String, RetrievedPassage> passagesByKey(java.util.Collection<String> keys) {
        Map<String, RetrievedPassage> found = new LinkedHashMap<>();
        if (keys.isEmpty()) {
            return found;
        }
        List<String> distinct = keys.stream().distinct().toList();
        String placeholders = String.join(", ", java.util.Collections.nCopies(distinct.size(), "?"));
        jdbc.query("SELECT passage_key, document_id, provenance->>'document_title' AS document_title, source_text "
                + "FROM kb_passages WHERE passage_key IN (" + placeholders + ")", rs -> {
                    found.put(rs.getString("passage_key"), new RetrievedPassage(rs.getString("passage_key"),
                            rs.getString("document_id"), rs.getString("document_title"), rs.getString("source_text"), 0,
                            0));
                }, distinct.toArray());
        return found;
    }

    /**
     * Keeps a passage whose similarity is at or above the threshold. {@code curation-rules.json} defines the
     * threshold as the point <em>below</em> which there is no good match, so a passage exactly at it clears it.
     */
    static List<RetrievedPassage> clearingThreshold(List<RetrievedPassage> ranked, double threshold) {
        return ranked.stream().filter(p -> p.similarity() >= threshold).toList();
    }
}
