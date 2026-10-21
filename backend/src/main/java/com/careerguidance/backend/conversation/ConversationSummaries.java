package com.careerguidance.backend.conversation;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A conversation's rolling summaries in {@code conversation_summaries} (V10; item M1; Decision 80(c)), each covering the first
 * {@code through} exchanges. At most two are kept: the one prompts use now and the next one, written ahead of the turn that
 * needs it. They go with the conversation, and so with the student (FR-10). The callers have already shown the conversation
 * to be the student's own, or are the background job that read it from such a conversation.
 */
@Component
public class ConversationSummaries {

    /** One summary and how many of the conversation's first exchanges it covers. */
    public record Summary(int through, String content) {
    }

    private final JdbcTemplate jdbc;

    public ConversationSummaries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The summary of exactly the first {@code through} exchanges, if one has been written. */
    public Optional<String> covering(long conversationId, int through) {
        return jdbc.queryForList("SELECT content FROM conversation_summaries WHERE conversation_id = ? AND through = ?",
                String.class, conversationId, through).stream().findFirst();
    }

    public boolean exists(long conversationId, int through) {
        return covering(conversationId, through).isPresent();
    }

    /** The latest summary covering fewer than {@code through} exchanges, to build the next one on. */
    public Optional<Summary> latestBelow(long conversationId, int through) {
        return jdbc.query("SELECT through, content FROM conversation_summaries WHERE conversation_id = ? AND through < ? "
                + "ORDER BY through DESC LIMIT 1", (row, i) -> new Summary(row.getInt("through"), row.getString("content")),
                conversationId, through).stream().findFirst();
    }

    /** Stores a summary and forgets all but it and the one before it. A summary already written for the same span is kept. */
    @Transactional
    public void write(long conversationId, int through, String content) {
        jdbc.update("INSERT INTO conversation_summaries (conversation_id, through, content, created_at) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT (conversation_id, through) DO NOTHING", conversationId, through, content,
                Timestamp.from(Instant.now()));
        List<Integer> kept = jdbc.queryForList("SELECT through FROM conversation_summaries WHERE conversation_id = ? "
                + "ORDER BY through DESC LIMIT 2", Integer.class, conversationId);
        if (kept.size() == 2) {
            jdbc.update("DELETE FROM conversation_summaries WHERE conversation_id = ? AND through < ?", conversationId,
                    kept.get(1));
        }
    }
}
