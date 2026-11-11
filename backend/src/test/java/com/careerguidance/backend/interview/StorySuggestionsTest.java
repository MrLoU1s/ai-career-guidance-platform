package com.careerguidance.backend.interview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.EmbeddingClient;

/**
 * Sprint 8E.9 (Decision 138; sprint-8e-specification.md, "Stories", rules 3 and 4): a practice session suggests at most its three
 * strongest stories, and none that says the same as one the student already has, compared with the local encoder (stubbed here: no
 * test depends on a running Ollama), or by its words when the encoder is not answering.
 */
class StorySuggestionsTest {

    private static final String CHART = "When two teams disagreed on which routes to cut, I showed both the same chart and we agreed.";
    private static final String CHART_AGAIN = "I showed two teams one chart of empty seats when they disagreed about routes, and they agreed.";
    private static final String PARSER = "When the bank changed its statement layout, I rewrote the parser over a weekend.";
    private static final String DEBATE = "As debate chair I moved sessions to Thursdays and attendance went from 12 to about 30.";
    private static final String GIT = "I taught two first-years to use Git so that our group could stop emailing files.";
    private static final String SEATS = "I asked the librarian for seat counts instead of guessing, which changed what we built.";

    /** Each story on its own axis, except the two that tell the same thing, which share one. */
    private static final Map<String, Integer> AXIS = Map.of(CHART, 0, CHART_AGAIN, 0, PARSER, 1, DEBATE, 2, GIT, 3, SEATS, 4);
    private static final EmbeddingClient ENCODER = texts -> texts.stream().map(text -> {
        float[] vector = new float[8];
        vector[AXIS.getOrDefault(text, 7)] = 1f;
        return vector;
    }).toList();

    @Test
    void fiveStoriesGiveTheFirstThreeInTheOrderTheModelGaveThem() {
        assertThat(StorySuggestions.choose(List.of(CHART, PARSER, DEBATE, GIT, SEATS), List.of(), ENCODER, StorySuggestions.SAME))
                .containsExactly(CHART, PARSER, DEBATE);
    }

    @Test
    void aStoryThatSaysTheSameAsOneTheStudentHasIsNotOfferedAndTheNextStrongestTakesItsPlace() {
        assertThat(StorySuggestions.choose(List.of(CHART_AGAIN, PARSER, DEBATE, GIT), List.of(CHART), ENCODER, StorySuggestions.SAME))
                .containsExactly(PARSER, DEBATE, GIT);
        // nor is the same story offered twice in one session
        assertThat(StorySuggestions.choose(List.of(CHART, CHART_AGAIN, PARSER), List.of(), ENCODER, StorySuggestions.SAME))
                .containsExactly(CHART, PARSER);
    }

    @Test
    void withoutTheEncoderOnlyAStoryThatReadsTheSameIsDropped() {
        EmbeddingClient down = texts -> {
            throw new IllegalStateException("the encoder is not answering");
        };
        assertThat(StorySuggestions.choose(List.of("  when the BANK changed its statement layout, i rewrote the parser over a weekend ",
                CHART_AGAIN, DEBATE), List.of(PARSER, CHART), down, StorySuggestions.SAME)).containsExactly(CHART_AGAIN, DEBATE);
        assertThat(StorySuggestions.choose(List.of(CHART, PARSER), List.of(), null, StorySuggestions.SAME)).containsExactly(CHART, PARSER);
        assertThat(StorySuggestions.choose(List.of(), List.of(CHART), ENCODER, StorySuggestions.SAME)).isEmpty();
    }
}
