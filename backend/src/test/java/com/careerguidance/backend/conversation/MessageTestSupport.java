package com.careerguidance.backend.conversation;

import java.time.Instant;
import java.util.Map;

/** Lets tests outside this package build the messages whose factories are package-private. */
public final class MessageTestSupport {

    private MessageTestSupport() {
    }

    public static Message student(long conversationId, String text, Instant at) {
        return Message.fromStudent(conversationId, text, at);
    }

    /** The student's message with the notes the screen's button adds ("Tell me more"). */
    public static Message student(long conversationId, String text, Map<String, Object> meta, Instant at) {
        return Message.fromStudent(conversationId, text, meta, at);
    }

    public static Message answer(long conversationId, String text, Grounding grounding, Map<String, Object> meta,
            Instant at) {
        return Message.fromAssistant(conversationId, text, grounding, meta, at);
    }

    /** An answer with the tool rounds it was built with (Decision 92(c)). */
    public static Message answer(long conversationId, String text, Grounding grounding, Map<String, Object> meta,
            java.util.List<Map<String, Object>> trace, Instant at) {
        return Message.fromAssistant(conversationId, text, grounding, meta, trace, at);
    }

    /** The message with an id and the message it follows, as if stored, for a tree built in memory (E3). */
    public static Message placed(Message message, long id, Long parent) {
        return Message.withId(message, id, parent);
    }
}
