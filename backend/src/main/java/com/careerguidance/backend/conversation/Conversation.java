package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.HashMap;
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

/**
 * One conversation (Figure 4.8). It also holds what the assistant knows about it (Decision 64): its state and its kind;
 * its rolling summaries are rows of their own (item M1; Decision 80(c)). An interview-practice session is a conversation of kind {@link Kind#INTERVIEW}.
 */
@Entity
@Table(name = "conversations")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "conversation_id")
    private Long id;

    /** The owning student, held as the key: a conversation never needs the account's fields. */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    public enum Kind {
        GUIDANCE, INTERVIEW
    }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind = Kind.GUIDANCE;

    /** The career an interview session is for; null on a guidance conversation. */
    @Column(name = "career_id")
    private String careerId;

    /** The conversation state (item U3). Held as a plain map until that item gives it a type. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> state = new HashMap<>();

    /** The last message of the path the student is looking at (E3); null until the first message is stored. */
    @Column(name = "head_message_id")
    private Long headMessageId;

    /** The student's name for it, or the title of a conversation a button started (Decision 112(f)); null for the computed title. */
    @Column(length = 80)
    private String title;

    protected Conversation() {
        // for JPA
    }

    public Conversation(Long userId, Instant startedAt) {
        this.userId = userId;
        this.startedAt = startedAt;
    }

    /** A practice-interview session for one career (item G3); the database refuses an interview without one (FR-06). */
    public static Conversation interview(Long userId, String careerId, Instant startedAt) {
        Conversation conversation = new Conversation(userId, startedAt);
        conversation.kind = Kind.INTERVIEW;
        conversation.careerId = careerId;
        return conversation;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Kind getKind() {
        return kind;
    }

    public String getCareerId() {
        return careerId;
    }

    public Map<String, Object> getState() {
        return state;
    }

    public Long getHeadMessageId() {
        return headMessageId;
    }

    /** Moves the shown path's end; the caller has checked that the message is this conversation's. */
    public void moveHead(Long messageId) {
        this.headMessageId = messageId;
    }

    public String getTitle() {
        return title;
    }

    /** The conversation's own name; null gives back the title computed from its first question. */
    /** The short title the model wrote after the first answer (Decision 139), or null; shown only when the student gave none. */
    @Column(name = "auto_title", length = 60)
    private String autoTitle;

    public String getAutoTitle() {
        return autoTitle;
    }

    public void rename(String newTitle) {
        this.title = newTitle;
    }

    /** Replaces the state; the assistant does this when it stores a turn (item U3). */
    public void changeState(Map<String, Object> newState) {
        this.state = new HashMap<>(newState);
    }
}
