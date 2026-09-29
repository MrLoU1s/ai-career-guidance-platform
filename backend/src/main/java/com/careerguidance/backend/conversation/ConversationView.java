package com.careerguidance.backend.conversation;

import java.time.Instant;

/** One of the student's conversations, for reopening it (UC-03's alternate flow; Figure 4.11's list). */
public record ConversationView(Long conversationId, Instant startedAt) {

    static ConversationView of(Conversation conversation) {
        return new ConversationView(conversation.getId(), conversation.getStartedAt());
    }
}
