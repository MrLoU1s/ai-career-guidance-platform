package com.careerguidance.backend.conversation;

/**
 * The one field the answer-status call returns (Decision 53, D5): {@code NONE}, {@code WAITING} or
 * {@code ANSWERING}, for the caller's own question. No position, count, time or anything about another student.
 */
public record AnswerStatusView(String state) {
}
