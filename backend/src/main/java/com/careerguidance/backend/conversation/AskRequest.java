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
        Boolean more) {

    public AskRequest(String question) {
        this(question, null);
    }

    /** Whether the student pressed "Tell me more" (item X2): the server then stores and uses its own fixed words. */
    public boolean isMore() {
        return Boolean.TRUE.equals(more);
    }

    static final int MAX_LENGTH = 2000;
}
