package com.careerguidance.backend.conversation;

import java.util.List;

/**
 * Sends a grounded prompt to the language model and returns its answer (IR-02). An interface so no test depends on the
 * hosted model (AGENTS.md section 8); {@link OpenAiCompatibleGenerationClient} is the real one. Who the call is for and what it
 * is for travel in {@link com.careerguidance.backend.llm.LlmCall}, not in these signatures.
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
     * @param cachedTokens how many of the tokens read the provider already held from an earlier call
     */
    record Generation(String content, String doneReason, int promptTokens, int generatedTokens, int cachedTokens) {

        public Generation(String content, String doneReason, int promptTokens, int generatedTokens) {
            this(content, doneReason, promptTokens, generatedTokens, 0);
        }

        boolean cutOffByCap() {
            return "length".equals(doneReason);
        }
    }

    /** Throws {@link com.careerguidance.backend.knowledge.ModelUnavailableException} if no usable answer comes back. */
    Generation generate(List<ChatMessage> messages);

    /**
     * As {@link #generate(List)}, handing each piece of the answer to {@code onDelta} as the model writes it (item B4).
     * The returned {@link Generation} holds the whole text. A client that cannot stream gives the whole answer as one
     * piece, so a stub in a test needs nothing more.
     */
    default Generation generate(List<ChatMessage> messages, java.util.function.Consumer<String> onDelta) {
        Generation generation = generate(messages);
        if (generation.content() != null && !generation.content().isEmpty()) {
            onDelta.accept(generation.content());
        }
        return generation;
    }

    /**
     * As {@link #generate(List, java.util.function.Consumer)} under an output cap of {@code maxTokens}, for an answer that
     * may run longer than the usual one ("Tell me more", item X2). A client that has no cap of its own to change ignores it.
     */
    default Generation generate(List<ChatMessage> messages, java.util.function.Consumer<String> onDelta, int maxTokens) {
        return generate(messages, onDelta);
    }
}
