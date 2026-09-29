package com.careerguidance.backend.conversation;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How answers are generated (Decision 48) and how many may be in progress (NFR-11, Decision 38).
 *
 * @param model the locked stack's model (Decision 4)
 * @param temperature Decision 48(b)
 * @param maxTokens the output cap, Decision 35(c) / 48(c): a starting value, tuned from Stage 4's measurements
 * @param contextWindow Decision 48(d): set explicitly, because a prompt that does not fit is silently truncated
 * @param keepAlive how long Ollama keeps the model loaded after an answer, so the next one does not pay a cold load
 * @param connectTimeout how long to wait for a connection before the model counts as unavailable
 * @param timeout how long one answer may take before it counts as failed (G-e point 6); provisional until
 *        NFR-02's harness measures real generation times
 * @param historyExchanges how many earlier question-and-answer pairs of the same conversation the prompt carries
 *        (G-e point 5)
 * @param maxConcurrent answers generated at once, across all students (NFR-11)
 * @param queueDepth answers that may wait for a free slot; beyond that a request is refused at once (NFR-11)
 */
@ConfigurationProperties("app.generation")
public record GenerationProperties(String model, double temperature, int maxTokens, int contextWindow,
        String keepAlive, Duration connectTimeout, Duration timeout, int historyExchanges, int maxConcurrent,
        int queueDepth) {

    public GenerationProperties {
        if (model == null || model.isBlank()) {
            throw new IllegalStateException("app.generation.model is not set.");
        }
        if (maxConcurrent < 1 || queueDepth < 0 || maxTokens < 1 || historyExchanges < 0) {
            throw new IllegalStateException("app.generation: max-concurrent must be at least 1, and max-tokens, "
                    + "queue-depth and history-exchanges must not be negative.");
        }
    }
}
