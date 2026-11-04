-- Sprint 8B (Decisions 100(i), 112, 113; sprint-8b-specification.md). Everything here hangs from rows that already reach users by a
-- cascading key, so FR-10's deletion removes it with the student (DR-08; PersonalDataSchemaTest).

-- E3 (e3-conversation-branches-plan.md §4): versions as a tree. Each message records the message it follows; two messages with the
-- same parent are versions of each other. Every existing conversation becomes a tree with one branch: each message's parent is the
-- message before it, so it reads exactly as before.
ALTER TABLE messages ADD COLUMN parent_message_id BIGINT
    REFERENCES messages (message_id) ON DELETE CASCADE;

UPDATE messages m SET parent_message_id = p.previous
FROM (SELECT message_id, LAG(message_id) OVER (PARTITION BY conversation_id ORDER BY message_id) AS previous FROM messages) p
WHERE p.message_id = m.message_id;

CREATE INDEX ix_messages_parent ON messages (parent_message_id);

-- The last message of the path the student is looking at. No foreign key: a message is never deleted on its own, only with its
-- conversation, and the pointer is checked against the conversation wherever it is moved.
ALTER TABLE conversations ADD COLUMN head_message_id BIGINT;

UPDATE conversations c SET head_message_id = (SELECT max(m.message_id) FROM messages m WHERE m.conversation_id = c.conversation_id);

-- State per turn (plan §4): each answer stores the conversation's state after it, and a turn starts from its parent's. For the
-- answers stored before now only the last one's is known, which is the conversation's own state; it is stored on it, so a student
-- who edits and then switches back finds the branch exactly as it was.
UPDATE messages m SET meta = COALESCE(m.meta, '{}'::jsonb) || jsonb_build_object('state_after', c.state)
FROM conversations c
WHERE m.message_id = c.head_message_id AND m.sender = 'ASSISTANT';

-- The memory job reads the shown path only and records each message it has read (plan §5.6), in place of one watermark, which is
-- kept only to order recaps by how recently they were read. What the job had read is carried over.
ALTER TABLE messages ADD COLUMN digested BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE messages m SET digested = TRUE
FROM conversations c
WHERE c.conversation_id = m.conversation_id AND m.message_id <= COALESCE(c.digested_through, 0);

-- A rolling summary is stored by the last message it covers and used only when that message is on the shown path (plan §5.5).
-- The summaries written so far are by count and are dropped; each is written again when a prompt next needs it (Decision 113(c)).
DELETE FROM conversation_summaries;
ALTER TABLE conversation_summaries DROP CONSTRAINT conversation_summaries_pkey;
ALTER TABLE conversation_summaries ADD COLUMN through_message_id BIGINT NOT NULL;
ALTER TABLE conversation_summaries ADD PRIMARY KEY (conversation_id, through_message_id);

-- A conversation's own name (Decision 112(f)): the student's rename, or the title of a conversation a button started; null for the
-- title computed from the first question on the shown path.
ALTER TABLE conversations ADD COLUMN title VARCHAR(80);

-- A stopped answer's cost is estimated, since the provider reports usage only at the end of a stream (plan §6).
ALTER TABLE llm_usage ADD COLUMN estimated BOOLEAN NOT NULL DEFAULT FALSE;

-- FR-14 (Decision 112(a)): a student's own deletion, scheduled. Null unless the account is locked; the daily job deletes the account
-- once this time has passed, through the users row and its cascade (Decision 55(c)).
ALTER TABLE users ADD COLUMN deletion_due_at TIMESTAMPTZ;

CREATE INDEX ix_users_deletion_due ON users (deletion_due_at) WHERE deletion_due_at IS NOT NULL;
