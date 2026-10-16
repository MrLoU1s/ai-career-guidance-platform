package com.careerguidance.backend.assistant;

import java.util.List;

import com.careerguidance.backend.conversation.Message;

/**
 * Everything one turn may use, fixed when the turn starts. {@code userId} comes from the verified token, never from
 * the message or the model: every tool and every memory read acts on this id only (design record 3.9). More arrives
 * here as the items are built (conversation state, the profile, the student's memory).
 *
 * @param userId the signed-in student
 * @param conversationId the conversation the question belongs to, already checked to be the student's own
 * @param question the student's message, stripped
 * @param history the conversation's earlier messages, oldest first
 */
public record TurnContext(long userId, long conversationId, String question, List<Message> history) {
}
