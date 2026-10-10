package com.careerguidance.backend.cvreview;

import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;

/**
 * Sends a CV review's prompt to the language model with the output schema it must follow (Decision 58, R2 and R3). An
 * interface of its own, so no test depends on a running Ollama (AGENTS.md section 8), and so a review's longer limit
 * and its schema never touch the chat answers' client. {@link OllamaCvReviewModel} is the real one.
 */
public interface CvReviewModel {

    /**
     * @param content the model's reply, which the schema shapes as JSON
     * @param doneReason {@code stop} when the model finished, {@code length} when the output cap cut it off
     * @param promptTokens tokens read, for the log line
     * @param generatedTokens tokens written, for the log line
     */
    record Reply(String content, String doneReason, int promptTokens, int generatedTokens) {

        boolean cutOffByCap() {
            return "length".equals(doneReason);
        }
    }

    Reply review(List<ChatMessage> messages, Map<String, Object> schema);
}
