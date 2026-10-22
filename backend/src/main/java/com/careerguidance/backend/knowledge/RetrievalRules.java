package com.careerguidance.backend.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The frozen retrieval configuration, read from {@code curation-rules.json} rather than copied into
 * {@code application.yml} (Decision 28, C5 point 4: one rule file, never two copies). The values were
 * fixed by measurement on the selection query set (task 5.1.b) and change only through a new decision
 * and a repeated sealed evaluation (C7 point 9), never here.
 *
 * @param kbVersion {@code knowledge_base.kb_version}; bumped whenever the documents or this configuration
 *        change, so it also tells the importer whether the stored passages are current
 * @param encoder {@code evaluation.encoder.name}
 * @param dimensions {@code evaluation.encoder.dimensions}
 * @param chunkSize {@code evaluation.chunking.chunk_size}, in words
 * @param chunkOverlap {@code evaluation.chunking.chunk_overlap}, in words
 * @param k {@code evaluation.retrieval_k}
 * @param similarityThreshold {@code evaluation.similarity_threshold.value}, cosine similarity
 * @param platformGuide {@code knowledge_base.platform_guide}: when the guide's passages may join a retrieval (Decision 85); null
 *        when the rule file has none, and then every passage is ranked together
 */
public record RetrievalRules(String kbVersion, String encoder, int dimensions, int chunkSize, int chunkOverlap, int k,
        double similarityThreshold, PlatformGuide platformGuide) {

    /**
     * @param category the knowledge-base category of the platform guide
     * @param margin how much its best passage must beat the best passage of every other document by, in cosine similarity
     */
    public record PlatformGuide(String category, double margin) {
    }

    static final String RULES_FILE = "curation-rules.json";

    public static RetrievalRules load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(RULES_FILE);
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        JsonNode evaluation = root.required("evaluation");
        JsonNode chunking = evaluation.required("chunking");
        if (!"words".equals(chunking.required("unit").asString())) {
            throw new IllegalStateException(RULES_FILE + ": chunking unit is not words; the chunker counts words");
        }
        JsonNode threshold = evaluation.required("similarity_threshold");
        if (!"cosine".equals(threshold.required("metric").asString())) {
            throw new IllegalStateException(RULES_FILE + ": the similarity threshold is not cosine; retrieval is");
        }
        return new RetrievalRules(
                root.required("knowledge_base").required("kb_version").asString(),
                evaluation.required("encoder").required("name").asString(),
                evaluation.required("encoder").required("dimensions").asInt(),
                chunking.required("chunk_size").asInt(),
                chunking.required("chunk_overlap").asInt(),
                evaluation.required("retrieval_k").asInt(),
                threshold.required("value").asDouble(),
                platformGuide(root.required("knowledge_base").get("platform_guide")));
    }

    private static PlatformGuide platformGuide(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        return new PlatformGuide(node.required("category").asString(), node.required("margin").asDouble());
    }
}
