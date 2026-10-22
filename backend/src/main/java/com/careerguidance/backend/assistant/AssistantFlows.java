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
     * Whether the message would start again, by a vote alone, the flow the conversation has just finished (where-to-start plan,
     * Phase 1): "what should I do now?" lies near the exploration's phrases, and Muiyuro's transcript got the four questions
     * again. Such a message is answered with what to do next instead, which offers the flow again on a button.
     */
    static boolean wouldRestartEnded(Detection detection, ConversationState state) {
        String flow = switch (detection.intent()) {
            case PROFILE_BUILD -> OnboardingFlow.NAME;
            case EXPLORE -> ExplorationFlow.NAME;
            default -> null;
        };
        return flow != null && flow.equals(state.endedFlow()) && detection.by() == Detection.Source.VOTE;
    }

    /** Whether a practice interview's latest message is guidance a stronger version can follow (Decision 83(e)). */
    boolean canRewrite(java.util.List<com.careerguidance.backend.conversation.Message> history) {
        return interview.canRewrite(history);
    }

    /** A stronger version of the practice interview's latest answer (Decision 83(e)). */
    Reply stronger(long userId, long conversationId, java.util.List<com.careerguidance.backend.conversation.Message> history,
            String studentBlock, TurnListener listener) {
        return interview.stronger(userId, conversationId, history, studentBlock, listener);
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
