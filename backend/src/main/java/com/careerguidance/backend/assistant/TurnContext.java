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
 * @param searchVectors the message embedded once: its own vector first, then the vector of the joined follow-up
 *        search when the conversation has an earlier question. Retrieval and intent detection both use them
 * @param detection what the message is trying to achieve
 */
public record TurnContext(long userId, long conversationId, String question, List<Message> history,
        List<float[]> searchVectors, Detection detection) {

    /** The student's previous question in this conversation, or null for the first. */
    public String previousQuestion() {
        return previousQuestion(history);
    }

    static String previousQuestion(List<Message> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).getSender() == Message.Sender.STUDENT) {
                return history.get(i).getContent();
            }
        }
        return null;
    }
}
