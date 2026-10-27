package com.careerguidance.backend.recommendation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.llm.ChatCompletions;

/**
 * The interest check's model call (Decision 95(a)): a prompt and the JSON schema its reply must follow. An interface so no test calls
 * the hosted model (AGENTS.md section 8). Who the call is for travels in {@link com.careerguidance.backend.llm.LlmCall}, as for every
 * model call.
 */
public interface InterestQuestionModel {

    /** The model's reply, which the schema shapes as JSON. Throws if no usable reply comes back. */
    String complete(List<ChatMessage> messages, Map<String, Object> schema, int maxTokens);

    /** The call through the hosted model's {@code response_format}, as the memory job's and a CV review's are made. */
    final class OpenAiCompatible implements InterestQuestionModel {

        private final ChatCompletions completions;
        private final GenerationProperties generation;

        public OpenAiCompatible(ChatCompletions completions, GenerationProperties generation) {
            this.completions = completions;
            this.generation = generation;
        }

        @Override
        public String complete(List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
            List<Map<String, Object>> wire = messages.stream()
                    .<Map<String, Object>>map(m -> new LinkedHashMap<>(Map.of("role", m.role(), "content", m.content())))
                    .toList();
            return completions.complete(new ChatCompletions.Request(wire, maxTokens, generation.temperature(), "interest_question",
                    schema, null)).content();
        }
    }
}
