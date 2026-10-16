package com.careerguidance.backend.conversation;

import java.time.Instant;

/** Lets tests outside this package build the messages whose factories are package-private. */
public final class MessageTestSupport {

    private MessageTestSupport() {
    }

    public static Message student(long conversationId, String text, Instant at) {
        return Message.fromStudent(conversationId, text, at);
    }
}
