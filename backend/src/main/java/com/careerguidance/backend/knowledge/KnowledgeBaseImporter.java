package com.careerguidance.backend.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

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

    public record Prepared(Chunker.Passage passage, String provenance) {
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
        List<float[]> vectors = embedAll(passages);
        tx.executeWithoutResult(status -> replaceAll(passages, vectors));
        log.info("Knowledge base {} loaded: {} passages embedded with {}", rules.kbVersion(), passages.size(),
                rules.encoder());
        return new Result(true, passages.size(), rules.kbVersion());
    }

    /** Every passage embedded, before any transaction opens, so a model failure part way leaves the table as it was. */
    private List<float[]> embedAll(List<Prepared> passages) {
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
        return vectors;
    }

    /** Replaces the table's contents. The caller owns the transaction. */
    private void replaceAll(List<Prepared> passages, List<float[]> vectors) {
        jdbc.update("DELETE FROM kb_passages");
        List<Object[]> rows = new ArrayList<>(passages.size());
        for (int i = 0; i < passages.size(); i++) {
            Chunker.Passage p = passages.get(i).passage();
            rows.add(new Object[] {p.passageKey(), p.documentId(), p.text(), passages.get(i).provenance(),
                    vectorLiteral(vectors.get(i))});
        }
        jdbc.batchUpdate("INSERT INTO kb_passages (passage_key, document_id, source_text, provenance, embedding) "
                + "VALUES (?, ?, ?, ?::jsonb, ?::vector)", rows);
    }

    /** Every registered document, chunked in register order, each passage with its provenance (C6 point 8). */
    List<Prepared> prepare() {
        Path kb = datasetsDir.resolve("knowledge-base");
        return chunkAll(kb, Csv.read(read(kb.resolve("documents.csv"))), rules);
    }

    private List<Prepared> chunkAll(Path kb, List<Map<String, String>> register, RetrievalRules rules) {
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

    // ===== FR-08 as one half of the administrator's import (Decision 56, R5) =====================================

    /** One finding about the knowledge-base half of a copy: the record (a document or a file), the field, what is wrong. */
    public record Problem(String record, String field, String message) {
    }

    /**
     * What importing the knowledge base of a copy would do. {@code changed} is false when the copy's passages (text and
     * provenance, version included) are exactly what is loaded. {@code vectors} stays null until {@link #embed}, which
     * only an import that will be applied needs.
     */
    public record Plan(String versionBefore, String versionAfter, boolean changed, List<String> documentsAdded,
            List<String> documentsRemoved, List<String> documentsChanged, List<Problem> errors, List<Prepared> prepared,
            List<float[]> vectors) {

        Plan withVectors(List<float[]> embedded) {
            return new Plan(versionBefore, versionAfter, changed, documentsAdded, documentsRemoved, documentsChanged,
                    errors, prepared, embedded);
        }
    }

    private record Stored(String documentId, String text, JsonNode provenance) {
    }

    /** The version every loaded passage carries, or null when none is loaded (or, which an import never makes, several). */
    public String loadedVersion() {
        List<String> versions = jdbc.queryForList("SELECT DISTINCT provenance->>'kb_version' FROM kb_passages",
                String.class);
        return versions.size() == 1 ? versions.get(0) : null;
    }

    public int loadedDocuments() {
        Integer n = jdbc.queryForObject("SELECT count(DISTINCT document_id) FROM kb_passages", Integer.class);
        return n == null ? 0 : n;
    }

    public int loadedPassages() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM kb_passages", Integer.class);
        return n == null ? 0 : n;
    }

    /**
     * Checks the copy in {@code copyDir} and compares it with what is loaded, writing and embedding nothing. The checks
     * are the structural ones a deployed copy can support (Part 2, rule 4): the register and provenance files have their
     * columns, every document id fits the rule file's pattern and appears once, every registered document has its file
     * and every file is registered, files are LF, every document that is not generated has provenance rows and no
     * provenance row names an unregistered document. The content checks of {@code tools/validate_kb.py} (fidelity to
     * the dated source copies, verbatim quotations, re-rendering) need research records that never ship, and stay in curation.
     */
    public Plan plan(Path copyDir) {
        List<Problem> errors = new ArrayList<>();
        RetrievalRules copy = RetrievalRules.load(copyDir, json);
        if (!copy.encoder().equals(rules.encoder()) || copy.dimensions() != rules.dimensions()) {
            errors.add(new Problem(RetrievalRules.RULES_FILE, "evaluation.encoder", "the copy names " + copy.encoder()
                    + " (" + copy.dimensions() + " dimensions) but this backend was started with " + rules.encoder()
                    + " (" + rules.dimensions() + "); a changed encoder needs a decision, a repeated sealed evaluation "
                    + "and a restart, not an import"));
        }
        Path kb = copyDir.resolve("knowledge-base");
        List<Map<String, String>> register = structure(copyDir, kb, errors);
        String versionBefore = loadedVersion();
        if (!errors.isEmpty()) {
            return new Plan(versionBefore, versionBefore, false, List.of(), List.of(), List.of(), errors, List.of(), null);
        }

        List<Prepared> prepared = chunkAll(kb, register, copy);
        Map<String, Stored> stored = new LinkedHashMap<>();
        jdbc.query("SELECT passage_key, document_id, source_text, provenance::text FROM kb_passages", rs -> {
            stored.put(rs.getString(1), new Stored(rs.getString(2), rs.getString(3), json.readTree(rs.getString(4))));
        });
        Map<String, Stored> incoming = new LinkedHashMap<>();
        for (Prepared p : prepared) {
            incoming.put(p.passage().passageKey(),
                    new Stored(p.passage().documentId(), p.passage().text(), json.readTree(p.provenance())));
        }

        boolean identical = stored.keySet().equals(incoming.keySet()) && incoming.entrySet().stream()
                .allMatch(e -> stored.get(e.getKey()).text().equals(e.getValue().text())
                        && stored.get(e.getKey()).provenance().equals(e.getValue().provenance()));
        if (!identical && !stored.isEmpty() && copy.kbVersion().equals(versionBefore)) {
            errors.add(new Problem(RetrievalRules.RULES_FILE, "knowledge_base.kb_version", "the content changed but the "
                    + "version did not: give the copy a new kb_version, so a stored answer's grounding names one "
                    + "knowledge base"));
        }

        Set<String> storedDocuments = stored.values().stream().map(Stored::documentId)
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        Set<String> copyDocuments = incoming.values().stream().map(Stored::documentId)
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        List<String> added = copyDocuments.stream().filter(d -> !storedDocuments.contains(d)).toList();
        List<String> removed = storedDocuments.stream().filter(d -> !copyDocuments.contains(d)).toList();
        List<String> changedDocuments = copyDocuments.stream().filter(storedDocuments::contains)
                .filter(d -> !passagesOf(d, stored).equals(passagesOf(d, incoming))).toList();
        return new Plan(versionBefore, identical ? versionBefore : copy.kbVersion(), !identical, added, removed,
                changedDocuments, errors, prepared, null);
    }

    /** A document's passages as compared between versions: identifier, text and provenance without the version itself. */
    private static Map<String, Object> passagesOf(String documentId, Map<String, Stored> passages) {
        Map<String, Object> mine = new LinkedHashMap<>();
        passages.entrySet().stream().filter(e -> e.getValue().documentId().equals(documentId)).forEach(e -> {
            JsonNode provenance = e.getValue().provenance().deepCopy();
            ((ObjectNode) provenance).remove("kb_version");
            mine.put(e.getKey(), List.of(e.getValue().text(), provenance));
        });
        return mine;
    }

    /** The register's rows, or what could be read; every structural problem goes into {@code errors}. */
    private List<Map<String, String>> structure(Path copyDir, Path kb, List<Problem> errors) {
        JsonNode kbRules;
        try {
            kbRules = json.readTree(read(copyDir.resolve(RetrievalRules.RULES_FILE))).required("knowledge_base");
        } catch (RuntimeException e) {
            errors.add(new Problem(RetrievalRules.RULES_FILE, "knowledge_base", "the rule file has no knowledge_base section"));
            return List.of();
        }
        Pattern idPattern = Pattern.compile(kbRules.required("document_id_pattern").asString());
        List<String> registerColumns = strings(kbRules.required("register_columns"));
        List<String> provenanceColumns = strings(kbRules.required("provenance_columns"));
        // Decision 69(e): when the rule file lists the allowed origins, every row carries one of them. Which one is right for a
        // document follows from its sources, which the curation validator checks; a deployed copy only checks the value.
        List<String> origins = kbRules.has("origins") ? strings(kbRules.get("origins")) : List.of();

        Path registerFile = kb.resolve("documents.csv");
        Path provenanceFile = kb.resolve("kb-provenance.csv");
        Path documents = kb.resolve("documents");
        for (Path required : List.of(registerFile, provenanceFile)) {
            if (!Files.exists(required)) {
                errors.add(new Problem("knowledge-base/" + required.getFileName(), "", "missing file"));
            }
        }
        if (!Files.exists(registerFile) || !Files.exists(provenanceFile)) {
            return List.of();
        }
        List<Map<String, String>> register;
        List<Map<String, String>> provenance;
        try {
            register = readTable(registerFile, registerColumns, errors);
            provenance = readTable(provenanceFile, provenanceColumns, errors);
        } catch (IllegalArgumentException e) {
            errors.add(new Problem("knowledge-base", "", "a register file cannot be read as CSV: " + e.getMessage()));
            return List.of();
        }
        if (register == null || provenance == null) {
            return List.of();
        }

        Set<String> registered = new LinkedHashSet<>();
        Set<String> withProvenance = new LinkedHashSet<>();
        provenance.forEach(row -> withProvenance.add(row.get("document_id")));
        for (Map<String, String> document : register) {
            String id = document.get("document_id");
            if (!idPattern.matcher(id).matches()) {
                errors.add(new Problem(id, "document_id", "does not match " + idPattern.pattern()));
            }
            if (!registered.add(id)) {
                errors.add(new Problem(id, "document_id", "is registered more than once"));
            }
            if (!origins.isEmpty() && !origins.contains(document.get("origin"))) {
                errors.add(new Problem(id, "origin", "is " + document.get("origin") + " but must be one of " + origins));
            }
            Path file = documents.resolve(id + ".md");
            if (!Files.isRegularFile(file)) {
                errors.add(new Problem(id, "file", "is registered but has no file " + id + ".md"));
            } else if (read(file).indexOf('\r') >= 0) {
                errors.add(new Problem(id, "file", "contains carriage returns; knowledge-base files must be LF so "
                        + "chunking is deterministic"));
            }
            // A generated document (a career profile, a sector or field extract) inherits its provenance: from the
            // careers file by record and field, or from a verbatim extract proven by re-rendering. validate_kb.py
            // skips it for the same reason. Every other document needs rows of its own.
            if (!"generated".equals(document.get("kind")) && !withProvenance.contains(id)) {
                errors.add(new Problem(id, "provenance", "has no provenance rows in kb-provenance.csv"));
            }
        }
        if (Files.isDirectory(documents)) {
            try (Stream<Path> files = Files.list(documents)) {
                files.map(f -> f.getFileName().toString()).filter(name -> name.endsWith(".md")).sorted()
                        .filter(name -> !registered.contains(name.substring(0, name.length() - 3)))
                        .forEach(name -> errors.add(new Problem(name, "register", "is a file that no register row names")));
            } catch (IOException e) {
                throw new UncheckedIOException("cannot list " + documents, e);
            }
        }
        for (String id : withProvenance) {
            if (!registered.contains(id)) {
                errors.add(new Problem(id, "provenance", "provenance rows name a document that is not registered"));
            }
        }
        return register;
    }

    /** A CSV file's rows, or null (with the reason in {@code errors}) when its header is not the rule file's. */
    private List<Map<String, String>> readTable(Path file, List<String> columns, List<Problem> errors) {
        String content = read(file);
        List<String> header = Csv.records(content).get(0);
        if (!header.equals(columns)) {
            errors.add(new Problem("knowledge-base/" + file.getFileName(), "header", "expected " + String.join(",", columns)
                    + "; found " + String.join(",", header)));
            return null;
        }
        return Csv.read(content);
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asString()));
        return List.copyOf(values);
    }

    /**
     * Computes the vectors an applied import needs: every passage of the copy, 16 to a request, before any transaction
     * opens. A plan that changes nothing, or that has errors, is returned as it is. Throws
     * {@link ModelUnavailableException} when the encoder cannot answer.
     */
    public Plan embed(Plan plan) {
        if (!plan.errors().isEmpty() || !plan.changed()) {
            return plan;
        }
        return plan.withVectors(embedAll(plan.prepared()));
    }

    /** Replaces the passages with an embedded plan's. The caller owns the transaction; nothing happens for an unchanged plan. */
    public void apply(Plan plan) {
        if (!plan.errors().isEmpty() || !plan.changed()) {
            return;
        }
        if (plan.vectors() == null) {
            throw new IllegalStateException("the plan was not embedded");
        }
        replaceAll(plan.prepared(), plan.vectors());
        log.info("Knowledge base {} loaded: {} passages embedded with {}", plan.versionAfter(), plan.prepared().size(),
                rules.encoder());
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
