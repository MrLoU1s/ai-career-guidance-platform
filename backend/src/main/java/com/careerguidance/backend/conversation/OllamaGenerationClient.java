package com.careerguidance.backend.conversation;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Gemma 4 E4B through Ollama's {@code POST /api/chat}, non-streaming (NFR-10). The settings are Decision 48's:
 * thinking off, the temperature, the output cap, an explicit context window and the CPU thread count.
 */
public class OllamaGenerationClient implements GenerationClient {

    private final RestClient http;
    private final GenerationProperties settings;

    public OllamaGenerationClient(RestClient http, GenerationProperties settings) {
        this.http = http;
        this.settings = settings;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatResponse(ChatMessage message, @JsonProperty("done_reason") String doneReason,
            @JsonProperty("prompt_eval_count") Integer promptEvalCount, @JsonProperty("eval_count") Integer evalCount) {
    }

    @Override
    public Generation generate(List<ChatMessage> messages) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", settings.temperature());
        options.put("num_predict", settings.maxTokens());
        options.putAll(settings.loadOptions());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.model());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("think", false);
        body.put("keep_alive", settings.keepAlive());
        body.put("options", options);

        ChatResponse response;
        try {
            response = http.post().uri("/api/chat").body(body).retrieve().body(ChatResponse.class);
        } catch (RestClientException e) {
            throw new ModelUnavailableException("the language model " + settings.model() + " did not answer", e);
        }
        if (response == null || response.message() == null) {
            throw new ModelUnavailableException("the language model " + settings.model() + " returned no message");
        }
        return new Generation(response.message().content(), response.doneReason(),
                response.promptEvalCount() == null ? 0 : response.promptEvalCount(),
                response.evalCount() == null ? 0 : response.evalCount());
    }

    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    /**
     * The same request with {@code stream: true}: Ollama answers with one JSON object per line, each carrying a piece of the
     * answer, the last carrying {@code done}, the reason it stopped and the token counts. A reply that ends without that
     * last line, or carries an error, is an unavailable model like any other (item B4).
     */
    @Override
    public Generation generate(List<ChatMessage> messages, Consumer<String> onDelta) {
        return generate(messages, onDelta, settings.maxTokens());
    }

    /** As above, under an output cap of {@code maxTokens} instead of the usual one (item X2). */
    @Override
    public Generation generate(List<ChatMessage> messages, Consumer<String> onDelta, int maxTokens) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", settings.temperature());
        options.put("num_predict", maxTokens);
        options.putAll(settings.loadOptions());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.model());
        body.put("messages", messages);
        body.put("stream", true);
        body.put("think", false);
        body.put("keep_alive", settings.keepAlive());
        body.put("options", options);
        try {
            return http.post().uri("/api/chat").body(body).exchange((request, response) -> {
                if (response.getStatusCode().isError()) {
                    throw new ModelUnavailableException("the language model " + settings.model() + " answered "
                            + response.getStatusCode().value());
                }
                StringBuilder text = new StringBuilder();
                String doneReason = null;
                int promptTokens = 0;
                int generatedTokens = 0;
                boolean finished = false;
                try (BufferedReader lines = new BufferedReader(
                        new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = lines.readLine()) != null) {
                        if (line.isBlank()) {
                            continue;
                        }
                        tools.jackson.databind.JsonNode node = JSON.readTree(line);
                        if (node.has("error")) {
                            throw new ModelUnavailableException("the language model " + settings.model()
                                    + " reported an error");
                        }
                        String piece = node.path("message").path("content").asString("");
                        if (!piece.isEmpty()) {
                            text.append(piece);
                            onDelta.accept(piece);
                        }
                        if (node.path("done").asBoolean(false)) {
                            finished = true;
                            doneReason = node.path("done_reason").asString(null);
                            promptTokens = node.path("prompt_eval_count").asInt(0);
                            generatedTokens = node.path("eval_count").asInt(0);
                        }
                    }
                }
                if (!finished) {
                    throw new ModelUnavailableException("the language model " + settings.model()
                            + " stopped before it finished");
                }
                return new Generation(text.toString(), doneReason, promptTokens, generatedTokens);
            });
        } catch (RestClientException | java.io.UncheckedIOException e) {
            throw new ModelUnavailableException("the language model " + settings.model() + " did not answer", e);
        }
    }

    /**
     * A chat request with no messages only loads the model (Ollama's documented preload). It carries the same load
     * options as every answer (context window, threads): different ones would make Ollama reload the model on the
     * first real question.
     */
    @Override
    public void warmUp() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.model());
        body.put("messages", List.of());
        body.put("stream", false);
        body.put("keep_alive", settings.keepAlive());
        body.put("options", settings.loadOptions());
        try {
            http.post().uri("/api/chat").body(body).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw new ModelUnavailableException("the language model " + settings.model() + " could not be loaded", e);
        }
    }
}
