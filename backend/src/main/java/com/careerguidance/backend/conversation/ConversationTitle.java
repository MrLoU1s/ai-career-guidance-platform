package com.careerguidance.backend.conversation;

/**
 * The label a conversation carries in the student's list (Figure 4.11; Decision 53, D2): the first question they
 * asked in it, with white space collapsed and cut at a word boundary to at most {@value #MAX_CHARACTERS}
 * characters. Computed on read from the stored message: no column, no model call.
 */
final class ConversationTitle {

    static final int MAX_CHARACTERS = 60;

    private ConversationTitle() {
    }

    static String of(String question) {
        String text = question.strip().replaceAll("\\s+", " ");
        if (text.codePointCount(0, text.length()) <= MAX_CHARACTERS) {
            return text;
        }
        // The index just past the 60th character (counted in code points, so no character is ever split).
        int end = text.offsetByCodePoints(0, MAX_CHARACTERS);
        // Cut where a word ends: at the end itself if the next character is a space, else at the last space before it.
        int cut = text.charAt(end) == ' ' ? end : text.lastIndexOf(' ', end - 1);
        if (cut <= 0) {
            cut = end; // one word longer than the limit
        }
        return text.substring(0, cut).stripTrailing() + "…";
    }
}
