-- Figure 4.8's conversations and messages (FR-03, UC-03). Both are personal data (DR-08): deleting a
-- user deletes their conversations, and a conversation's messages go with it (FR-10).

CREATE TABLE conversations (
    conversation_id BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT      NOT NULL,
    started_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_conversations_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE
);

CREATE INDEX ix_conversations_user ON conversations (user_id, started_at);

CREATE TABLE messages (
    message_id      BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversation_id BIGINT      NOT NULL,
    sender          VARCHAR(20) NOT NULL,
    content         TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    -- The passages an assistant message was built from (G-e point 7): knowledge-base version plus, per
    -- passage, its identifier, document, rank and similarity. An empty list for a "not covered" reply;
    -- null on the student's own messages. No foreign key to kb_passages, so re-curating or removing a
    -- document never erases the evidence (Figure 4.3's grounding association, realised without a key).
    grounding       JSONB,
    CONSTRAINT ck_messages_sender CHECK (sender IN ('STUDENT', 'ASSISTANT')),
    CONSTRAINT ck_messages_grounding CHECK ((sender = 'ASSISTANT') = (grounding IS NOT NULL)),
    CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id)
        REFERENCES conversations (conversation_id) ON DELETE CASCADE
);

CREATE INDEX ix_messages_conversation ON messages (conversation_id, message_id);
