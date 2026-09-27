package com.careerguidance.backend.knowledge;

import java.util.List;
import java.util.Map;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Ollama's {@code POST /api/embed}, the same endpoint and defaults the retrieval configuration was
 * measured with ({@code tools/eval_selection.py}): the raw text with no task prefix, truncation left
 * at Ollama's default, and the vectors L2-normalised by Ollama itself.
 */
public class OllamaEmbeddingClient implements EmbeddingClient {

    private final RestClient http;
    private final String model;

    public OllamaEmbeddingClient(RestClient http, String model) {
        this.http = http;
        this.model = model;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EmbedResponse(float[][] embeddings) {
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        EmbedResponse response;
        try {
            response = http.post()
                    .uri("/api/embed")
                    .body(Map.of("model", model, "input", texts))
                    .retrieve()
                    .body(EmbedResponse.class);
        } catch (RestClientException e) {
            throw new ModelUnavailableException("the embedding model " + model + " did not answer", e);
        }
        if (response == null || response.embeddings() == null || response.embeddings().length != texts.size()) {
            throw new ModelUnavailableException("the embedding model " + model + " returned "
                    + (response == null || response.embeddings() == null ? "no" : response.embeddings().length)
                    + " vectors for " + texts.size() + " inputs");
        }
        return List.of(response.embeddings());
    }
}
