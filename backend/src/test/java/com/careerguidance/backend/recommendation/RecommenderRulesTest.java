package com.careerguidance.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.careerguidance.backend.knowledge.RetrievalRules;

import tools.jackson.databind.json.JsonMapper;

/** The frozen ranking configuration is read from the rule file, never typed here (Decision 56, R1(c)). */
class RecommenderRulesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path REAL = Path.of("../datasets");

    @Test
    void theRuleFileHoldsTheSealedConfiguration() {
        RecommenderRules rules = RecommenderRules.load(REAL, RetrievalRules.load(REAL, JSON), JSON);

        // The values tools/eval_recommender.py was sealed with (TOP_N, career_text, profile_text).
        assertThat(rules.topN()).isEqualTo(5);
        assertThat(rules.encoder()).isEqualTo("nomic-embed-text");
        assertThat(rules.dimensions()).isEqualTo(768);
        assertThat(rules.encodedFields()).containsExactly("title", "description", "required_skills", "related_fields");
        assertThat(rules.profileFields()).containsExactly("programme", "courses", "declared_skills", "interests");
        assertThat(rules.rankingConfig()).isEqualTo("{\"encoder\":\"nomic-embed-text\",\"encoded_fields\":[\"title\","
                + "\"description\",\"required_skills\",\"related_fields\"],\"profile_fields\":[\"programme\",\"courses\","
                + "\"declared_skills\",\"interests\"],\"top_n\":5,\"encode_personal_constraints\":false,"
                + "\"similarity\":\"cosine\",\"ties\":\"career_id ascending\","
                + "\"diversity\":{\"pool\":25,\"max_per_unit_group\":2}}");
        assertThat(rules.poolSize()).isEqualTo(25);
        assertThat(rules.maxPerUnitGroup()).isEqualTo(2);
    }

    @Test
    void aRuleFileThatEncodesConstraintsIsRefused(@TempDir Path temp) throws IOException {
        String text = Files.readString(REAL.resolve("curation-rules.json"));
        String flipped = text.replace("\"encode_personal_constraints\": false", "\"encode_personal_constraints\": true");
        assertThat(flipped).isNotEqualTo(text);
        Files.writeString(temp.resolve("curation-rules.json"), flipped);

        assertThatThrownBy(() -> RecommenderRules.load(temp, RetrievalRules.load(REAL, JSON), JSON))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Decision 46");
    }
}
