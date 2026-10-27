package com.careerguidance.backend.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.llm.ChatCompletions;

/**
 * The memory job's call through the hosted model's {@code response_format}, the way a CV review is made: the schema is sent as a
 * strict JSON schema. The model, the time limit and the student's budget come from the call's scope (use BACKGROUND), and the
 * message passes {@code OutboundRedactor} inside {@link ChatCompletions} like every other.
 */
@Component
public class OpenAiCompatibleMemoryModel implements MemoryModel {

    /** The reply's cap: a summary, up to five items, a greeting and three questions. */
    static final int MAX_TOKENS = 1500;

    private final ChatCompletions completions;
    private final GenerationProperties generation;

    public OpenAiCompatibleMemoryModel(ChatCompletions completions, GenerationProperties generation) {
        this.completions = completions;
        this.generation = generation;
    }

    @Override
    public String complete(List<ChatMessage> messages, Map<String, Object> schema) {
        List<Map<String, Object>> wire = messages.stream()
                .<Map<String, Object>>map(m -> new LinkedHashMap<>(Map.of("role", m.role(), "content", m.content())))
                .toList();
        return completions.complete(new ChatCompletions.Request(wire, MAX_TOKENS, generation.temperature(), "memory", schema, null))
                .content();
    }
}
