package com.careerguidance.backend.cvcoaching;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.llm.ChatCompletions;

/**
 * Coaching's model calls (v2 plan 6.11): one per step, each a prompt and the JSON schema its reply must follow. An interface so no
 * test calls the hosted model (AGENTS.md section 8). Who the call is for travels in {@link com.careerguidance.backend.llm.LlmCall}
 * (use COACHING), so the door masks contact details, checks consent and charges the student's budget.
 */
public interface CoachingModel {

    /** The model's reply, which the schema shapes as JSON; null when the output cap cut it off. Throws if no reply comes back. */
    String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens);

    /** The call through the hosted model's {@code response_format}. */
    final class OpenAiCompatible implements CoachingModel {

        private final ChatCompletions completions;
        private final GenerationProperties generation;

        public OpenAiCompatible(ChatCompletions completions, GenerationProperties generation) {
            this.completions = completions;
            this.generation = generation;
        }

        @Override
        public String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            List<Map<String, Object>> wire = messages.stream()
                    .<Map<String, Object>>map(m -> new LinkedHashMap<>(Map.of("role", m.role(), "content", m.content())))
                    .toList();
            ChatCompletions.Completion done = completions.complete(new ChatCompletions.Request(wire, maxTokens,
                    generation.temperature(), purpose, schema, null));
            return "length".equals(done.finishReason()) ? null : done.content();
        }
    }

    /** A JSON-schema object whose every property is required and which allows no other. */
    static Map<String, Object> object(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }

    static Map<String, Object> array(Map<String, Object> items, int maxItems) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "array");
        schema.put("items", items);
        schema.put("maxItems", maxItems);
        return schema;
    }

    static Map<String, Object> string() {
        return Map.of("type", "string");
    }

    static Map<String, Object> oneOf(List<String> values) {
        return Map.of("type", "string", "enum", values);
    }
}
