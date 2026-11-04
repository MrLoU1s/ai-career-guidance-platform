package com.careerguidance.backend.llm;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.careerguidance.backend.knowledge.ModelUnavailableException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One OpenAI-compatible {@code POST /chat/completions}, the single door the platform's text generation goes through
 * (v2 plan 6.1). Whatever the caller asks, this class:
 * <ul>
 * <li>masks every message with {@link OutboundRedactor} first, so no contact detail reaches the provider;
 * <li>refuses a student who has not agreed to the current consent statement ({@link ConsentGate}), checks the daily budgets
 * before the call and records the tokens after it ({@link UsageLedger});
 * <li>chooses the model, the thinking setting and the time limit for the call's use ({@link LlmCall});
 * <li>turns every failure into a {@link ModelUnavailableException} that names a status, never the prompt.
 * </ul>
 * It carries the plumbing for tools ({@link Request#tools}) and for schema-shaped output ({@link Request#responseSchema})
 * even where the first sprint uses only the second. Chat Completions only: the Responses API stores what it is sent by
 * default, so it is not used (v2 plan 6.1).
 */
public class ChatCompletions {

    private static final Logger log = LoggerFactory.getLogger(ChatCompletions.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A tool the model asked to run; {@code arguments} is the JSON text it wrote. */
    public record ToolCall(String id, String name, String arguments) {
    }

    /**
     * @param messages chat-completions messages: {@code role} and {@code content} (a string, or a list of text and image parts)
     * @param maxTokens the cap on what the model writes, or null for the provider's default
     * @param temperature or null to leave it to the provider
     * @param schemaName and {@code responseSchema}: a JSON schema the reply must follow, or null for free text
     * @param tools function definitions the model may call, or null
     */
    public record Request(List<Map<String, Object>> messages, Integer maxTokens, Double temperature, String schemaName,
            Map<String, Object> responseSchema, List<Map<String, Object>> tools) {
    }

    /** @param finishReason {@code stop}, {@code length} (the cap cut it off) or {@code tool_calls} */
    public record Completion(String content, String finishReason, int promptTokens, int cachedTokens, int completionTokens,
            List<ToolCall> toolCalls) {
    }

    private final Map<LlmUse, RestClient> clients;
    private final LlmProperties settings;
    private final UsageLedger ledger;
    private final ConsentGate consent;

    public ChatCompletions(Map<LlmUse, RestClient> clients, LlmProperties settings, UsageLedger ledger, ConsentGate consent) {
        this.clients = clients;
        this.settings = settings;
        this.ledger = ledger;
        this.consent = consent;
    }

    /** Before any call that is for a student: they must have agreed to the current statement, and the budgets must have room. */
    private void admit(LlmCall.Scope scope) {
        if (scope.userId() != null) {
            consent.require(scope.userId());
        }
        ledger.checkBudget(scope.userId());
    }

    /** The whole reply at once. */
    public Completion complete(Request request) {
        LlmCall.Scope scope = LlmCall.current();
        Map<String, Object> body = body(request, scope, false);
        String model = (String) body.get("model");
        admit(scope);
        StopSignal.check("");
        String raw;
        try {
            raw = clients.get(scope.use()).post().uri("/chat/completions").headers(h -> headers(h, scope)).body(body)
                    .retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            throw unavailable(model, e);
        } catch (RestClientException e) {
            throw new ModelUnavailableException("the language model " + model + " did not answer", e);
        }
        if (raw == null || raw.isBlank()) {
            throw new ModelUnavailableException("the language model " + model + " returned nothing");
        }
        JsonNode root = JSON.readTree(raw);
        JsonNode choice = root.path("choices").path(0);
        if (choice.isMissingNode()) {
            throw new ModelUnavailableException("the language model " + model + " returned no choice");
        }
        JsonNode message = choice.path("message");
        Completion completion = completion(message.path("content").asString(""), choice.path("finish_reason").asString(null),
                root.path("usage"), toolCalls(message.path("tool_calls")));
        recorded(scope, model, completion);
        return completion;
    }

    /**
     * The reply as the model writes it, each piece of text handed to {@code onDelta}. The returned completion holds all of it.
     * A stream that ends without a finish reason is an unavailable model, like any other cut connection.
     */
    public Completion stream(Request request, Consumer<String> onDelta) {
        LlmCall.Scope scope = LlmCall.current();
        Map<String, Object> body = body(request, scope, true);
        String model = (String) body.get("model");
        admit(scope);
        StopSignal.check("");
        Completion completion;
        try {
            completion = clients.get(scope.use()).post().uri("/chat/completions").headers(h -> headers(h, scope)).body(body)
                    .exchange((req, response) -> {
                        if (response.getStatusCode().isError()) {
                            throw new ModelUnavailableException("the language model " + model + " answered "
                                    + response.getStatusCode().value());
                        }
                        return read(response.getBody(), model, onDelta);
                    });
        } catch (RuntimeException e) {
            StopSignal.Stopped stopped = StopSignal.in(e);
            if (stopped != null) {
                // the provider reports usage only at a stream's end; a stopped one is counted by estimate (E3 plan §6)
                estimated(scope, model, body, stopped.written());
                throw stopped;
            }
            if (e instanceof RestClientResponseException response) {
                throw unavailable(model, response);
            }
            if (e instanceof RestClientException || e instanceof java.io.UncheckedIOException) {
                throw new ModelUnavailableException("the language model " + model + " did not answer", e);
            }
            throw e;
        }
        recorded(scope, model, completion);
        return completion;
    }

    /** About this many characters make a token of the prompt, as the conversation's own estimate counts them (TurnHistory). */
    static final double PROMPT_CHARS_PER_TOKEN = 3.5;

    /** About this many characters make a written token, for a stopped answer (E3 plan §6). */
    static final double WRITTEN_CHARS_PER_TOKEN = 4.0;

    private void estimated(LlmCall.Scope scope, String model, Map<String, Object> body, String written) {
        int in = (int) Math.ceil(String.valueOf(body.get("messages")).length() / PROMPT_CHARS_PER_TOKEN);
        int out = (int) Math.ceil(written.length() / WRITTEN_CHARS_PER_TOKEN);
        ledger.recordEstimate(scope.userId(), scope.use(), model, in, out);
    }

    private Completion read(java.io.InputStream stream, String model, Consumer<String> onDelta) {
        StringBuilder text = new StringBuilder();
        String finish = null;
        JsonNode usage = null;
        Map<Integer, String[]> calls = new TreeMap<>();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                // the student's Stop closes the connection at once, keeping what was written (E3 plan §6)
                StopSignal.check(text);
                // a line that is not data is a keep-alive comment or a blank separator
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).strip();
                if (data.isEmpty()) {
                    continue;
                }
                if (data.equals("[DONE]")) {
                    break;
                }
                JsonNode chunk = JSON.readTree(data);
                if (chunk.has("error")) {
                    throw new ModelUnavailableException("the language model " + model + " reported an error");
                }
                if (chunk.path("usage").isObject()) {
                    usage = chunk.path("usage");
                }
                JsonNode choice = chunk.path("choices").path(0);
                JsonNode delta = choice.path("delta");
                String piece = delta.path("content").asString("");
                if (!piece.isEmpty()) {
                    text.append(piece);
                    onDelta.accept(piece);
                }
                for (JsonNode call : delta.path("tool_calls")) {
                    String[] slot = calls.computeIfAbsent(call.path("index").asInt(0), i -> new String[] { "", "", "" });
                    slot[0] = call.path("id").asString(slot[0]);
                    slot[1] += call.path("function").path("name").asString("");
                    slot[2] += call.path("function").path("arguments").asString("");
                }
                String reason = choice.path("finish_reason").asString(null);
                if (reason != null) {
                    finish = reason;
                }
            }
        } catch (java.io.IOException e) {
            throw new ModelUnavailableException("the language model " + model + " stopped before it finished", e);
        }
        if (finish == null) {
            throw new ModelUnavailableException("the language model " + model + " stopped before it finished");
        }
        List<ToolCall> toolCalls = new ArrayList<>();
        calls.values().forEach(slot -> toolCalls.add(new ToolCall(slot[0], slot[1], slot[2])));
        return completion(text.toString(), finish, usage == null ? JSON.createObjectNode() : usage, toolCalls);
    }

    private static Completion completion(String content, String finish, JsonNode usage, List<ToolCall> toolCalls) {
        return new Completion(content, finish, usage.path("prompt_tokens").asInt(0),
                usage.path("prompt_tokens_details").path("cached_tokens").asInt(0), usage.path("completion_tokens").asInt(0),
                toolCalls);
    }

    private static List<ToolCall> toolCalls(JsonNode node) {
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : node) {
            calls.add(new ToolCall(call.path("id").asString(""), call.path("function").path("name").asString(""),
                    call.path("function").path("arguments").asString("")));
        }
        return calls;
    }

    private void recorded(LlmCall.Scope scope, String model, Completion completion) {
        ledger.record(scope.userId(), scope.use(), model, completion.promptTokens(), completion.cachedTokens(),
                completion.completionTokens());
    }

    Map<String, Object> body(Request request, LlmCall.Scope scope, boolean streaming) {
        List<Map<String, Object>> messages = new ArrayList<>();
        for (Map<String, Object> message : request.messages()) {
            messages.add(OutboundRedactor.redactMessage(message));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.modelFor(scope.use()));
        body.put("messages", messages);
        if (request.temperature() != null) {
            body.put("temperature", request.temperature());
        }
        if (request.maxTokens() != null) {
            body.put("max_tokens", request.maxTokens());
        }
        String effort = settings.effortFor(scope.use());
        if (effort != null) {
            body.put("reasoning_effort", effort);
        }
        if (request.responseSchema() != null) {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("name", request.schemaName() == null ? "reply" : request.schemaName());
            schema.put("schema", request.responseSchema());
            schema.put("strict", true);
            body.put("response_format", Map.of("type", "json_schema", "json_schema", schema));
        }
        if (request.tools() != null && !request.tools().isEmpty()) {
            body.put("tools", request.tools());
        }
        if (streaming) {
            body.put("stream", true);
            body.put("stream_options", Map.of("include_usage", true));
        }
        return body;
    }

    private void headers(org.springframework.http.HttpHeaders headers, LlmCall.Scope scope) {
        headers.setBearerAuth(settings.apiKey() == null ? "" : settings.apiKey());
        if (scope.userId() != null) {
            // Keeps one student's calls on one replica so the provider's prompt cache is reused. A salted hash, so the header
            // carries no account number.
            headers.set("x-session-affinity", affinity(scope.userId()));
        }
    }

    private String affinity(long userId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((settings.apiKey() + ":" + userId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A provider error, logged with its status and its own short message and never the prompt. */
    private static ModelUnavailableException unavailable(String model, RestClientResponseException e) {
        String detail = "";
        try {
            detail = JSON.readTree(e.getResponseBodyAsString()).path("error").path("message").asString("");
        } catch (RuntimeException ignored) {
            // not JSON; the status alone is enough
        }
        if (detail.length() > 160) {
            detail = detail.substring(0, 160);
        }
        log.warn("The language model {} answered {}{}", model, e.getStatusCode().value(), detail.isEmpty() ? "" : ": " + detail);
        return new ModelUnavailableException("the language model " + model + " answered " + e.getStatusCode().value(), e);
    }
}
