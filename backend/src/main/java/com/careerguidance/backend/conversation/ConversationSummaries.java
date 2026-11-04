package com.careerguidance.backend.conversation;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A conversation's rolling summaries in {@code conversation_summaries} (V10; item M1; Decision 80(c)), each covering the first
 * {@code through} exchanges of a path and stored by the last message it covers (V27; E3 plan §5.5). The path to a message is unique in
 * a conversation's tree, so a summary is used only for the path it was written from: an edited branch never reuses the summary of the
 * branch it replaced. A few are kept per conversation: the ones prompts use now, the next one written ahead of the turn that needs it,
 * and those of a branch the student may switch back to. They go with the conversation, and so with the student (FR-10). The callers
 * have already shown the conversation to be the student's own, or are the background job that read it from such a conversation.
 */
@Component
public class ConversationSummaries {

    /** The most summaries kept for one conversation, newest first. */
    static final int KEPT = 6;

    /** One summary, how many of its path's first exchanges it covers and the last message it covers. */
    public record Summary(int through, long throughMessageId, String content) {
    }

    private final JdbcTemplate jdbc;

    public ConversationSummaries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The summary whose last covered message is {@code throughMessageId}, if one has been written. */
    public Optional<String> covering(long conversationId, long throughMessageId) {
        return jdbc.queryForList("SELECT content FROM conversation_summaries WHERE conversation_id = ? AND through_message_id = ?",
                String.class, conversationId, throughMessageId).stream().findFirst();
    }

    /**
     * The summary covering the most exchanges, fewer than {@code through}, among those whose last covered message is one of
     * {@code covered} (the messages of the path it may build on).
     */
    public Optional<Summary> latestOn(long conversationId, Collection<Long> covered, int through) {
        if (covered.isEmpty()) {
            return Optional.empty();
        }
        Long[] ids = covered.toArray(Long[]::new);
        return jdbc.query(con -> {
            var statement = con.prepareStatement("SELECT through, through_message_id, content FROM conversation_summaries "
                    + "WHERE conversation_id = ? AND through < ? AND through_message_id = ANY (?) ORDER BY through DESC LIMIT 1");
            statement.setLong(1, conversationId);
            statement.setInt(2, through);
            statement.setArray(3, con.createArrayOf("bigint", ids));
            return statement;
        }, (row, i) -> new Summary(row.getInt("through"), row.getLong("through_message_id"), row.getString("content")))
                .stream().findFirst();
    }

    /** Stores a summary and forgets all but the newest few. A summary already written for the same message is kept. */
    @Transactional
    public void write(long conversationId, int through, long throughMessageId, String content) {
        jdbc.update("INSERT INTO conversation_summaries (conversation_id, through, through_message_id, content, created_at) "
                + "VALUES (?, ?, ?, ?, ?) ON CONFLICT (conversation_id, through_message_id) DO NOTHING", conversationId, through,
                throughMessageId, content, Timestamp.from(Instant.now()));
        jdbc.update("DELETE FROM conversation_summaries WHERE conversation_id = ? AND through_message_id NOT IN (SELECT "
                + "through_message_id FROM conversation_summaries WHERE conversation_id = ? ORDER BY created_at DESC, through DESC "
                + "LIMIT ?)", conversationId, conversationId, KEPT);
    }
}
