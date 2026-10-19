package com.careerguidance.backend.conversation;

import java.time.Instant;

/**
 * One practice-interview session as the Interview Practice screen lists it and opens it (item G3; FR-06). The turns themselves are
 * the conversation's messages, read through the same calls as a chat; this holds what the screen needs around them.
 *
 * @param careerId the career the session is for, kept even if the career has since been retired
 * @param careerTitle its title
 * @param planned how many questions the session plans (a follow-up counts as one)
 * @param answered how many of the student's answers the interview has answered so far
 * @param finished true when the last question was answered or the student ended the session; no more answers are accepted
 * @param maxAnswerChars the longest answer accepted, which the screen shows beside the box
 */
public record InterviewView(Long conversationId, Instant startedAt, String careerId, String careerTitle, int planned, int answered,
        boolean finished, int maxAnswerChars) {
}
