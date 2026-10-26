package com.careerguidance.backend.conversation;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How answers are generated and how many may be in progress (NFR-11, Decision 38, as Decision 90 and v2 plan 6.1 reshape them).
 * Which model answers, and the time limits, are {@link com.careerguidance.backend.llm.LlmProperties}; what stays here is what
 * the platform asks of any model.
 *
 * @param temperature Decision 48(b)
 * @param maxTokens the output cap of an ordinary chat answer, Decision 35(c) / 48(c); the length limits are relaxed in Sprint 2
 * @param historyExchanges how many earlier question-and-answer pairs of the same conversation the prompt carries
 *        (G-e point 5)
 * @param maxConcurrent model calls in progress at once across all students: a limit the platform sets for its own protection,
 *        no longer the hardware's single slot (v2 plan 6.1, item 1.6)
 * @param queueDepth calls that may wait for a free place; beyond that a request is refused at once (NFR-11)
 */
@ConfigurationProperties("app.generation")
public record GenerationProperties(double temperature, int maxTokens, int historyExchanges, int maxConcurrent,
        int queueDepth) {

    public GenerationProperties {
        if (maxConcurrent < 1 || queueDepth < 0 || maxTokens < 1 || historyExchanges < 0) {
            throw new IllegalStateException("app.generation: max-concurrent must be at least 1, and max-tokens, "
                    + "queue-depth and history-exchanges must not be negative.");
        }
    }
}
