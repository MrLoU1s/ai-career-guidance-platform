package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.List;

import com.careerguidance.backend.assistant.NextStep;
import com.careerguidance.backend.knowledge.DocumentRegister;

/**
 * One message as the student sees it. An answer carries its "Retrieved from:" documents, by title, in rank order
 * (G-e point 8); a not-covered reply and the student's own messages carry none. An answer may also carry next-step buttons
 * (item A2): where each goes and what it says, chosen by the platform and stored with the message. Ranks, similarities and passage
 * identifiers stay in the stored grounding record: they are for the audit, not the student.
 */
public record MessageView(Long messageId, String sender, String content, Instant createdAt,
        List<RetrievedFrom> retrievedFrom, List<NextStep> actions) {

    /** A message with no buttons. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom) {
        this(messageId, sender, content, createdAt, retrievedFrom, List.of());
    }

    public record RetrievedFrom(String documentId, String title) {
    }

    static MessageView of(Message message, DocumentRegister register) {
        List<RetrievedFrom> sources = message.getGrounding() == null ? List.of()
                : message.getGrounding().documents().stream()
                        .map(id -> new RetrievedFrom(id, register.title(id))).toList();
        List<NextStep> actions = message.getMeta() != null && message.getMeta().get("actions") instanceof List<?> stored
                ? stored.stream().map(NextStep::from).filter(java.util.Objects::nonNull).toList() : List.of();
        return new MessageView(message.getId(), message.getSender().name(), message.getContent(),
                message.getCreatedAt(), sources, actions);
    }
}
