-- Version 2, Sprint 2 (Decision 92; v2 plan items 2.1 to 2.7): the assistant chooses its tools and can search the web.

-- The tool rounds of an answer, exactly as they were sent to the model: each round's tool calls and the results the platform
-- returned for them. A later turn of the same conversation replays them, so its prompt extends the last one (the provider's
-- cache) and the model can answer a clarification from what it already read, with no new search. It holds what the tools
-- returned: knowledge-base passages, web extracts and this student's own profile data, so it is personal data on a row the
-- cascade from users already covers (PersonalDataSchemaTest names the column). Null for a reply no tool built.
ALTER TABLE messages ADD COLUMN trace JSONB;

-- One row for each search sent to the web-search service (Tavily): the day, the student or none, which pass and how many
-- results came back. No query text is stored. The daily search budgets are counted from these rows, as the token budgets are
-- from llm_usage. A deleted account keeps its rows without the link (ON DELETE SET NULL), so the cost record describes nobody
-- (DR-08); PersonalDataSchemaTest names this table and this reason.
CREATE TABLE web_search_usage (
    web_search_usage_id BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    day                 DATE        NOT NULL,
    user_id             BIGINT,
    pass                VARCHAR(10) NOT NULL,
    results             INTEGER     NOT NULL,
    credits             INTEGER     NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_web_search_usage_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE SET NULL,
    CONSTRAINT ck_web_search_usage_pass CHECK (pass IN ('trusted', 'open')),
    CONSTRAINT ck_web_search_usage_counts CHECK (results >= 0 AND credits >= 0)
);

CREATE INDEX ix_web_search_usage_day_user ON web_search_usage (day, user_id);

-- The gap log learns where answers beyond the knowledge base came from (v2 plan 6.6, "memory could add them"):
--   WEB  an answer that used the web tier; topic is the nearest knowledge-base category, or 'none', and source_url a web page it
--        cited (scheme, host and path, no query string). A source that keeps coming up is a candidate for Decision 68's gated
--        pipeline. Still no user and no student text: a public address, a category and a count.
ALTER TABLE gap_log ADD COLUMN source_url VARCHAR(300) NOT NULL DEFAULT '';
ALTER TABLE gap_log DROP CONSTRAINT gap_log_pkey;
ALTER TABLE gap_log ADD PRIMARY KEY (day, kind, topic, kb_version, source_url);
ALTER TABLE gap_log DROP CONSTRAINT ck_gap_log_kind;
ALTER TABLE gap_log ADD CONSTRAINT ck_gap_log_kind CHECK (kind IN ('NOT_COVERED', 'UNHELPFUL', 'WEB'));
