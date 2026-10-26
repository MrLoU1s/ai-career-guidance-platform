package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.careerguidance.backend.llm.ChatCompletions;

/**
 * The hosted model through an OpenAI-compatible {@code /chat/completions} (Decision 90; v2 plan 6.1), streaming. Which model,
 * which thinking setting and which student's budget are decided by {@link com.careerguidance.backend.llm.ChatCompletions}
 * from the call's scope; this class only turns the platform's messages and caps into a request and the reply into a
 * {@link Generation}.
 */
public class OpenAiCompatibleGenerationClient implements GenerationClient {

    private final ChatCompletions completions;
    private final GenerationProperties settings;

    public OpenAiCompatibleGenerationClient(ChatCompletions completions, GenerationProperties settings) {
        this.completions = completions;
        this.settings = settings;
    }

    @Override
    public Generation generate(List<ChatMessage> messages) {
        return generation(completions.complete(request(messages, settings.maxTokens())));
    }

    @Override
    public Generation generate(List<ChatMessage> messages, Consumer<String> onDelta) {
        return generate(messages, onDelta, settings.maxTokens());
    }

    @Override
    public Generation generate(List<ChatMessage> messages, Consumer<String> onDelta, int maxTokens) {
        return generation(completions.stream(request(messages, maxTokens), onDelta));
    }

    private ChatCompletions.Request request(List<ChatMessage> messages, int maxTokens) {
        List<Map<String, Object>> wire = messages.stream()
                .<Map<String, Object>>map(m -> new java.util.LinkedHashMap<>(Map.of("role", m.role(), "content", m.content())))
                .toList();
        return new ChatCompletions.Request(wire, maxTokens, settings.temperature(), null, null, null);
    }

    private static Generation generation(ChatCompletions.Completion completion) {
        return new Generation(completion.content(), completion.finishReason(), completion.promptTokens(),
                completion.completionTokens(), completion.cachedTokens());
    }
}
