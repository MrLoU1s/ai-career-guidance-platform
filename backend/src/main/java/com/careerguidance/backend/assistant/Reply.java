package com.careerguidance.backend.assistant;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.careerguidance.backend.conversation.Grounding;

/**
 * What a turn answers with: the text to show, the record of what it was built from, and what the assistant noted about
 * the turn (its intent, how it was found, the flow). A not-covered reply carries an empty grounding record, as it
 * always has. {@code meta} holds none of the student's text and is stored with the assistant's message.
 */
public record Reply(String text, Grounding grounding, Map<String, Object> meta) {

    public Reply(String text, Grounding grounding) {
        this(text, grounding, Map.of());
    }

    /** The same reply with the given notes added to its own. */
    Reply withMeta(Map<String, Object> more) {
        Map<String, Object> all = new LinkedHashMap<>(meta);
        all.putAll(more);
        return new Reply(text, grounding, Collections.unmodifiableMap(all));
    }
}
