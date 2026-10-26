-- Version 2, Sprint 1 (Decision 90; v2 plan items 1.5 and 1.8).

-- What the hosted model was asked and what it cost in tokens: one row for each call. No text is stored. Counts are all the
-- budgets need (a student's tokens for the day, the platform's tokens for the day) and all the cost report needs.
-- A deleted account does not delete its rows: the link is cut (ON DELETE SET NULL), so the cost record stays and describes nobody
-- (DR-08). PersonalDataSchemaTest names this table and this reason.
CREATE TABLE llm_usage (
    llm_usage_id  BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    day           DATE         NOT NULL,
    user_id       BIGINT,
    use           VARCHAR(20)  NOT NULL,
    model         VARCHAR(120) NOT NULL,
    tokens_in     INTEGER      NOT NULL,
    tokens_cached INTEGER      NOT NULL,
    tokens_out    INTEGER      NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_llm_usage_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE SET NULL,
    CONSTRAINT ck_llm_usage_use CHECK (use IN ('chat', 'coaching', 'interview', 'background')),
    CONSTRAINT ck_llm_usage_tokens CHECK (tokens_in >= 0 AND tokens_cached >= 0 AND tokens_out >= 0)
);

CREATE INDEX ix_llm_usage_day_user ON llm_usage (day, user_id);

-- Which version of the consent statement the student agreed to. Version 1 is the statement of version 1 of the platform (a model
-- on the same server); version 2 names the hosted model, Cloudflare and what is and is not sent. Every account created before this
-- migration is version 1, so each is asked again at its next sign-in, and no student's text is sent to the model until the answer
-- is yes (v2 plan 6.3). A new account is created at the current version, set by the application.
ALTER TABLE users ADD COLUMN consent_version INTEGER NOT NULL DEFAULT 1;
