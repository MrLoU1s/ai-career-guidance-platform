package com.careerguidance.backend.assistant;

import java.util.List;

import com.careerguidance.backend.conversation.Message;

/**
 * Everything one turn may use, fixed when the turn starts. {@code userId} comes from the verified token, never from
 * the message or the model: every tool and every memory read acts on this id only (design record 3.9). More arrives
 * here as the items are built (the profile, the student's memory).
 *
 * @param userId the signed-in student
 * @param conversationId the conversation the question belongs to, already checked to be the student's own
 * @param question the student's message, stripped
 * @param history the conversation's earlier messages, oldest first
 * @param state what the assistant carried into this turn
 * @param searchVectors the message embedded once: its own vector first, then the vectors of any widened searches (the
 *        joined follow-up, the career in focus). Retrieval and intent detection both use them
 * @param detection what the message is trying to achieve
 * @param entities what the message names
 * @param studentBlock what to tell the model about this student (items P1, P2), or null for nothing
 * @param careerTitles the active careers' titles by identifier, for words that name a career
 * @param listener told the steps and the answer as they happen (item B4); {@link TurnListener#NONE} when nobody watches
 */
public record TurnContext(long userId, long conversationId, String question, List<Message> history,
        ConversationState state, List<float[]> searchVectors, Detection detection, Entities entities,
        String studentBlock, java.util.Map<String, String> careerTitles, TurnListener listener) {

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
