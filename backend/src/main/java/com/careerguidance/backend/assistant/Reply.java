package com.careerguidance.backend.assistant;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.careerguidance.backend.conversation.Grounding;

/**
 * What a turn answers with: the text to show, the record of what it was built from, what the assistant noted about the
 * turn (its intent, how it was found, the career in focus) and the conversation's state after it. A not-covered reply
 * carries an empty grounding record, as it always has. {@code meta} and {@code state} hold none of the student's text;
 * they are stored with the assistant's message and the conversation.
 *
 * @param state the conversation state to store; null leaves it as it was
 * @param trace the tool rounds the answer was built with, stored with it so a later turn can replay them (Decision 92(c)); empty
 *        for a reply no tool built
 */
public record Reply(String text, Grounding grounding, Map<String, Object> meta, ConversationState state,
        List<Map<String, Object>> trace) {

    public Reply {
        trace = trace == null ? List.of() : List.copyOf(trace);
    }

    public Reply(String text, Grounding grounding, Map<String, Object> meta, ConversationState state) {
        this(text, grounding, meta, state, List.of());
    }

    public Reply(String text, Grounding grounding) {
        this(text, grounding, Map.of(), null);
    }

    /** The same reply with the given notes added to its own. */
    Reply withMeta(Map<String, Object> more) {
        Map<String, Object> all = new LinkedHashMap<>(meta);
        all.putAll(more);
        return new Reply(text, grounding, Collections.unmodifiableMap(all), state, trace);
    }

    Reply withState(ConversationState newState) {
        return new Reply(text, grounding, meta, newState, trace);
    }

    /** The same reply with other text, for a flow that tidies what the model wrote before the checks and the storage. */
    Reply withText(String newText) {
        return new Reply(newText, grounding, meta, state, trace);
    }

    /** The same reply with other grounding, for a flow that rebuilds the text and so the citations it records. */
    Reply withGrounding(Grounding newGrounding) {
        return new Reply(text, newGrounding, meta, state, trace);
    }
}
