package com.careerguidance.backend.cvreview;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.GenerationClient.ChatMessage;
import com.careerguidance.backend.conversation.GenerationProperties;
import com.careerguidance.backend.llm.ChatCompletions;

/**
 * A CV review through the hosted model's {@code response_format}: the schema is sent as a JSON schema the reply must follow,
 * which is what Ollama's {@code format} did (Decision 58, R2 and R3). The review's own output cap is
 * {@link CvReviewProperties#maxTokens()}. The model, the time limit and the student's budget come from the call's scope
 * ({@link com.careerguidance.backend.llm.LlmCall}, use COACHING), set by the review service.
 */
public class OpenAiCompatibleCvReviewModel implements CvReviewModel {

    private final ChatCompletions completions;
    private final GenerationProperties generation;
    private final CvReviewProperties review;

    public OpenAiCompatibleCvReviewModel(ChatCompletions completions, GenerationProperties generation,
            CvReviewProperties review) {
        this.completions = completions;
        this.generation = generation;
        this.review = review;
    }

    @Override
    public Reply review(List<ChatMessage> messages, Map<String, Object> schema) {
        List<Map<String, Object>> wire = messages.stream()
                .<Map<String, Object>>map(m -> new LinkedHashMap<>(Map.of("role", m.role(), "content", m.content())))
                .toList();
        ChatCompletions.Completion completion = completions.complete(new ChatCompletions.Request(wire, review.maxTokens(),
                generation.temperature(), "cv_review", schema, null));
        return new Reply(completion.content(), completion.finishReason(), completion.promptTokens(),
                completion.completionTokens());
    }
}
