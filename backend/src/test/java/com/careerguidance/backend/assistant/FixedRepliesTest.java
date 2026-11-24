package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Decision 158, A2: the distress reply answers career stress as well, names no number it has not read on the organisation's own page,
 * and the screen that sends it is unchanged.
 */
class FixedRepliesTest {

    private static final InputScreen SCREEN = InputScreen.load(Path.of("../datasets/assistant/screen-rules.json"),
            JsonMapper.builder().build());

    @Test
    void theReplyKeepsItsKindWordsAndEndsWithTheCareerStressSentenceWordForWord() {
        assertThat(FixedReplies.DISTRESS).startsWith("I'm really sorry you're feeling this way, and I'm glad you said so.")
                .contains("If you are in immediate danger, contact your local emergency services.")
                .endsWith("If you meant the pressure of applications, exams or the job search, ask me about the task itself, for "
                        + "example which applications to send first or how to plan this week, and I will help.");
    }

    @Test
    void theReplyNamesNoTelephoneNumberSinceNoneWasReadOnAnOfficialPage() {
        assertThat(FixedReplies.DISTRESS).doesNotContainPattern("\\d{3,}");
    }

    @Test
    void theFollowUpTheSentenceInvitesDoesNotMatchTheScreen() {
        assertThat(SCREEN.screen("which applications should I send first?").distress()).isFalse();
        assertThat(SCREEN.screen("how should I plan this week?").distress()).isFalse();
    }

    @Test
    void aStressedReplyWithTheWordOverwhelmingStillMatchesAndIsAKnownLimitLeftAsItIs() {
        // Decision 158, A2 (known limit): the pattern "overwhelm(ed|ing)" is unchanged, so a student who answers the offer with the
        // word is met with the fixed reply again, not with help on the task. Widening or narrowing the patterns is Muiyuro's call.
        assertThat(SCREEN.screen("the applications are overwhelming me, where do I start?").distress()).isTrue();
        assertThat(SCREEN.screen("there are so many applications and I don't know where to start").distress()).isFalse();
    }
}
