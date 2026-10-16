package com.careerguidance.backend.cvreview;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.knowledge.ModelUnavailableException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A CV review through Ollama's {@code POST /api/chat}, non-streaming (NFR-10). The model, temperature, thinking, context
 * window and thread count are the chat answers' (Decision 48): the same load options keep one loaded model for both, because a
 * different one makes Ollama reload it (measured 2026-10-10: 82 s, and 122 s back). What is the review's own: the
 * schema in {@code format}, the output cap, and the time limit of the client this is built with.
 */
public class OllamaCvReviewModel implements CvReviewModel {

    private final RestClient http;
    private final GenerationProperties generation;
    private final CvReviewProperties review;

    public OllamaCvReviewModel(RestClient http, GenerationProperties generation, CvReviewProperties review) {
        this.http = http;
        this.generation = generation;
        this.review = review;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatResponse(ChatMessage message, @JsonProperty("done_reason") String doneReason,
            @JsonProperty("prompt_eval_count") Integer promptEvalCount, @JsonProperty("eval_count") Integer evalCount) {
    }

    @Override
    public Reply review(List<ChatMessage> messages, Map<String, Object> schema) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", generation.temperature());
        options.put("num_predict", review.maxTokens());
        options.putAll(generation.loadOptions());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", generation.model());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("think", false);
        body.put("keep_alive", generation.keepAlive());
        body.put("format", schema);
        body.put("options", options);

        ChatResponse response;
        try {
            response = http.post().uri("/api/chat").body(body).retrieve().body(ChatResponse.class);
        } catch (RestClientException e) {
            throw new ModelUnavailableException("the language model " + generation.model() + " did not review", e);
        }
        if (response == null || response.message() == null) {
            throw new ModelUnavailableException("the language model " + generation.model() + " returned no review");
        }
        return new Reply(response.message().content(), response.doneReason(),
                response.promptEvalCount() == null ? 0 : response.promptEvalCount(),
                response.evalCount() == null ? 0 : response.evalCount());
    }
}
