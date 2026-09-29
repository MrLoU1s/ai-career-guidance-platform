package com.careerguidance.backend.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Decision 53, D2: a conversation is labelled by its first question, cut at a word boundary to 60 characters. */
class ConversationTitleTest {

    @Test
    void aShortQuestionIsTheTitleAsAsked() {
        assertThat(ConversationTitle.of("What does an actuary do?")).isEqualTo("What does an actuary do?");
    }

    @Test
    void whiteSpaceIsCollapsedAndTheEndsAreStripped() {
        assertThat(ConversationTitle.of("  What   does\nan\tactuary do?  \n")).isEqualTo("What does an actuary do?");
    }

    @Test
    void aQuestionOfExactlyTheLimitIsNotCut() {
        String exactly = "a".repeat(29) + " " + "b".repeat(30);
        assertThat(exactly).hasSize(60);
        assertThat(ConversationTitle.of(exactly)).isEqualTo(exactly);
    }

    @Test
    void aLongQuestionIsCutAtTheLastWordThatFits() {
        String question = "I am in third year and I would like to know which routes into data analysis are realistic";
        String title = ConversationTitle.of(question);

        assertThat(title).isEqualTo("I am in third year and I would like to know which routes…");
        assertThat(title.length()).isLessThanOrEqualTo(ConversationTitle.MAX_CHARACTERS + 1);
        assertThat(question).startsWith(title.substring(0, title.length() - 1));
    }

    @Test
    void whenTheSixtyFirstCharacterIsASpaceTheWholeSixtyAreKept() {
        String sixty = "a".repeat(29) + " " + "b".repeat(30);
        assertThat(ConversationTitle.of(sixty + " and more")).isEqualTo(sixty + "…");
    }

    @Test
    void oneWordLongerThanTheLimitIsCutAtTheLimit() {
        assertThat(ConversationTitle.of("x".repeat(100))).isEqualTo("x".repeat(60) + "…");
    }

    @Test
    void aCharacterOutsideTheBasicPlaneIsNeverSplit() {
        String emoji = "😀"; // one character, two UTF-16 units
        String title = ConversationTitle.of(emoji.repeat(70));

        assertThat(title).isEqualTo(emoji.repeat(60) + "…");
        assertThat(title.codePoints().allMatch(cp -> cp == 0x1F600 || cp == 0x2026)).isTrue();
    }
}
