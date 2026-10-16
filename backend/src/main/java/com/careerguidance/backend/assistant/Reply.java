package com.careerguidance.backend.assistant;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.careerguidance.backend.conversation.Grounding;

/**
 * What a turn answers with: the text to show, the record of what it was built from, what the assistant noted about the
 * turn (its intent, how it was found, the career in focus) and the conversation's state after it. A not-covered reply
 * carries an empty grounding record, as it always has. {@code meta} and {@code state} hold none of the student's text;
 * they are stored with the assistant's message and the conversation.
 *
 * @param state the conversation state to store; null leaves it as it was
 */
public record Reply(String text, Grounding grounding, Map<String, Object> meta, ConversationState state) {

    public Reply(String text, Grounding grounding) {
        this(text, grounding, Map.of(), null);
    }

    /** The same reply with the given notes added to its own. */
    Reply withMeta(Map<String, Object> more) {
        Map<String, Object> all = new LinkedHashMap<>(meta);
        all.putAll(more);
        return new Reply(text, grounding, Collections.unmodifiableMap(all), state);
    }

    Reply withState(ConversationState newState) {
        return new Reply(text, grounding, meta, newState);
    }
}
