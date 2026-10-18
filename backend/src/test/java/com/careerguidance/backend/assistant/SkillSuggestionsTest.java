package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.careerguidance.backend.knowledge.EmbeddingClient;

/** Item G1: a student's own words read as skills of the dataset, with a stand-in encoder so no model is involved. */
class SkillSuggestionsTest {

    private static final Map<String, float[]> VECTORS = Map.of(
            "programming", new float[] {1f, 0f},
            "mathematics", new float[] {0f, 1f},
            "coding", new float[] {0.95f, 0.1f},
            "origami", new float[] {-1f, -1f});

    private SkillSuggestions suggestions;
    private boolean encoderDown;

    @BeforeEach
    void suggestions() {
        EntityVocabulary vocabulary = mock(EntityVocabulary.class);
        when(vocabulary.current()).thenReturn(new EntityVocabulary.Snapshot(
                new EntityLinker(List.of(), List.of("Programming", "Mathematics")), Map.of()));
        EmbeddingClient encoder = texts -> {
            if (encoderDown) {
                throw new IllegalStateException("model server down");
            }
            return texts.stream().map(t -> VECTORS.getOrDefault(t.toLowerCase(), new float[] {0f, 0f})).toList();
        };
        suggestions = new SkillSuggestions(vocabulary, encoder, 0.70);
    }

    @Test
    void aSkillOfTheDatasetIsTakenAsItIsWhateverItsCapitals() {
        assertThat(suggestions.suggest("mathematics", List.of(), 8)).containsExactly("Mathematics");
    }

    @Test
    void aPhraseNearEnoughInMeaningIsOfferedAsTheSkillItIsNear() {
        assertThat(suggestions.suggest("coding", List.of(), 8)).containsExactly("Programming");
    }

    @Test
    void aLeadInLikeILikeOrGoodAtIsNotPartOfTheSkill() {
        assertThat(suggestions.suggest("I like coding, good at mathematics and I enjoy origami", List.of(), 8))
                .containsExactly("Programming", "Mathematics", "origami");
    }

    @Test
    void aPhraseNearNoSkillIsKeptAsTyped() {
        assertThat(suggestions.suggest("Origami", List.of(), 8)).containsExactly("Origami");
    }

    @Test
    void severalSkillsAreSplitAtCommasAndAndInTheOrderTyped() {
        assertThat(suggestions.suggest("coding, mathematics and origami", List.of(), 8))
                .containsExactly("Programming", "Mathematics", "origami");
    }

    @Test
    void aSkillTheProfileHasIsNotOfferedAgainAndTheRoomIsRespected() {
        assertThat(suggestions.suggest("coding, mathematics", List.of("programming"), 8)).containsExactly("Mathematics");
        assertThat(suggestions.suggest("coding, mathematics, origami", List.of(), 2)).containsExactly("Programming", "Mathematics");
        assertThat(suggestions.suggest("coding", List.of(), 0)).isEmpty();
    }

    @Test
    void aSentenceIsNotASkill() {
        assertThat(suggestions.suggest("I would really like to find out what I am good at", List.of(), 8)).isEmpty();
    }

    @Test
    void ifTheEncoderIsDownTheTypedWordsAreStillOffered() {
        encoderDown = true;

        assertThat(suggestions.suggest("coding, mathematics", List.of(), 8)).containsExactly("coding", "Mathematics");
    }
}
