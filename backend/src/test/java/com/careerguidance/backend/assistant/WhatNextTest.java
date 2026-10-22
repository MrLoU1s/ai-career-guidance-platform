package com.careerguidance.backend.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * "Okay, now what?" (where-to-start plan, Phase 1): the answer is built by rule from the student's progress, the flow the
 * conversation has just finished and the career in focus, with no model call, and a finished flow is never restarted by a vague
 * message. Muiyuro's transcript of 2026-10-21 got a refusal for the first and the exploration again for the second.
 */
class WhatNextTest {

    private static final NextStep SET_UP = NextStep.start(NextStep.ONBOARDING, "Set up your profile by answering a few questions");
    private static final NextStep SEE = NextStep.open(NextStep.RECOMMENDATIONS, "See the careers matched to your profile", null);
    private static final NextStep REVIEW = NextStep.open(NextStep.CV_REVIEW, "Review your CV for Actuary", "C014");

    @Test
    void afterTheExplorationItSaysWhatIsLeftToDoAndOffersTheRankingAndTheExplorationAgain() {
        WhatNext.Composed reply = WhatNext.compose(REVIEW, ExplorationFlow.NAME, null, null);

        assertThat(reply.text()).isEqualTo(WhatNext.AFTER_EXPLORATION + " " + WhatNext.ADD_FIRST + " " + WhatNext.SEE_AGAIN
                + "\n\n" + WhatNext.CLOSING);
        assertThat(reply.buttons()).containsExactly(NextStep.say(ExplorationFlow.RECOMMEND),
                NextStep.start(NextStep.EXPLORATION, WhatNext.EXPLORE_AGAIN));
    }

    @Test
    void aStudentWithNoUsableProfileIsPointedToSettingItUpWhateverTheyHaveDone() {
        WhatNext.Composed afterExploring = WhatNext.compose(SET_UP, ExplorationFlow.NAME, null, null);
        WhatNext.Composed fresh = WhatNext.compose(SET_UP, null, null, null);

        assertThat(afterExploring.text()).contains(WhatNext.SET_UP);
        assertThat(afterExploring.buttons()).startsWith(SET_UP);
        assertThat(fresh.text()).isEqualTo(WhatNext.SET_UP + "\n\n" + WhatNext.CLOSING);
        assertThat(fresh.buttons()).containsExactly(SET_UP);
    }

    @Test
    void withNoFlowJustFinishedItGivesTheDashboardsSuggestionInWords() {
        assertThat(WhatNext.compose(SEE, null, null, null).text()).startsWith(WhatNext.SEE_CAREERS);
        assertThat(WhatNext.compose(SEE, null, null, null).buttons()).containsExactly(NextStep.say(ExplorationFlow.RECOMMEND));
        assertThat(WhatNext.compose(REVIEW, null, null, null).text())
                .startsWith("A good next step is to review your CV for Actuary, the first career on your list.");
        assertThat(WhatNext.compose(REVIEW, null, null, null).buttons()).containsExactly(REVIEW);
    }

    @Test
    void aStudentWhoHasDoneEverythingIsToldWhatElseThePlatformOffers() {
        WhatNext.Composed reply = WhatNext.compose(null, null, null, null);

        assertThat(reply.text()).startsWith(WhatNext.ALL_DONE);
        assertThat(reply.buttons()).containsExactly(NextStep.open(NextStep.RECOMMENDATIONS, "See my recommendations", null));
    }

    @Test
    void aCareerInFocusIsOfferedBesideTheSuggestionAtMostThreeButtonsInAll() {
        WhatNext.Composed reply = WhatNext.compose(REVIEW, ExplorationFlow.NAME, "C020", "Nurse");

        assertThat(reply.text()).contains("You can also review your CV or practise an interview for Nurse.");
        assertThat(reply.buttons()).hasSize(NextSteps.MAX).startsWith(NextStep.say(ExplorationFlow.RECOMMEND),
                NextStep.start(NextStep.EXPLORATION, WhatNext.EXPLORE_AGAIN));
        // the suggestion's own career is not offered twice
        assertThat(WhatNext.compose(REVIEW, null, "C014", "Actuary").text()).doesNotContain("You can also");
    }

    @Test
    void theStateRemembersTheFlowJustFinishedUntilAnotherBeginsAndKeepsItInItsStoredForm() {
        ConversationState left = ConversationState.empty().inFlow(ExplorationFlow.NAME, "LIMITS", null).leaveFlow();

        assertThat(left.flow()).isEqualTo(ConversationState.GUIDANCE);
        assertThat(left.endedFlow()).isEqualTo(ExplorationFlow.NAME);
        assertThat(ConversationState.from(left.toMap())).isEqualTo(left);
        assertThat(left.after(Entities.NONE, Intent.ASK).endedFlow()).isEqualTo(ExplorationFlow.NAME);
        assertThat(left.inFlow(OnboardingFlow.NAME, "PROGRAMME", null).endedFlow()).isNull();
    }

    @Test
    void aVoteForTheFlowJustFinishedDoesNotRestartItButARuleOrAnotherFlowStillCounts() {
        ConversationState left = ConversationState.empty().inFlow(ExplorationFlow.NAME, "LIMITS", null).leaveFlow();
        Detection voted = new Detection(Intent.EXPLORE, Detection.Source.VOTE, 0.8, 0.1);

        assertThat(AssistantFlows.wouldRestartEnded(voted, left)).isTrue();
        assertThat(AssistantFlows.wouldRestartEnded(voted, ConversationState.empty())).isFalse();
        assertThat(AssistantFlows.wouldRestartEnded(new Detection(Intent.PROFILE_BUILD, Detection.Source.VOTE, 0.8, 0.1), left))
                .isFalse();
        assertThat(AssistantFlows.wouldRestartEnded(new Detection(Intent.ASK, Detection.Source.FALLBACK, 0.2, 0.0), left)).isFalse();
        assertThat(List.of(left.endedFlow())).containsExactly("exploration");
    }
}
