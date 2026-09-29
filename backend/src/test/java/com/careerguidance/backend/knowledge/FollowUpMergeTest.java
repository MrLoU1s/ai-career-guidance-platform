package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/** Decision 48(e): two searches merged, each passage at its higher similarity, re-ranked 1..k. */
class FollowUpMergeTest {

    private static RetrievedPassage p(String key, int rank, double similarity) {
        return new RetrievedPassage(key, key.split("#")[0], "Title", "text", rank, similarity);
    }

    @Test
    void eachPassageKeepsItsHigherScoreAndTheTopKAreReRanked() {
        List<RetrievedPassage> alone = List.of(p("interview#a#0", 1, 0.81), p("shared#s#0", 2, 0.55), p("cv#x#0", 3, 0.50));
        List<RetrievedPassage> joined = List.of(p("actuary#r#0", 1, 0.77), p("shared#s#0", 2, 0.74), p("actuary#d#0", 3, 0.62));

        List<RetrievedPassage> merged = RetrievalService.merge(alone, joined, 3);

        assertThat(merged).extracting(RetrievedPassage::passageKey)
                .containsExactly("interview#a#0", "actuary#r#0", "shared#s#0");
        assertThat(merged).extracting(RetrievedPassage::rank).containsExactly(1, 2, 3);
        assertThat(merged.get(2).similarity()).isEqualTo(0.74);
    }

    @Test
    void theJoinedSearchTextPutsThePreviousQuestionFirst() {
        assertThat(RetrievalService.joined(" What does an actuary do? ", "What should I study to become one? "))
                .isEqualTo("What does an actuary do? What should I study to become one?");
    }
}
