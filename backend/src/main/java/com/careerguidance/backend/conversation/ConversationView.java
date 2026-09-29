package com.careerguidance.backend.conversation;

import java.time.Instant;

/**
 * One of the student's conversations, for reopening it (UC-03's alternate flow; Figure 4.11's list).
 *
 * @param title the first question asked in it, cut to a fixed length (Decision 53, D2); null until a question has
 *        been asked, when the page labels the conversation by its start instead
 */
public record ConversationView(Long conversationId, Instant startedAt, String title) {

    static ConversationView of(Conversation conversation, String title) {
        return new ConversationView(conversation.getId(), conversation.getStartedAt(), title);
    }
}
