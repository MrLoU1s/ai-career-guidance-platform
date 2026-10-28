package com.careerguidance.backend.recommendation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.llm.ChatCompletions;

/**
 * The recommendations' model calls (Decision 94 options 6 and 8): a prompt and the JSON schema its reply must follow. An interface so
 * no test calls the hosted model (AGENTS.md section 8). Who the call is for travels in {@link com.careerguidance.backend.llm.LlmCall},
 * as for every model call, so the door masks, checks consent and charges the student's budget.
 */
public interface RecommendationModel {

    /** The model's reply, which the schema shapes as JSON. Throws if no usable reply comes back. */
    String complete(String purpose, List<ChatMessage> messages, Map<String, Object> schema, int maxTokens);

    /** The call through the hosted model's {@code response_format}, as the interest check's is made. */
    final class OpenAiCompatible implements RecommendationModel {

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
            return completions.complete(new ChatCompletions.Request(wire, maxTokens, generation.temperature(), purpose, schema, null))
                    .content();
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
}
