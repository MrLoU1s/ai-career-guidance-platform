package com.careerguidance.backend.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the knowledge base into {@code kb_passages} (IR-04; Figure 4.16's import path): reads the
 * register and documents from the datasets folder, chunks them at the frozen configuration, embeds
 * every passage with the frozen encoder, and replaces the table's contents in one transaction.
 *
 * <p>All or nothing: every embedding is computed before the transaction opens, so a model failure part
 * way through leaves the previous passages exactly as they were. The table is a derived load of the
 * version-controlled documents (Decision 28), so replacing it whole loses nothing.
 */
public class KnowledgeBaseImporter {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseImporter.class);

    /** {@code tools/eval_final.py} embedded the sealed run's passages 16 at a time; the live load does the same. */
    static final int EMBED_BATCH = 16;

    private final RetrievalRules rules;
    private final Path datasetsDir;
    private final EmbeddingClient embeddings;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json;

    public KnowledgeBaseImporter(RetrievalRules rules, Path datasetsDir, EmbeddingClient embeddings, JdbcTemplate jdbc,
            TransactionTemplate tx, JsonMapper json) {
        this.rules = rules;
        this.datasetsDir = datasetsDir;
        this.embeddings = embeddings;
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    public record Result(boolean imported, int passages, String kbVersion) {
    }

    record Prepared(Chunker.Passage passage, String provenance) {
    }

    /** Imports only if the stored passages are not exactly the current version's (count and kb_version). */
    public Result importIfStale() {
        List<Prepared> passages = prepare();
        Integer stored = jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class);
        Integer current = jdbc.queryForObject(
                "SELECT count(*) FROM kb_passages WHERE provenance->>'kb_version' = ?", Integer.class, rules.kbVersion());
        if (stored != null && stored == passages.size() && current != null && current == passages.size()) {
            log.info("Knowledge base {} already loaded: {} passages", rules.kbVersion(), passages.size());
            return new Result(false, passages.size(), rules.kbVersion());
        }
        return load(passages);
    }

    /** Rebuilds the table unconditionally. */
    public Result importAll() {
        return load(prepare());
    }

    private Result load(List<Prepared> passages) {
        Integer columnDimensions = jdbc.queryForObject("SELECT atttypmod FROM pg_attribute "
                + "WHERE attrelid = 'kb_passages'::regclass AND attname = 'embedding'", Integer.class);
        if (columnDimensions == null || columnDimensions != rules.dimensions()) {
            throw new IllegalStateException("kb_passages.embedding holds " + columnDimensions + " dimensions but "
                    + RetrievalRules.RULES_FILE + " says " + rules.encoder() + " has " + rules.dimensions()
                    + "; a new migration is needed before this encoder can be loaded");
        }

        List<float[]> vectors = new ArrayList<>(passages.size());
        for (int from = 0; from < passages.size(); from += EMBED_BATCH) {
            List<String> batch = passages.subList(from, Math.min(from + EMBED_BATCH, passages.size())).stream()
                    .map(p -> p.passage().text()).toList();
            vectors.addAll(embeddings.embed(batch));
        }
        for (float[] vector : vectors) {
            if (vector.length != rules.dimensions()) {
                throw new ModelUnavailableException(rules.encoder() + " returned a " + vector.length
                        + "-dimensional vector; " + RetrievalRules.RULES_FILE + " says " + rules.dimensions());
            }
        }

        tx.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM kb_passages");
            List<Object[]> rows = new ArrayList<>(passages.size());
            for (int i = 0; i < passages.size(); i++) {
                Chunker.Passage p = passages.get(i).passage();
                rows.add(new Object[] {p.passageKey(), p.documentId(), p.text(), passages.get(i).provenance(),
                        vectorLiteral(vectors.get(i))});
            }
            jdbc.batchUpdate("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                    + "VALUES (?, ?, ?, ?::jsonb, ?::vector)", rows);
        });
        log.info("Knowledge base {} loaded: {} passages embedded with {}", rules.kbVersion(), passages.size(),
                rules.encoder());
        return new Result(true, passages.size(), rules.kbVersion());
    }

    /** Every registered document, chunked in register order, each passage with its provenance (C6 point 8). */
    List<Prepared> prepare() {
        Path kb = datasetsDir.resolve("knowledge-base");
        List<Map<String, String>> register = Csv.read(read(kb.resolve("documents.csv")));
        List<Prepared> prepared = new ArrayList<>();
        for (Map<String, String> document : register) {
            String documentId = document.get("document_id");
            String text = read(kb.resolve("documents").resolve(documentId + ".md"));
            if (text.indexOf('\r') >= 0) {
                throw new IllegalStateException(documentId + ".md contains carriage returns; knowledge-base files "
                        + "must be LF so chunking is deterministic (.gitattributes)");
            }
            for (Chunker.Passage passage : Chunker.chunkDocument(documentId, text, rules.chunkSize(),
                    rules.chunkOverlap())) {
                Map<String, Object> provenance = new LinkedHashMap<>();
                provenance.put("document_id", documentId);
                provenance.put("document_title", document.get("title"));
                provenance.put("category", document.get("category"));
                provenance.put("kind", document.get("kind"));
                provenance.put("sources", split(document.get("sources")));
                provenance.put("licence_ids", split(document.get("licence_ids")));
                provenance.put("date_taken", document.get("date_taken"));
                provenance.put("section", passage.section());
                provenance.put("chunk_index", passage.chunkIndex());
                provenance.put("word_count", passage.wordCount());
                provenance.put("kb_version", rules.kbVersion());
                prepared.add(new Prepared(passage, json.writeValueAsString(provenance)));
            }
        }
        return prepared;
    }

    private static List<String> split(String multiValue) {
        if (multiValue == null || multiValue.isBlank()) {
            return List.of();
        }
        return Arrays.stream(multiValue.split(";")).map(String::strip).filter(v -> !v.isEmpty()).toList();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }

    /** pgvector's text form, {@code [x1,x2,...]}; {@link Float#toString} round-trips each float4 exactly. */
    public static String vectorLiteral(float[] vector) {
        StringBuilder s = new StringBuilder(vector.length * 12).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                s.append(',');
            }
            s.append(vector[i]);
        }
        return s.append(']').toString();
    }
}
