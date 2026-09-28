package com.careerguidance.backend.knowledge;

/** The passage store cannot answer (never loaded, say). Distinct from "not covered", which is a real answer. */
public class KnowledgeBaseUnavailableException extends RuntimeException {

    public KnowledgeBaseUnavailableException(String message) {
        super(message);
    }
}
