package com.careerguidance.backend.conversation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A career question (FR-03 input). The length limit is a derived bound, not a specified one: long enough for any
 * real question, short enough that one request cannot fill the model's context window.
 */
public record AskRequest(
        @NotBlank(message = "Type a question.")
        @Size(max = AskRequest.MAX_LENGTH, message = "A question can be at most " + AskRequest.MAX_LENGTH + " characters.")
        String question,
        Boolean more,
        Boolean rewrite) {

    public AskRequest(String question) {
        this(question, null, null);
    }

    public AskRequest(String question, Boolean more) {
        this(question, more, null);
    }

    /** Whether the student pressed "Show me a stronger version" in a practice interview (Decision 83(e)): the server stores its own words. */
    public boolean isRewrite() {
        return Boolean.TRUE.equals(rewrite);
    }

    /** Whether the student pressed "Tell me more" (item X2): the server then stores and uses its own fixed words. */
    public boolean isMore() {
        return Boolean.TRUE.equals(more);
    }

    static final int MAX_LENGTH = 2000;
}
