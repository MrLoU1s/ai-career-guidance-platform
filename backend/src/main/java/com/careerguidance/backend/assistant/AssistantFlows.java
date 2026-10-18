package com.careerguidance.backend.assistant;

import org.springframework.stereotype.Component;

/**
 * The flows besides guidance (design record 3.3) and how a conversation enters them: by starting in one (the screen asks for
 * it), or by the student's message (the intent found for it). A conversation in a flow hands each message to it until the flow
 * leaves, and every flow can be left by the student at any time.
 */
@Component
public class AssistantFlows {

    private final OnboardingFlow onboarding;
    private final ExplorationFlow exploration;

    public AssistantFlows(OnboardingFlow onboarding, ExplorationFlow exploration) {
        this.onboarding = onboarding;
        this.exploration = exploration;
    }

    /** The flow the conversation is in, or null when it is plain guidance (or in a flow this version does not have). */
    Flow active(ConversationState state) {
        if (OnboardingFlow.NAME.equals(state.flow())) {
            return onboarding;
        }
        return ExplorationFlow.NAME.equals(state.flow()) ? exploration : null;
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
     */
    public Reply opening(String flow, long userId, Long cvReviewId) {
        if (OnboardingFlow.NAME.equals(flow)) {
            return onboarding.begin(ConversationState.empty());
        }
        if (ExplorationFlow.NAME.equals(flow)) {
            return exploration.begin(ConversationState.empty());
        }
        throw new IllegalArgumentException("unknown flow: " + flow);
    }
}
