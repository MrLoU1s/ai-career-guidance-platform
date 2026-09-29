package com.careerguidance.backend.conversation;

import java.util.List;

/**
 * Sends a grounded prompt to the language model and returns its answer (IR-02). An interface so no test
 * depends on a running Ollama (AGENTS.md section 8); {@link OllamaGenerationClient} is the real one.
 */
public interface GenerationClient {

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record ChatMessage(String role, String content) {

        static ChatMessage system(String content) {
            return new ChatMessage("system", content);
        }

        static ChatMessage user(String content) {
            return new ChatMessage("user", content);
        }

        static ChatMessage assistant(String content) {
            return new ChatMessage("assistant", content);
        }
    }

    /**
     * @param content the answer text
     * @param doneReason why generation stopped: {@code stop} when the model finished, {@code length} when the
     *        output cap cut it off
     * @param promptTokens tokens read, for the latency record
     * @param generatedTokens tokens written, for the latency record
     */
    record Generation(String content, String doneReason, int promptTokens, int generatedTokens) {

        boolean cutOffByCap() {
            return "length".equals(doneReason);
        }
    }

    /** Throws {@link com.careerguidance.backend.knowledge.ModelUnavailableException} if no usable answer comes back. */
    Generation generate(List<ChatMessage> messages);

    /** Loads the model into memory without answering anything, so no student pays for the cold load. */
    default void warmUp() {
    }
}
