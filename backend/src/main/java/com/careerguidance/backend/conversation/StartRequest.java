package com.careerguidance.backend.conversation;

import jakarta.validation.constraints.Pattern;

/**
 * An optional body for starting a conversation: the flow it begins in (items G1, G2, G4) and, for CV coaching, the coaching run it
 * is about. With no body, or no flow, the conversation is plain guidance, as it always was. The run must be the caller's own;
 * another student's run is a 404, as another student's conversation is.
 *
 * @param flow {@code onboarding}, {@code exploration} or {@code cv-coaching}
 * @param coachingRunId the coaching run to discuss, for {@code cv-coaching} (Decision 98)
 */
public record StartRequest(
        @Pattern(regexp = "onboarding|exploration|cv-coaching|record", message = "Unknown flow.") String flow,
        Long coachingRunId) {
}
