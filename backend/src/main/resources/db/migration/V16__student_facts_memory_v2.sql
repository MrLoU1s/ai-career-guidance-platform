-- Memory version 2 (v2 plan 6.9; Decision 93): a structured student model in place of V10's short notes. Everything here hangs
-- from users, directly or through conversations, so FR-10's deletion removes it with the student (DR-08; PersonalDataSchemaTest),
-- embeddings included. Nothing curated refers to it, so a purge leaves the knowledge base and the careers dataset untouched.

-- One item the assistant knows about a student. The eight kinds of the plan, and NOTE for what a student asked to be remembered
-- without a kind (every note of V10's, and the "remember that ..." rule's). STATED items are the student's own words, kept on their
-- click; EVENT items are written by the platform when something happens (a career in focus, a CV reviewed, an interview practised)
-- and carry a topic so a repeat updates the same item; INFERRED items are proposed by the background job after a conversation goes
-- quiet and stay PENDING until the student keeps them (Decision 80(d)). A pending item proposes an ADD, or an UPDATE or RETIRE of a
-- kept item it names; keeping it applies the proposal. A RETIRED item is no longer current: it is listed and deletable, and never
-- read into a prompt or a greeting.
CREATE TABLE student_facts (
    fact_id     BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    kind        VARCHAR(12)  NOT NULL,
    content     VARCHAR(400) NOT NULL,
    source      VARCHAR(10)  NOT NULL,
    -- where an item came from: conversation:<id>, cv-review:<id> or interview:<id>; an identifier, never text
    evidence    VARCHAR(60),
    -- for an EVENT item, what it is about (for example focus:C014), so the same event updates one item; null otherwise
    topic       VARCHAR(40),
    status      VARCHAR(10)  NOT NULL,
    proposal    VARCHAR(10),
    replaces    BIGINT       REFERENCES student_facts (fact_id) ON DELETE CASCADE,
    -- nomic-embed-text, for recall by meaning; null until the background embedder reaches it
    embedding   vector(768),
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_student_facts_kind CHECK (kind IN ('GOAL', 'INTEREST', 'STRENGTH', 'CONSTRAINT', 'CONCERN', 'DECISION',
        'PROGRESS', 'STORY', 'NOTE')),
    CONSTRAINT ck_student_facts_source CHECK (source IN ('STATED', 'INFERRED', 'EVENT')),
    CONSTRAINT ck_student_facts_status CHECK (status IN ('PENDING', 'KEPT', 'RETIRED')),
    CONSTRAINT ck_student_facts_pending CHECK (status <> 'PENDING' OR source = 'INFERRED'),
    CONSTRAINT ck_student_facts_proposal CHECK ((status = 'PENDING') = (proposal IS NOT NULL)
        AND (proposal IS NULL OR proposal IN ('ADD', 'UPDATE', 'RETIRE'))),
    CONSTRAINT ck_student_facts_replaces CHECK ((COALESCE(proposal, '') IN ('UPDATE', 'RETIRE')) = (replaces IS NOT NULL)),
    CONSTRAINT ck_student_facts_topic CHECK (topic IS NULL OR source = 'EVENT')
);

CREATE UNIQUE INDEX uk_student_facts_topic ON student_facts (user_id, topic) WHERE topic IS NOT NULL;
CREATE INDEX ix_student_facts_user ON student_facts (user_id, status, updated_at DESC);

-- The existing notes, migrated with their identifiers (a conversation's state names its notes by identifier, Decision 80(e)):
-- a derived note is progress written by the platform, a stated note keeps its words as a NOTE, and an extracted one stays as kept
-- or pending as it was. Their embeddings are written by the background embedder after start-up.
INSERT INTO student_facts (fact_id, user_id, kind, content, source, topic, status, proposal, created_at, updated_at)
OVERRIDING SYSTEM VALUE
SELECT memory_id, user_id,
       CASE kind WHEN 'DERIVED' THEN 'PROGRESS' ELSE 'NOTE' END,
       content,
       CASE kind WHEN 'DERIVED' THEN 'EVENT' WHEN 'STATED' THEN 'STATED' ELSE 'INFERRED' END,
       topic,
       CASE WHEN confirmed THEN 'KEPT' ELSE 'PENDING' END,
       CASE WHEN confirmed THEN NULL ELSE 'ADD' END,
       created_at, updated_at
FROM student_memory;

SELECT setval(pg_get_serial_sequence('student_facts', 'fact_id'), COALESCE((SELECT max(fact_id) FROM student_facts), 0) + 1, false);

DROP TABLE student_memory;

-- A summary of each conversation (v2 plan 6.9), written by the background job once the conversation has gone quiet, from the
-- student's messages and the assistant's answers, and used for continuity in the student's next conversation and for "Welcome
-- back". digested_through is the last message the job has read, so a conversation taken up again is read again from there.
ALTER TABLE conversations ADD COLUMN recap TEXT;
ALTER TABLE conversations ADD COLUMN digested_through BIGINT;

-- "Welcome back" (v2 plan 6.9): one greeting per student, written by the model from their kept items and their latest
-- conversation's summary, with up to three questions they might ask next. It is removed when an item it may name is changed or
-- deleted, and when memory is switched off; the fixed greeting from the latest event stands in.
CREATE TABLE student_welcome (
    user_id         BIGINT       PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
    greeting        VARCHAR(400) NOT NULL,
    follow_ups      JSONB        NOT NULL DEFAULT '[]'::jsonb,
    conversation_id BIGINT       REFERENCES conversations (conversation_id) ON DELETE CASCADE,
    written_at      TIMESTAMPTZ  NOT NULL
);
