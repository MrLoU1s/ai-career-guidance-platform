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
 * @param method which ranking the lists use: {@code picture-v3}, the default since Sprint 6B (Decision 102, R-4: one scorer over the
 *        student's picture and each career's), or {@code fused-v2} (Decision 94) or {@code sealed-v1} (Decision 56), both kept so the
 *        freeze can compare them and Chapter 5 can report all three
 * @param rerank Decision 94 option 8: the model re-orders the first careers of a fused list; off unless the freeze shows it helps
 */
@ConfigurationProperties("app.recommender")
public record RecommenderProperties(String baseUrl, Duration connectTimeout, Duration rankTimeout,
        Duration refreshTimeout, Method method, boolean rerank) {

    /** The rankings of the lists. */
    public enum Method {
        SEALED_V1("sealed-v1"), FUSED_V2("fused-v2"), PICTURE_V3("picture-v3");

        private final String label;

        Method(String label) {
            this.label = label;
        }

        /** The name stored with a recommendation and written in the settings. */
        public String label() {
            return label;
        }
    }

    public RecommenderProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("app.recommender.base-url is not set (APP_RECOMMENDER_BASE_URL).");
        }
        baseUrl = baseUrl.strip().replaceAll("/+$", "");
        method = method == null ? Method.PICTURE_V3 : method;
    }
}
