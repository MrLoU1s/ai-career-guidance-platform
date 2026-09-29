package com.careerguidance.backend.conversation;

/** No such conversation for this student; another student's conversation looks exactly the same (NFR-05). */
public class ConversationNotFoundException extends RuntimeException {

    public ConversationNotFoundException() {
        super("conversation not found");
    }
}
