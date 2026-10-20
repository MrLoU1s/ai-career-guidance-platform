package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Decision 48(f): every source that asks for credit and is used anywhere in the knowledge base, from sources.csv. */
class SourceCreditsTest {

    @Test
    void theRealKnowledgeBaseCreditsItsTenAttributionSourcesIncludingThoseReachedThroughTheProfiles() {
        List<SourceCredits.Credit> credits = SourceCredits.load(Path.of("../datasets")).all();

        assertThat(credits).extracting(SourceCredits.Credit::sourceId).containsExactlyInAnyOrder(
                "NCS-CV", "NCS-INTERVIEW", "NCS-STAR", "NCS-TOP10", "YOUNG2019", "ILO-HANDBOOK-2024", "KESIC",
                "KESCO2022", "ONET31", "CENTENNIAL-EXPLORE");
        assertThat(credits).filteredOn(c -> c.sourceId().equals("ONET31")).singleElement()
                .satisfies(c -> assertThat(c.attribution()).contains("Louis Muiyuro Karanja has modified"));
        assertThat(credits).filteredOn(c -> c.sourceId().equals("ILO-HANDBOOK-2024")).singleElement()
                .satisfies(c -> assertThat(c.attribution()).contains("This is an adaptation of an original work"));
        // Public domain, so no credit is required: KNQF is used but not listed.
        assertThat(credits).extracting(SourceCredits.Credit::sourceId).doesNotContain("KNQF-REGS-2025");
    }

    @Test
    void anUnfinishedCreditStopsStartup() {
        List<Map<String, String>> sources = List.of(Map.of("source_id", "X", "name", "X", "attribution_required", "true",
                "attribution_text", "[Your name or company] has modified all or some of this information."));

        assertThatThrownBy(() -> SourceCredits.build(Set.of("X"), sources)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder");
    }

    @Test
    void aRequiredCreditWithNoTextStopsStartup() {
        List<Map<String, String>> sources = List.of(
                Map.of("source_id", "X", "name", "X", "attribution_required", "true", "attribution_text", ""));

        assertThatThrownBy(() -> SourceCredits.build(Set.of("X"), sources)).isInstanceOf(IllegalStateException.class);
    }
}
