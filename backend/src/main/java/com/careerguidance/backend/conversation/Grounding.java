package com.careerguidance.backend.conversation;

import java.util.List;

import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A grounding record (G-e point 7): which passages an answer was built from, by identifier, with the
 * knowledge-base version that held them. Stored as {@code messages.grounding}; empty for a "not covered"
 * reply. Identifiers, not foreign keys, so an audit can resolve them against the tagged knowledge base
 * even after a document is removed.
 *
 * <p>An answer built from the platform's own data rather than from passages records the tool that built it, like one
 * built from passages (Decision 64; G-e point 7). A record stored before tools existed has none.
 */
public record Grounding(@JsonProperty("kb_version") String kbVersion, List<Passage> passages, List<ToolUse> tools) {

    @JsonCreator
    public Grounding {
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    public Grounding(String kbVersion, List<Passage> passages) {
        this(kbVersion, passages, List.of());
    }

    /** A tool's result an answer was built from: which tool, the dataset version it read, and the careers it named. */
    public record ToolUse(String tool, @JsonProperty("dataset_version") String datasetVersion,
            @JsonProperty("career_ids") List<String> careerIds) {
    }

    public record Passage(@JsonProperty("passage_id") String passageId, @JsonProperty("document_id") String documentId,
            int rank, double similarity) {
    }

    public static Grounding of(Retrieval retrieval) {
        return new Grounding(retrieval.kbVersion(), retrieval.passages().stream()
                .map(p -> new Passage(p.passageKey(), p.documentId(), p.rank(), p.similarity()))
                .toList());
    }

    /** Document identifiers in rank order, each once: what the "Retrieved from:" line names. */
    List<String> documents() {
        return passages.stream().map(Passage::documentId).distinct().toList();
    }
}
