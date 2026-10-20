package com.careerguidance.backend.recommendation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.knowledge.RetrievalRules;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The frozen ranking configuration, read from {@code curation-rules.json} (Decision 56, R1(c)); copied there from
 * the sealed {@code tools/eval_recommender.py}. It changes only through a new decision and a repeated sealed
 * evaluation (C7 point 9), never here.
 *
 * @param encoder and {@code dimensions}: {@code evaluation.encoder}, the same encoder retrieval uses
 * @param topN {@code recommender.top_n}
 * @param encodedFields {@code recommender.encoded_fields}, in the order they are joined
 * @param profileFields {@code recommender.profile_fields}, in the order they are joined
 * @param rankingConfig what is stored with each recommendation ({@code recommendations.ranking_config}, G-a point 3)
 * @param skillSeparator {@code careers.multi_value_separator}: how a career's skill list is split for display
 * @param poolSize and {@code maxPerUnitGroup}: {@code recommender.diversity} (Decision 78): ask for this many and keep at most
 *        this many of one unit group in a list; 0 for the cap means off
 */
public record RecommenderRules(String encoder, int dimensions, int topN, List<String> encodedFields,
        List<String> profileFields, String rankingConfig, String skillSeparator, int poolSize, int maxPerUnitGroup) {

    static final String RULES_FILE = "curation-rules.json";

    public static RecommenderRules load(Path datasetsDir, RetrievalRules retrieval, JsonMapper json) {
        Path file = datasetsDir.resolve(RULES_FILE);
        JsonNode recommender;
        String separator;
        try {
            JsonNode root = json.readTree(Files.readString(file));
            recommender = root.required("recommender");
            separator = root.required("careers").required("multi_value_separator").asString();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.datasets.dir (APP_DATASETS_DIR)", e);
        }
        // Decision 46(a): constraints are never encoded. A rule file that says otherwise is refused, not obeyed.
        if (recommender.required("encode_personal_constraints").asBoolean(true)) {
            throw new IllegalStateException(RULES_FILE + ": recommender.encode_personal_constraints must be false "
                    + "(Decision 46)");
        }
        int topN = recommender.required("top_n").asInt();
        List<String> encoded = strings(recommender.required("encoded_fields"));
        List<String> profile = strings(recommender.required("profile_fields"));
        if (topN < 1 || encoded.isEmpty() || profile.isEmpty()) {
            throw new IllegalStateException(RULES_FILE + ": recommender.top_n, encoded_fields and profile_fields "
                    + "must be set");
        }
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("encoder", retrieval.encoder());
        config.put("encoded_fields", encoded);
        config.put("profile_fields", profile);
        config.put("top_n", topN);
        config.put("encode_personal_constraints", false);
        config.put("similarity", "cosine");
        config.put("ties", "career_id ascending");
        JsonNode diversity = recommender.path("diversity");
        int cap = diversity.path("max_per_unit_group").asInt(0);
        int pool = Math.max(topN, diversity.path("pool").asInt(topN));
        if (cap > 0) {
            Map<String, Object> diversityConfig = new LinkedHashMap<>();
            diversityConfig.put("pool", pool);
            diversityConfig.put("max_per_unit_group", cap);
            config.put("diversity", diversityConfig);
        }
        return new RecommenderRules(retrieval.encoder(), retrieval.dimensions(), topN, encoded, profile,
                json.writeValueAsString(config), separator, cap > 0 ? pool : topN, cap);
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asString()));
        return List.copyOf(values);
    }
}
