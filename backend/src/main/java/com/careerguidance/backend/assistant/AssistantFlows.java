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

    public AssistantFlows(OnboardingFlow onboarding) {
        this.onboarding = onboarding;
    }

    /** The flow the conversation is in, or null when it is plain guidance (or in a flow this version does not have). */
    Flow active(ConversationState state) {
        return OnboardingFlow.NAME.equals(state.flow()) ? onboarding : null;
    }

    /** The reply that enters the flow a message called for, or null when the intent calls for none. */
    Reply enteredBy(Intent intent, ConversationState state) {
        return intent == Intent.PROFILE_BUILD ? onboarding.begin(state) : null;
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
        throw new IllegalArgumentException("unknown flow: " + flow);
    }
}
