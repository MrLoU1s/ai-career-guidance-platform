package com.careerguidance.backend.assistant;

import org.springframework.stereotype.Component;

/**
 * The flows besides guidance (design record 3.3) and how a conversation enters them: by starting in one (the screen asks for
 * it), or by the student's message (the intent found for it). A conversation in a flow hands each message to it until the flow
 * leaves, and every flow can be left by the student at any time. A practice interview (item G3) is entered only by starting a
 * session for a chosen career, never by a message, so no intent calls it in.
 */
@Component
public class AssistantFlows {

    private final OnboardingFlow onboarding;
    private final ExplorationFlow exploration;
    private final CvCoachingFlow coaching;
    private final InterviewFlow interview;

    public AssistantFlows(OnboardingFlow onboarding, ExplorationFlow exploration, CvCoachingFlow coaching, InterviewFlow interview) {
        this.onboarding = onboarding;
        this.exploration = exploration;
        this.coaching = coaching;
        this.interview = interview;
    }

    /** The flow the conversation is in, or null when it is plain guidance (or in a flow this version does not have). */
    Flow active(ConversationState state) {
        if (OnboardingFlow.NAME.equals(state.flow())) {
            return onboarding;
        }
        if (ExplorationFlow.NAME.equals(state.flow())) {
            return exploration;
        }
        if (InterviewFlow.NAME.equals(state.flow())) {
            return interview;
        }
        return CvCoachingFlow.NAME.equals(state.flow()) ? coaching : null;
    }

    /** The reply that enters the flow a message called for, or null when the intent calls for none. */
    Reply enteredBy(Intent intent, ConversationState state) {
        return switch (intent) {
            case PROFILE_BUILD -> onboarding.begin(state);
            case EXPLORE -> exploration.begin(state);
            default -> null;
        };
    }

    /**
     * The first message of a conversation started in {@code flow} (the screen's "Set up my profile" and the rest).
     *
     * @return the opening reply, carrying the state the conversation starts in
     * @throws IllegalArgumentException for a flow this version does not have
     * @throws com.careerguidance.backend.conversation.ConversationNotFoundException for a review that is not the caller's own
     */
    public Reply opening(String flow, long userId, Long cvReviewId) {
        if (OnboardingFlow.NAME.equals(flow)) {
            return onboarding.begin(ConversationState.empty());
        }
        if (ExplorationFlow.NAME.equals(flow)) {
            return exploration.begin(ConversationState.empty());
        }
        if (CvCoachingFlow.NAME.equals(flow)) {
            return coaching.begin(userId, cvReviewId);
        }
        throw new IllegalArgumentException("unknown flow: " + flow);
    }

    /**
     * The fixed opening and first question of a practice interview for an active career (item G3).
     *
     * @throws InterviewRefusedException when there is no career, or it is unknown or retired
     */
    public Reply interviewOpening(String careerId, String exampleKind) {
        return interview.begin(careerId, exampleKind);
    }
}
