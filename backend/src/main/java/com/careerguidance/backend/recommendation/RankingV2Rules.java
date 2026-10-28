package com.careerguidance.backend.recommendation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.careerguidance.backend.memory.Memory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The fused ranking's rules (Decision 94; v2 plan 6.12), read from {@code curation-rules.json}'s {@code recommender.v2} at start-up, so
 * that what is encoded, what the query reads and what rules out a career are written beside the sealed method's values rather than in
 * code. A missing or contradictory section stops the backend here.
 *
 * @param documentPrefix and {@code queryPrefix}: the encoder's task labels (option 2)
 * @param documentFields the parts of a career's text, in order (option 1)
 * @param queryKinds the kinds of kept memory item the query reads (option 3); never a constraint, a concern or a decision
 * @param queryMaxChars the longest the query may be
 * @param fusionK reciprocal rank fusion's constant (option 4)
 * @param rerankPool how many of a fused list the model may re-order (option 8)
 * @param ruledOutCue the words after which a kept decision's career title rules that career out (option 5)
 * @param constraintNotes what a kept constraint is checked against in a career's entry route (option 5)
 */
public record RankingV2Rules(String documentPrefix, String queryPrefix, List<String> documentFields, Set<Memory.Kind> queryKinds,
        int queryMaxChars, int fusionK, int rerankPool, Pattern ruledOutCue, List<ConstraintRule> constraintNotes) {

    /** The parts a career's text may be made of. */
    static final Set<String> FIELDS = Set.of("title", "description", "tasks", "required_skills", "knowledge", "activities", "tools",
            "related_fields", "settings", "route");

    /** One kind of constraint: words in the student's kept item, and the words in a route sentence that bear on it. */
    public record ConstraintRule(String id, Pattern constraint, Pattern route) {
    }

    public RankingV2Rules {
        documentFields = List.copyOf(documentFields);
        queryKinds = Set.copyOf(queryKinds);
        constraintNotes = List.copyOf(constraintNotes);
    }

    public static RankingV2Rules load(Path datasetsDir, JsonMapper json) {
        Path file = datasetsDir.resolve(RecommenderRules.RULES_FILE);
        JsonNode v2;
        try {
            v2 = json.readTree(Files.readString(file)).required("recommender").required("v2");
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        List<String> fields = new ArrayList<>();
        v2.required("document_fields").forEach(f -> fields.add(f.asString()));
        if (fields.isEmpty() || !fields.contains("title") || fields.stream().anyMatch(f -> !FIELDS.contains(f))) {
            throw new IllegalStateException(file + ": recommender.v2.document_fields must name the title and only " + FIELDS);
        }
        Set<Memory.Kind> kinds = EnumSet.noneOf(Memory.Kind.class);
        for (JsonNode k : v2.required("query_kinds")) {
            Memory.Kind kind = Memory.Kind.parse(k.asString())
                    .orElseThrow(() -> new IllegalStateException(file + ": recommender.v2.query_kinds names an unknown kind"));
            // Option 3: a constraint, a concern or a decision is a rule, never text, so the encoder never meets a negative.
            if (kind == Memory.Kind.CONSTRAINT || kind == Memory.Kind.CONCERN || kind == Memory.Kind.DECISION) {
                throw new IllegalStateException(file + ": recommender.v2.query_kinds may not read " + kind + " items (Decision 94)");
            }
            kinds.add(kind);
        }
        List<ConstraintRule> notes = new ArrayList<>();
        for (JsonNode rule : v2.required("constraint_notes")) {
            notes.add(new ConstraintRule(rule.required("id").asString(), compile(rule.required("constraint").asString(), true),
                    compile(rule.required("route").asString(), false)));
        }
        int maxChars = v2.required("query_max_chars").asInt();
        int k = v2.required("fusion_k").asInt();
        int pool = v2.required("rerank_pool").asInt();
        if (maxChars < 100 || k < 1 || pool < 1) {
            throw new IllegalStateException(file + ": recommender.v2's query_max_chars, fusion_k and rerank_pool must be positive");
        }
        return new RankingV2Rules(v2.required("document_prefix").asString(), v2.required("query_prefix").asString(), fields, kinds,
                maxChars, k, pool, compile(v2.required("ruled_out_cue").asString(), true), notes);
    }

    /** Python's regular expressions are Unicode-aware by default; so are these. The student's words are matched ignoring case. */
    private static Pattern compile(String regex, boolean ignoreCase) {
        return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS | (ignoreCase ? Pattern.CASE_INSENSITIVE : 0));
    }

    /** What is stored with a fused recommendation ({@code recommendations.ranking_config}). */
    String config(RecommenderRules sealed, boolean rerank) {
        return "{\"method\":\"fused-v2\",\"encoder\":\"" + sealed.encoder() + "\",\"document_fields\":" + quoted(documentFields)
                + ",\"document_prefix\":\"" + documentPrefix.strip() + "\",\"query_prefix\":\"" + queryPrefix.strip()
                + "\",\"signals\":[\"text\",\"interest\",\"interested\"],\"fusion_k\":" + fusionK + ",\"top_n\":" + sealed.topN()
                + ",\"max_per_unit_group\":" + sealed.maxPerUnitGroup() + ",\"rerank\":" + rerank + "}";
    }

    private static String quoted(List<String> values) {
        return "[" + String.join(",", values.stream().map(v -> "\"" + v + "\"").toList()) + "]";
    }
}
