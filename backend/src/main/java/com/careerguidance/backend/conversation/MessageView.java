package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.careerguidance.backend.assistant.NextStep;
import com.careerguidance.backend.knowledge.DocumentRegister;

/**
 * One message as the student sees it. An answer carries its "Retrieved from:" documents, by title, in rank order, then
 * those of the carried passages it cites (G-e point 8; Decision 66(e)); a not-covered reply and the student's own messages
 * carry none. An answer may also carry next-step buttons (item A2): where each goes and what it says, chosen by the
 * platform and stored with the message. Ranks, similarities and passage identifiers stay in the stored grounding record:
 * they are for the audit, not the student.
 *
 * <p>The text keeps the model's own passage numbers. {@code citations} tells the screen where each one points: the number
 * a marker shows is the position of its passage's document in {@code retrievedFrom}, counted from 1 (item T1;
 * Decision 66(f)). A number not listed is not a marker the platform checked, and is shown as the text has it.
 */
public record MessageView(Long messageId, String sender, String content, Instant createdAt,
        List<RetrievedFrom> retrievedFrom, List<NextStep> actions, List<Citation> citations) {

    /** A message with no buttons and no markers. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom) {
        this(messageId, sender, content, createdAt, retrievedFrom, List.of(), List.of());
    }

    /** A message with buttons and no markers. */
    public MessageView(Long messageId, String sender, String content, Instant createdAt,
            List<RetrievedFrom> retrievedFrom, List<NextStep> actions) {
        this(messageId, sender, content, createdAt, retrievedFrom, actions, List.of());
    }

    public record RetrievedFrom(String documentId, String title) {
    }

    /**
     * @param number the passage number as the model wrote it in the text
     * @param source the position, from 1, of its passage's document in {@code retrievedFrom}
     */
    public record Citation(int number, int source) {
    }

    static MessageView of(Message message, DocumentRegister register) {
        List<String> documents = message.getGrounding() == null ? List.of() : message.getGrounding().documents();
        List<RetrievedFrom> sources = documents.stream().map(id -> new RetrievedFrom(id, register.title(id))).toList();
        List<NextStep> actions = message.getMeta() != null && message.getMeta().get("actions") instanceof List<?> stored
                ? stored.stream().map(NextStep::from).filter(java.util.Objects::nonNull).toList() : List.of();
        return new MessageView(message.getId(), message.getSender().name(), message.getContent(),
                message.getCreatedAt(), sources, actions, citationsOf(message, documents));
    }

    /** The markers the platform checked when it stored the answer, each pointing at an entry of the sources line. */
    private static List<Citation> citationsOf(Message message, List<String> documents) {
        if (message.getGrounding() == null || message.getMeta() == null
                || !(message.getMeta().get("citations") instanceof List<?> stored)) {
            return List.of();
        }
        List<Citation> citations = new ArrayList<>();
        for (Object entry : stored) {
            if (entry instanceof java.util.Map<?, ?> citation && citation.get("n") instanceof Number number
                    && citation.get("passage") instanceof String passage) {
                message.getGrounding().passages().stream().filter(p -> p.passageId().equals(passage)).findFirst()
                        .map(p -> documents.indexOf(p.documentId()) + 1).filter(position -> position > 0)
                        .ifPresent(position -> citations.add(new Citation(number.intValue(), position)));
            }
        }
        return List.copyOf(citations);
    }
}
