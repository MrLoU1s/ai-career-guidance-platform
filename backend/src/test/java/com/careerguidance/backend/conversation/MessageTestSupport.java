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

    public static Message answer(long conversationId, String text, Grounding grounding, Map<String, Object> meta,
            Instant at) {
        return Message.fromAssistant(conversationId, text, grounding, meta, at);
    }
}
