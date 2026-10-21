-- The assistant's memory (Decision 64; Decision 80; design record items M1 to M3). Everything here hangs from users, directly or
-- through conversations, so FR-10's deletion removes it with the student (DR-08; PersonalDataSchemaTest). Nothing curated refers
-- to it, so a purge leaves the knowledge base and the careers dataset untouched.

-- The memory switch (Decision 80(b)). Accounts that exist now consented to a statement that did not mention memory, so theirs is
-- off; an account created from now on accepts the statement that does, so its default is on. The Profile screen offers the switch.
ALTER TABLE users ADD COLUMN memory_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ALTER COLUMN memory_enabled SET DEFAULT TRUE;

-- What the assistant remembers about a student across conversations (item M3). DERIVED notes are written by the platform when
-- something happens (a career in focus, a CV reviewed for a career, an interview practised for one) and carry a topic so a repeat
-- updates the same note; STATED notes are the student's own words, kept only after their click; EXTRACTED notes are proposed by
-- the model in idle time (item M2) and stay pending until the student keeps them (Decision 80(d)).
CREATE TABLE student_memory (
    memory_id   BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    kind        VARCHAR(10)  NOT NULL,
    -- for a DERIVED note, what it is about (for example focus:C014), so the same event updates one note; null otherwise
    topic       VARCHAR(40),
    content     VARCHAR(300) NOT NULL,
    -- false only for an EXTRACTED note the student has not kept yet; a pending note is never used
    confirmed   BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_student_memory_kind CHECK (kind IN ('DERIVED', 'STATED', 'EXTRACTED')),
    CONSTRAINT ck_student_memory_pending CHECK (confirmed OR kind = 'EXTRACTED'),
    CONSTRAINT ck_student_memory_topic CHECK ((topic IS NOT NULL) = (kind = 'DERIVED'))
);

CREATE UNIQUE INDEX uk_student_memory_topic ON student_memory (user_id, topic) WHERE topic IS NOT NULL;
CREATE INDEX ix_student_memory_user ON student_memory (user_id, updated_at DESC);

-- The rolling summary (item M1; Decision 80(c)): a conversation's earlier exchanges in short, each row covering the first
-- {through} exchanges. Two can exist at once, the one a prompt uses and the next one, written ahead of the turn that drops those
-- exchanges from the prompt. It replaces V8's single column, which was never written.
CREATE TABLE conversation_summaries (
    conversation_id BIGINT      NOT NULL REFERENCES conversations (conversation_id) ON DELETE CASCADE,
    through         INTEGER     NOT NULL,
    content         TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (conversation_id, through),
    CONSTRAINT ck_conversation_summaries_through CHECK (through > 0)
);

ALTER TABLE conversations DROP COLUMN summary;
