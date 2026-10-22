package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/**
 * Decision 85: when the platform guide's passages join a retrieval. The look of 2026-10-22 found them taking places from the CV
 * guidance for "How do I write a CV summary?" (the guide's CV Review section, 0.715 against the CV document's 0.717), and from
 * five questions of the sealed evaluation sets.
 */
class PlatformGuideRetrievalTest {

    private static RetrievedPassage p(String key, double similarity) {
        return new RetrievedPassage(key, key.startsWith("guide") ? "platform-guide" : "doc", "Title", "text", 0, similarity);
    }

    @Test
    void aGuidePassageThatLeadsByLessThanTheMarginIsLeftOutAndTheOthersStandAsTheyRanked() {
        List<RetrievedPassage> others = List.of(p("cv-content", 0.717), p("cv-tailoring", 0.706));
        List<RetrievedPassage> guide = List.of(p("guide-cv-review", 0.715), p("guide-what-a-review-gives", 0.651));

        assertThat(RetrievalService.withPlatformGuide(others, guide, 0.04, 5)).isSameAs(others);
        // nearest of all, but not by the margin ("How long should a CV be?": 0.737 against 0.711)
        assertThat(RetrievalService.withPlatformGuide(List.of(p("cv-content", 0.711)), List.of(p("guide-cv-review", 0.737)), 0.04, 5))
                .extracting(RetrievedPassage::passageKey).containsExactly("cv-content");
    }

    @Test
    void aGuidePassageThatLeadsByTheMarginJoinsAndTheTwoListsAreRankedTogetherToK() {
        List<RetrievedPassage> others = List.of(p("cv-content", 0.648), p("cv-presentation", 0.633), p("cv-tailoring", 0.629));
        List<RetrievedPassage> guide = List.of(p("guide-cv-review", 0.829), p("guide-what-a-review-gives", 0.725));

        assertThat(RetrievalService.withPlatformGuide(others, guide, 0.04, 4))
                .extracting(RetrievedPassage::passageKey, RetrievedPassage::rank)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("guide-cv-review", 1),
                        org.assertj.core.groups.Tuple.tuple("guide-what-a-review-gives", 2), org.assertj.core.groups.Tuple.tuple("cv-content", 3),
                        org.assertj.core.groups.Tuple.tuple("cv-presentation", 4));
    }

    @Test
    void withNoGuidePassagesTheOthersStandAndWithNoOthersTheGuideStands() {
        List<RetrievedPassage> others = List.of(p("a", 0.7));
        assertThat(RetrievalService.withPlatformGuide(others, List.of(), 0.04, 5)).isSameAs(others);
        assertThat(RetrievalService.withPlatformGuide(List.of(), List.of(p("guide-a", 0.7)), 0.04, 5))
                .extracting(RetrievedPassage::passageKey).containsExactly("guide-a");
    }

    @Test
    void theRealRuleFileCarriesTheRule() {
        RetrievalRules rules = RetrievalRules.load(java.nio.file.Path.of("../datasets"), tools.jackson.databind.json.JsonMapper.builder().build());

        assertThat(rules.platformGuide()).isEqualTo(new RetrievalRules.PlatformGuide("platform-guide", 0.04));
    }
}
