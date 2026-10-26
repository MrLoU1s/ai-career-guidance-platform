package com.careerguidance.backend.conversation;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One round of the assistant's tool loop (Decision 92(a); v2 plan 6.5): the conversation so far and the tools the model may call,
 * and back either an answer or the tool calls the model asked for. An interface so no test calls the hosted model (AGENTS.md
 * section 8); {@link OpenAiCompatibleChatModel} is the real one, through {@link com.careerguidance.backend.llm.ChatCompletions},
 * which masks, checks consent and budgets, and records the tokens. Who the call is for travels in
 * {@link com.careerguidance.backend.llm.LlmCall}, as for {@link GenerationClient}.
 */
public interface ChatModel {

    /** A tool the model asked to run: the provider's id for the call, the tool's name and the JSON text of its arguments. */
    record ToolCall(String id, String name, String arguments) {
    }

    /**
     * @param content what the model wrote; empty when it only called tools
     * @param finishReason {@code stop}, {@code length} (the cap cut it off) or {@code tool_calls}
     * @param toolCalls the tools it asked for, in order; empty for an answer
     */
    record Round(String content, String finishReason, List<ToolCall> toolCalls, int promptTokens, int cachedTokens,
            int completionTokens) {

        public Round {
            content = content == null ? "" : content;
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        }

        /** An answer with no tool call, for tests and stubs. */
        public static Round answer(String content) {
            return new Round(content, "stop", List.of(), 0, 0, 0);
        }

        /** A round that only asks for tools, for tests and stubs. */
        public static Round calls(ToolCall... calls) {
            return new Round("", "tool_calls", List.of(calls), 0, 0, 0);
        }

        public boolean callsTools() {
            return !toolCalls.isEmpty();
        }
    }

    /**
     * Throws {@link com.careerguidance.backend.knowledge.ModelUnavailableException} if no usable round comes back.
     *
     * @param messages chat-completions messages: {@code role} and {@code content}, and for an earlier round {@code tool_calls} on an
     *        assistant message and {@code tool_call_id} on a tool message
     * @param tools the function definitions the model may call; empty for none
     * @param onDelta told each piece of text as the model writes it
     */
    Round round(List<Map<String, Object>> messages, List<Map<String, Object>> tools, int maxTokens, Consumer<String> onDelta);
}
