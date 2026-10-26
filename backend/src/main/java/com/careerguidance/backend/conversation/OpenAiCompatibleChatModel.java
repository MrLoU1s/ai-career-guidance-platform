package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.careerguidance.backend.llm.ChatCompletions;

/**
 * The tool loop's round through the platform's one door to the hosted model (Decision 90; Decision 92(a)), streaming. The door
 * chooses the model and thinking setting for the call's use, masks every message, checks consent and budgets, and records the
 * tokens; this class only turns a round into a request and the reply back into a {@link ChatModel.Round}.
 */
public class OpenAiCompatibleChatModel implements ChatModel {

    private final ChatCompletions completions;
    private final GenerationProperties settings;

    public OpenAiCompatibleChatModel(ChatCompletions completions, GenerationProperties settings) {
        this.completions = completions;
        this.settings = settings;
    }

    @Override
    public Round round(List<Map<String, Object>> messages, List<Map<String, Object>> tools, int maxTokens, Consumer<String> onDelta) {
        ChatCompletions.Completion completion = completions.stream(new ChatCompletions.Request(messages, maxTokens,
                settings.temperature(), null, null, tools == null || tools.isEmpty() ? null : tools), onDelta);
        return new Round(completion.content(), completion.finishReason(), completion.toolCalls().stream()
                .map(call -> new ToolCall(call.id(), call.name(), call.arguments())).toList(), completion.promptTokens(),
                completion.cachedTokens(), completion.completionTokens());
    }
}
