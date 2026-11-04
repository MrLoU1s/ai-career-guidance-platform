package com.careerguidance.backend.assistant;

import org.springframework.stereotype.Component;

/**
 * The flows besides guidance (design record 3.3) and how a conversation enters them: by starting in one, from a button the screen
 * or the assistant shows (since Decision 92 no message enters a flow by itself: the vote that did is gone). A conversation in a flow
 * hands each message to it until the flow leaves, and every flow can be left by the student at any time. Interview practice is no longer a conversation (Decision 99):
 * it is a session of its own, in package {@code interview}.
 */
@Component
public class AssistantFlows {

    private final OnboardingFlow onboarding;
    private final ExplorationFlow exploration;
    private final CvCoachingFlow coaching;
    private final RecordFlow record;

    public AssistantFlows(OnboardingFlow onboarding, ExplorationFlow exploration, CvCoachingFlow coaching, RecordFlow record) {
        this.onboarding = onboarding;
        this.exploration = exploration;
        this.coaching = coaching;
        this.record = record;
    }

    /** The flow the conversation is in, or null when it is plain guidance (or in a flow this version does not have). */
    Flow active(ConversationState state) {
        if (OnboardingFlow.NAME.equals(state.flow())) {
            return onboarding;
        }
        if (ExplorationFlow.NAME.equals(state.flow())) {
            return exploration;
        }
        if (RecordFlow.NAME.equals(state.flow())) {
            return record;
        }
        return CvCoachingFlow.NAME.equals(state.flow()) ? coaching : null;
    }

    /**
     * The conversation's next message after the interest check, finished or declined (Decision 83(d)); no message of the student's goes
     * with it.
     *
     * @throws InterestCheckNotWaitingException when the conversation is not at the triage of an exploration
     */
    Reply afterInterestCheck(ConversationState state, long userId, boolean done) {
        return exploration.afterCheck(state, userId, done);
    }

    /**
     * The first message of a conversation started in {@code flow} (the screen's "Set up my profile" and the rest).
     *
     * @return the opening reply, carrying the state the conversation starts in
     * @throws IllegalArgumentException for a flow this version does not have
     * @throws com.careerguidance.backend.conversation.ConversationNotFoundException for a review that is not the caller's own
     */
    public Reply opening(String flow, long userId, Long coachingRunId) {
        if (OnboardingFlow.NAME.equals(flow)) {
            return onboarding.begin(ConversationState.empty());
        }
        if (ExplorationFlow.NAME.equals(flow)) {
            return exploration.begin(ConversationState.empty());
        }
        if (CvCoachingFlow.NAME.equals(flow)) {
            return coaching.begin(userId, coachingRunId);
        }
        if (RecordFlow.NAME.equals(flow)) {
            return record.begin(ConversationState.empty());
        }
        throw new IllegalArgumentException("unknown flow: " + flow);
    }
}
