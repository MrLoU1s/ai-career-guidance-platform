package com.careerguidance.backend.assistant;

import java.util.List;

import com.careerguidance.backend.conversation.Message;

/**
 * Everything one turn of a flow may use, fixed when the turn starts (the guidance chat itself is {@link AssistantTurn} since
 * Decision 92). {@code userId} comes from the verified token, never from the message or the model: every tool and every memory read
 * acts on this id only (design record 3.9).
 *
 * @param userId the signed-in student
 * @param conversationId the conversation the message belongs to, already checked to be the student's own
 * @param question the student's message, stripped
 * @param history the conversation's earlier messages, oldest first
 * @param state what the assistant carried into this turn
 * @param searchVectors the message embedded once, for a flow that chooses passages near it
 * @param studentBlock what to tell the model about this student (items P1, P2), or null for nothing
 * @param listener told the steps and the answer as they happen (item B4); {@link TurnListener#NONE} when nobody watches
 * @param memoryBlock the notes this conversation carries (item M3), or null for none
 * @param summary the summary of the turns the prompt drops (item M1), or null for none
 */
public record TurnContext(long userId, long conversationId, String question, List<Message> history,
        ConversationState state, List<float[]> searchVectors, String studentBlock, TurnListener listener, String memoryBlock,
        String summary) {

    /** A turn with no memory block and no summary. */
    public TurnContext(long userId, long conversationId, String question, List<Message> history, ConversationState state,
            List<float[]> searchVectors, String studentBlock, TurnListener listener) {
        this(userId, conversationId, question, history, state, searchVectors, studentBlock, listener, null, null);
    }

    /** The same turn with the conversation in another state, for a message a flow has given back (see {@link Flow#declines}). */
    public TurnContext withState(ConversationState newState) {
        return new TurnContext(userId, conversationId, question, history, newState, searchVectors, studentBlock, listener,
                memoryBlock, summary);
    }

    /** The blocks the prompt carries right after its rules (design record 3.4). */
    public com.careerguidance.backend.conversation.PromptBuilder.Stable stable() {
        return new com.careerguidance.backend.conversation.PromptBuilder.Stable(studentBlock, memoryBlock, summary);
    }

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
