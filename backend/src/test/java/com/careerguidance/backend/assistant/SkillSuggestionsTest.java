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
            "origami", new float[] {-1f, -1f},
            "science", new float[] {0.6f, 0.8f},
            "biology", new float[] {0.6f, 0.8f});

    private SkillSuggestions suggestions;
    private boolean encoderDown;

    @BeforeEach
    void suggestions() {
        EntityVocabulary vocabulary = mock(EntityVocabulary.class);
        when(vocabulary.current()).thenReturn(new EntityVocabulary.Snapshot(
                new EntityLinker(List.of(), List.of("Programming", "Mathematics", "Science")), Map.of()));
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

    // --- W3 (2026-10-20): the wildlife conversation, with the students' exact words ----------------------------------

    private static final String WILDLIFE_ENJOY = "I like spending my time learning about wildlife";
    private static final String WILDLIFE_CONFIDENT = "Biology, I can build software projects well.";
    private static final String WILDLIFE_EXPECT = "I would want a career to help me explore my interests, field study and office work. "
            + "I am interested in wildlife, I want to explore biomes and collect data, analyse them to get meaningful insights.";

    @Test
    void theLeadInAndTheFillerAreStrippedBeforeTheWordsAreCounted() {
        assertThat(SkillSuggestions.interestPhrases(WILDLIFE_ENJOY, 40)).containsExactly("wildlife");
        assertThat(SkillSuggestions.interestPhrases("I enjoy reading about space", 40)).containsExactly("space");
        assertThat(SkillSuggestions.interestPhrases("I love studying history and spending time with animals", 40))
                .containsExactly("history", "animals");
    }

    @Test
    void aLongRichAnswerGivesItsTopicsNotNothing() {
        assertThat(SkillSuggestions.interestPhrases(WILDLIFE_EXPECT, 40))
                .containsExactly("field study", "office work", "wildlife", "biomes", "collect data");
    }

    @Test
    void theSecondHalfOfBiologyICanBuildSoftwareProjectsWellIsNotDropped() {
        assertThat(suggestions.suggest(WILDLIFE_CONFIDENT, List.of(), 8)).containsExactly("Science", "build software projects");
    }

    @Test
    void aLongPhraseKeepsItsHeadUpToTheFirstPrepositionOrClauseAndAnythingElseStaysASentence() {
        assertThat(SkillSuggestions.interestPhrases("watching documentaries about animals in Africa", 40))
                .containsExactly("watching documentaries");
        assertThat(suggestions.suggest("I am good at writing reports to meet deadlines", List.of(), 8)).containsExactly("writing reports");
        assertThat(SkillSuggestions.interestPhrases("analyse them to get meaningful insights", 40)).isEmpty();
        assertThat(SkillSuggestions.interestPhrases("I want to find out what I am good at", 40)).isEmpty();
    }

    @Test
    void aPieceThatSaysWhatTheStudentDoesNotWantOrCannotDoIsNeverAnInterestOrASkill() {
        assertThat(SkillSuggestions.interestPhrases("I like drawing, I don't want to do accounting and I hate sales", 40))
                .containsExactly("drawing");
        assertThat(SkillSuggestions.interestPhrases("football, I do not like crowds; I would avoid office work", 40))
                .containsExactly("football");
        assertThat(suggestions.suggest("coding, I can't do maths", List.of(), 8)).containsExactly("Programming");
    }

    @Test
    void aWordWithNothingLeftButAPronounOrAGenericNounIsNotOffered() {
        assertThat(SkillSuggestions.interestPhrases("I want to explore my interests, things and stuff", 40)).isEmpty();
    }

    @Test
    void aLoneVerbLeftByACutIsNotAnInterestButTheClauseIsCutBeforeThePreposition() {
        // the experiment personas (Decision 71): "working" and "caring" are what a cut at "on" / "for" left of a whole thought
        assertThat(SkillSuggestions.interestPhrases("I love working on my family's farm", 40)).isEmpty();
        assertThat(SkillSuggestions.interestPhrases("I like caring for people when they are sick", 40)).containsExactly("caring for people");
        assertThat(SkillSuggestions.interestPhrases("learning how to improve soil and irrigation", 40)).containsExactly("improve soil", "irrigation");
    }

    @Test
    void whatTheStudentWantsFromACareerIsNotAnInterest() {
        assertThat(SkillSuggestions.interestPhrases("A career where I travel and meet people, a well paid career, have a stable job", 40))
                .containsExactly("meet people");
        assertThat(SkillSuggestions.interestPhrases("noticing how the parks are laid out, to be creative", 40)).isEmpty();
    }

    @Test
    void theTypedPhraseCanBeKeptBesideItsNearestSkillSoNothingTheStudentSaidIsReplaced() {
        assertThat(suggestions.candidates(WILDLIFE_CONFIDENT, List.of(), true))
                .containsExactly("Biology", "Science", "build software projects");
        assertThat(suggestions.candidates("coding, mathematics", List.of(), true)).containsExactly("coding", "Programming", "Mathematics");
        assertThat(suggestions.candidates("Biology", List.of("science"), true)).containsExactly("Biology");
        assertThat(suggestions.candidates("Biology", List.of(), false)).containsExactly("Science");
    }

    @Test
    void candidatesAreNotCutToTheRoomSoTheCallerCanCountWhatDidNotFit() {
        assertThat(suggestions.candidates("coding, mathematics, origami", List.of(), false)).hasSize(3);
        assertThat(suggestions.suggest("coding, mathematics, origami", List.of(), 1)).hasSize(1);
    }

    @Test
    void ifTheEncoderIsDownTheTypedWordsAreStillOffered() {
        encoderDown = true;

        assertThat(suggestions.suggest("coding, mathematics", List.of(), 8)).containsExactly("coding", "Mathematics");
    }
}
