package com.careerguidance.backend.memory;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.BackgroundWork;
import com.careerguidance.backend.knowledge.EmbeddingClient;
import com.careerguidance.backend.knowledge.KnowledgeBaseImporter;

/**
 * Embeds the items that have no embedding yet with the platform's encoder ({@code nomic-embed-text}, on the server), so that
 * recall can find them by meaning (v2 plan 6.9). It runs as a background job after an item is written or changed, and once after
 * start-up for the items V16 migrated, so no student waits for the encoder and an encoder that is down only delays recall: an
 * item with no embedding is still read into the core of a prompt, and is embedded on the next run.
 *
 * <p>Each row's embedding is made from that row's own text and written back to that row; no student's text reaches another's
 * row. Nothing about an item is logged.
 */
@Component
public class MemoryEmbeddings {

    private static final Logger log = LoggerFactory.getLogger(MemoryEmbeddings.class);

    static final int BATCH = 32;

    private final JdbcTemplate jdbc;
    private final EmbeddingClient embeddings;
    private final BackgroundWork background;

    public MemoryEmbeddings(JdbcTemplate jdbc, EmbeddingClient embeddings, BackgroundWork background) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
        this.background = background;
    }

    /** Queues a run; a run already queued is not queued twice. */
    public void soon() {
        background.submit("embed-memory", this::embedMissing);
    }

    @EventListener(ApplicationReadyEvent.class)
    void afterStart() {
        soon();
    }

    /** Embeds every item still missing an embedding, a batch at a time; the number embedded. */
    public int embedMissing() {
        int done = 0;
        while (true) {
            List<Object[]> rows = jdbc.query("SELECT fact_id, kind, content FROM student_facts WHERE embedding IS NULL "
                    // a locked account (FR-14) gets no background work
                    + "AND user_id NOT IN (SELECT user_id FROM users WHERE deletion_due_at IS NOT NULL) ORDER BY fact_id LIMIT ?", (row, i) -> new Object[] {row.getLong("fact_id"),
                            Memory.Kind.valueOf(row.getString("kind")), row.getString("content")}, BATCH);
            if (rows.isEmpty()) {
                break;
            }
            List<float[]> vectors = embeddings.embed(rows.stream().map(r -> text((Memory.Kind) r[1], (String) r[2])).toList());
            int written = 0;
            for (int i = 0; i < rows.size(); i++) {
                // only if the text is still the one embedded: an edit in between leaves the row for the next run
                written += jdbc.update("UPDATE student_facts SET embedding = CAST(? AS vector) WHERE fact_id = ? AND content = ? "
                        + "AND embedding IS NULL", KnowledgeBaseImporter.vectorLiteral(vectors.get(i)), rows.get(i)[0],
                        rows.get(i)[2]);
            }
            done += written;
            if (rows.size() < BATCH || written == 0) {
                break;
            }
        }
        if (done > 0) {
            log.info("Memory items embedded: {}", done);
        }
        return done;
    }

    /** What is embedded for an item: its kind and its text, so that "my goal" finds goals. */
    public static String text(Memory.Kind kind, String content) {
        return kind.label() + ": " + content;
    }
}
