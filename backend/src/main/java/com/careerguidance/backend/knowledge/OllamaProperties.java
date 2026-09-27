package com.careerguidance.backend.knowledge;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the model server is and how long to wait for it (IR-02). Deployment settings only: which
 * models to use is read from {@code curation-rules.json}, never set here.
 *
 * @param baseUrl the Ollama server; {@code http://ollama:11434} inside Compose
 * @param connectTimeout how long to wait for a connection before reporting the model unavailable
 * @param embedTimeout how long one embedding request may take, including a cold model load
 */
@ConfigurationProperties("app.ollama")
public record OllamaProperties(String baseUrl, Duration connectTimeout, Duration embedTimeout) {

    public OllamaProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("app.ollama.base-url is not set (APP_OLLAMA_BASE_URL).");
        }
        baseUrl = baseUrl.strip().replaceAll("/+$", "");
    }
}
