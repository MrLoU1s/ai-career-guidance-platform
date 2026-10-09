package com.careerguidance.backend.knowledge;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param datasetsDir the repository's {@code datasets/} folder, mounted read-only into the container
 *        ({@code APP_DATASETS_DIR}); the single deployed copy of the curated artifacts (Decision 28)
 */
@ConfigurationProperties("app.knowledge-base")
public record KnowledgeBaseProperties(Path datasetsDir) {

    public KnowledgeBaseProperties {
        if (datasetsDir == null) {
            throw new IllegalStateException("app.knowledge-base.datasets-dir is not set (APP_DATASETS_DIR).");
        }
    }
}
