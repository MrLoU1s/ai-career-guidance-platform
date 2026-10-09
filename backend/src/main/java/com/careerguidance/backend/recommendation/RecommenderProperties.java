package com.careerguidance.backend.recommendation;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the recommender service is and how long to wait for it (IR-03). Deployment settings only: what is ranked,
 * and how, is read from {@code curation-rules.json} ({@link RecommenderRules}), never set here.
 *
 * @param baseUrl the recommender; {@code http://recommender:8000} inside Compose
 * @param connectTimeout how long to wait for a connection
 * @param rankTimeout one ranking: one profile embedded and compared with the held careers
 * @param refreshTimeout one refresh: every active career embedded, possibly with the encoder loading cold
 */
@ConfigurationProperties("app.recommender")
public record RecommenderProperties(String baseUrl, Duration connectTimeout, Duration rankTimeout,
        Duration refreshTimeout) {

    public RecommenderProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("app.recommender.base-url is not set (APP_RECOMMENDER_BASE_URL).");
        }
        baseUrl = baseUrl.strip().replaceAll("/+$", "");
    }
}
