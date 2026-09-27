package com.careerguidance.backend.knowledge;

import java.util.List;

/**
 * Turns text into embedding vectors with the frozen encoder. An interface so no test depends on a
 * running Ollama (AGENTS.md section 8); {@link OllamaEmbeddingClient} is the real implementation.
 */
public interface EmbeddingClient {

    /** One vector per input, in input order. Throws {@link ModelUnavailableException} if the model cannot answer. */
    List<float[]> embed(List<String> texts);
}
