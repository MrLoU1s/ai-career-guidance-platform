package com.careerguidance.backend.conversation;

import com.careerguidance.backend.conversation.GenerationClient.Generation;

/**
 * The "Validate response" step of Figure 4.4: a basic sanity check, not a groundedness classifier
 * (conformance-audit item #4; G-e point 6). The answer must be non-empty, well-formed text within the cap.
 * An answer the cap cut off is trimmed back to where it last ended cleanly (Decision 48(c)).
 */
public final class AnswerCheck {

    private AnswerCheck() {
    }

    /** The answer to store and return; throws {@link AnswerUnavailableException} if there is none. */
    public static String accept(Generation generation) {
        String text = generation.content() == null ? "" : generation.content().strip();
        if (generation.cutOffByCap()) {
            text = trimToLastCompleteEnd(text);
        }
        if (text.isEmpty() || text.codePoints().noneMatch(Character::isLetter)) {
            throw new AnswerUnavailableException("the model's answer failed the sanity check");
        }
        return text;
    }

    /**
     * Cuts a capped answer back to the later of its last sentence end ({@code . ! ?}, with any closing quote,
     * bracket or emphasis mark after it) and its last line break, so a half-written sentence or list item is
     * dropped. Nothing complete left means an empty string.
     */
    static String trimToLastCompleteEnd(String text) {
        int end = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') {
                int j = i + 1;
                while (j < text.length() && "\"')]*_".indexOf(text.charAt(j)) >= 0) {
                    j++;
                }
                if (j == text.length() || Character.isWhitespace(text.charAt(j))) {
                    end = Math.max(end, j);
                }
            } else if (c == '\n') {
                end = Math.max(end, i);
            }
        }
        return end < 0 ? "" : text.substring(0, end).strip();
    }
}
