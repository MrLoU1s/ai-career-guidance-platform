package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.Map;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One message of a conversation (Figure 4.8). Assistant messages carry their grounding record (G-e point 7). */
@Entity
@Table(name = "messages")
public class Message {

    public enum Sender {
        STUDENT, ASSISTANT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "message_id")
    private Long id;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Sender sender;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.JSON)
    private Grounding grounding;

    /** What the assistant recorded about this message (intent, flow, actions, citations); null when it recorded none. */
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> meta;

    /** The student's feedback on an answer; null until given, and only ever set on an assistant message. */
    private Boolean helpful;

    /**
     * The tool rounds an answer was built with, exactly as the model was sent them (Decision 92(c)): for each round, the tool calls
     * the model made and what each returned. A later turn replays them so its prompt extends this one. Null for a reply no tool built.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    private java.util.List<Map<String, Object>> trace;

    protected Message() {
        // for JPA
    }

    private Message(Long conversationId, Sender sender, String content, Instant createdAt, Grounding grounding,
            Map<String, Object> meta) {
        this.conversationId = conversationId;
        this.sender = sender;
        this.content = content;
        this.createdAt = createdAt;
        this.grounding = grounding;
        this.meta = meta == null || meta.isEmpty() ? null : meta;
    }

    static Message fromStudent(Long conversationId, String question, Instant at) {
        return fromStudent(conversationId, question, null, at);
    }

    /** {@code meta}: how the message was made, such as {@link MoreRequest#mark()} for the "Tell me more" button. */
    static Message fromStudent(Long conversationId, String question, Map<String, Object> meta, Instant at) {
        return new Message(conversationId, Sender.STUDENT, question, at, null, meta);
    }

    static Message fromAssistant(Long conversationId, String answer, Grounding grounding, Instant at) {
        return fromAssistant(conversationId, answer, grounding, null, at);
    }

    /** {@code meta}: what the assistant noted about the turn; none of the student's text (design record 3.9). */
    static Message fromAssistant(Long conversationId, String answer, Grounding grounding, Map<String, Object> meta,
            Instant at) {
        return new Message(conversationId, Sender.ASSISTANT, answer, at, grounding, meta);
    }

    /** As above, with the tool rounds the answer was built with (null or empty for none). */
    static Message fromAssistant(Long conversationId, String answer, Grounding grounding, Map<String, Object> meta,
            java.util.List<Map<String, Object>> trace, Instant at) {
        Message message = new Message(conversationId, Sender.ASSISTANT, answer, at, grounding, meta);
        message.trace = trace == null || trace.isEmpty() ? null : trace;
        return message;
    }

    public Long getId() {
        return id;
    }

    public Long getConversationId() {
        return conversationId;
    }

    public Sender getSender() {
        return sender;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Grounding getGrounding() {
        return grounding;
    }

    public Map<String, Object> getMeta() {
        return meta;
    }

    public Boolean getHelpful() {
        return helpful;
    }

    /** The tool rounds the answer was built with, or null. */
    public java.util.List<Map<String, Object>> getTrace() {
        return trace;
    }

    /** The student's "helpful" (true) or "not helpful" (false) on this answer, or null to take the vote back (item X3). */
    void rate(Boolean helpful) {
        this.helpful = helpful;
    }
}
