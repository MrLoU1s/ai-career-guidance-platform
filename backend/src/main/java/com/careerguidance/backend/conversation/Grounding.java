package com.careerguidance.backend.conversation;

import java.util.List;

import com.careerguidance.backend.knowledge.RetrievalService.Retrieval;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A grounding record (G-e point 7): which passages an answer was built from, by identifier, with the
 * knowledge-base version that held them. Stored as {@code messages.grounding}; empty for a "not covered"
 * reply. Identifiers, not foreign keys, so an audit can resolve them against the tagged knowledge base
 * even after a document is removed.
 */
public record Grounding(@JsonProperty("kb_version") String kbVersion, List<Passage> passages) {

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
