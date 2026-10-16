-- The intelligent assistant's storage (Decision 64; design record 3.6, item B5). Everything here hangs from the rows
-- Figure 4.8 already had, so FR-10's deletion removes it with them (DR-08; PersonalDataSchemaTest). Memory's own table
-- arrives with item M3; the gap log (item X3) holds no student's data and arrives with it.

-- What the assistant knows about a conversation. In PostgreSQL, not a cache: if it vanished at a restart that would be a
-- bug (design record 3.6).
ALTER TABLE conversations
    -- The career in focus, the careers just listed, the active flow and step, the goal, the last intent (item U3).
    ADD COLUMN state      JSONB       NOT NULL DEFAULT '{}'::jsonb,
    -- The rolling summary of the older exchanges (item M1); null until one is written.
    ADD COLUMN summary    TEXT,
    -- An interview-practice session is a conversation of kind INTERVIEW (item G3), so FR-10's cascade, the grounding
    -- record and the message store come with it. Chapter 4's InterviewSession entity becomes a kind of conversation.
    ADD COLUMN kind       VARCHAR(20) NOT NULL DEFAULT 'GUIDANCE',
    -- The career an interview session is for. No cascade: a career is retired, never deleted, and a past session keeps
    -- its reference, as cv_reviews does; this key only ever refuses a deletion of the career.
    ADD COLUMN career_id  VARCHAR(10),
    ADD CONSTRAINT ck_conversations_kind CHECK (kind IN ('GUIDANCE', 'INTERVIEW')),
    -- FR-06's exception: no career, no session.
    ADD CONSTRAINT ck_conversations_interview_career CHECK (kind <> 'INTERVIEW' OR career_id IS NOT NULL),
    ADD CONSTRAINT fk_conversations_career FOREIGN KEY (career_id) REFERENCES career_records (career_id);

ALTER TABLE messages
    -- The intent, flow and step, next-step actions, card data, citation markers and the support check's result
    -- (items U1, A2, A3, T1, T3). Null on the student's own messages and on messages from before this migration.
    ADD COLUMN meta       JSONB,
    -- The student's "helpful / not helpful" on an answer (item X3); null until given.
    ADD COLUMN helpful    BOOLEAN,
    ADD CONSTRAINT ck_messages_helpful CHECK (helpful IS NULL OR sender = 'ASSISTANT');
