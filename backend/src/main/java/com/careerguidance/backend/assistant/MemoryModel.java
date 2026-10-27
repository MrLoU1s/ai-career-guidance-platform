package com.careerguidance.backend.assistant;

import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;

/**
 * The background memory job's model call (v2 plan 6.9; Decision 93): a prompt and the JSON schema its reply must follow. An
 * interface of its own so no test calls the hosted model (AGENTS.md section 8); {@link OpenAiCompatibleMemoryModel} is the real
 * one. Who the call is for travels in {@link com.careerguidance.backend.llm.LlmCall}, as for every model call.
 */
public interface MemoryModel {

    /** The model's reply, which the schema shapes as JSON. Throws if no usable reply comes back. */
    String complete(List<ChatMessage> messages, Map<String, Object> schema);
}
