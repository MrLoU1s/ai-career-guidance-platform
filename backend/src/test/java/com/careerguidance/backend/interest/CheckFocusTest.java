package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * What a model question is told to build on and where it may be set (Decision 152): the student's own items used least by the questions
 * already asked, so twelve interests are all asked about; and everyday places not yet used. Stateless and the same for the same questions.
 */
class CheckFocusTest {

    private static final List<String> ITEMS = List.of("AI and AI development", "Biology, especially wildlife", "Insects, birds and arachnids",
            "Building software applications", "Cryptography and security design");

    @Test
    void phrasesAreComparedAsWholeWordsWhateverTheCaseAndPunctuation() {
        assertThat(CheckFocus.norm("  Biology,  ESPECIALLY wildlife! ")).isEqualTo("biology especially wildlife");
        assertThat(CheckFocus.overlaps("Biology, especially wildlife", "especially wildlife")).isTrue();
        assertThat(CheckFocus.overlaps("especially wildlife", "Biology, especially wildlife")).isTrue();
        // a part of a word is not the word
        assertThat(CheckFocus.overlaps("Cryptography and security design", "graph")).isFalse();
        assertThat(CheckFocus.overlaps("", "anything")).isFalse();
    }

    @Test
    void theTwoItemsUsedLeastAreChosenAndTheListIsWorkedThroughBeforeAnythingIsUsedTwice() {
        assertThat(CheckFocus.pick(ITEMS, List.of(), 2)).containsExactly(ITEMS.get(0), ITEMS.get(1));
        // the first question built on the first item: the next two are the unused ones after it
        assertThat(CheckFocus.pick(ITEMS, List.of(List.of("AI and AI development")), 2)).containsExactly(ITEMS.get(1), ITEMS.get(2));
        // after two questions each on the first two, the three unused come first
        List<List<String>> built = List.of(List.of("AI and AI development"), List.of("Biology, especially wildlife"),
                List.of("Insects, birds and arachnids"), List.of("Building software applications"));
        assertThat(CheckFocus.pick(ITEMS, built, 2)).containsExactly(ITEMS.get(4), ITEMS.get(0));
        // fewer items than asked for: all of them; none: none
        assertThat(CheckFocus.pick(List.of("One"), List.of(), 2)).containsExactly("One");
        assertThat(CheckFocus.pick(List.of(), List.of(), 2)).isEmpty();
    }

    @Test
    void placesAreOfferedOnlyWhenNoEarlierQuestionWasSetThere() {
        List<String> first = CheckFocus.offer(List.of(), 1, 2);
        assertThat(first).hasSize(2).doesNotHaveDuplicates();
        // a question set in a matatu sacco uses it up, and so does any other key of a place
        List<String> after = CheckFocus.offer(List.of("A matatu sacco wants to track its routes", "Open a clinic's records onto tablets"), 3, 40);
        assertThat(after).doesNotContain("a matatu sacco", "a county clinic");
        assertThat(after.size()).isEqualTo(CheckFocus.PLACES.size() - 2);
        // the same questions give the same offer, a different number a different one
        assertThat(CheckFocus.offer(List.of("x"), 4, 2)).isEqualTo(CheckFocus.offer(List.of("x"), 4, 2));
        assertThat(CheckFocus.offer(List.of(), 1, 2)).isNotEqualTo(CheckFocus.offer(List.of(), 2, 2));
        // every place can be told by a key, so a used one is never offered again
        assertThat(CheckFocus.PLACES).allSatisfy(p -> assertThat(p.keys()).isNotEmpty());
    }
}
