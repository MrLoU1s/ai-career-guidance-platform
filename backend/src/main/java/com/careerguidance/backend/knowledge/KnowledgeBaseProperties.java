package com.careerguidance.backend.knowledge;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param datasetsDir the repository's {@code datasets/} folder, mounted read-only into the container
 *        ({@code APP_DATASETS_DIR}); the single deployed copy of the curated artifacts (Decision 28)
 * @param importOnStartup whether the backend brings {@code kb_passages} up to the documents' version when
 *        it starts; off in tests, which import explicitly with a stubbed encoder
 */
@ConfigurationProperties("app.knowledge-base")
public record KnowledgeBaseProperties(Path datasetsDir, boolean importOnStartup) {

    public KnowledgeBaseProperties {
        if (datasetsDir == null) {
            throw new IllegalStateException("app.knowledge-base.datasets-dir is not set (APP_DATASETS_DIR).");
        }
    }
}
