package com.careerguidance.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.RetrievalService.RetrievedPassage;

/** The threshold boundary, on exact doubles: a passage at the threshold clears it, the next value below does not. */
class RetrievalThresholdTest {

    private static final double THRESHOLD = 0.60;

    private static RetrievedPassage passage(int rank, double similarity) {
        return new RetrievedPassage("d#s#" + rank, "d", "Title", "text", rank, similarity);
    }

    @Test
    void aPassageExactlyAtTheThresholdClearsIt() {
        assertThat(RetrievalService.clearingThreshold(List.of(passage(1, 0.60)), THRESHOLD)).hasSize(1);
    }

    @Test
    void aPassageJustBelowTheThresholdDoesNot() {
        assertThat(RetrievalService.clearingThreshold(List.of(passage(1, Math.nextDown(0.60))), THRESHOLD)).isEmpty();
    }

    @Test
    void passagesBelowTheThresholdAreDroppedAndTheRestKeepTheirRanks() {
        List<RetrievedPassage> kept = RetrievalService.clearingThreshold(
                List.of(passage(1, 0.81), passage(2, 0.66), passage(3, 0.59), passage(4, 0.41)), THRESHOLD);

        assertThat(kept).extracting(RetrievedPassage::rank).containsExactly(1, 2);
    }

    @Test
    void whenNothingClearsItTheQuestionIsNotCovered() {
        List<RetrievedPassage> kept = RetrievalService.clearingThreshold(List.of(passage(1, 0.57), passage(2, 0.52)),
                THRESHOLD);

        assertThat(new RetrievalService.Retrieval(kept, "0.3.3").covered()).isFalse();
    }
}
