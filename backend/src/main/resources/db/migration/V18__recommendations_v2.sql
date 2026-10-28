-- Version 2, Sprint 4B (v2 plan 6.12; Decisions 94 and 96): recommendations, version 2.
--
-- What the student marks on a card ("Interested", "Not for me") is a decision item in student_facts (Decision 93's store), kept on the
-- student's click; no table of its own. The two tables here hold what the model wrote for a student, so a list or an explanation does
-- not change between visits while the student's confirmed data stays the same. Both are personal data (they are written from the
-- student's own data): they are deleted with the account (FR-10), and never read by anything but the student's own requests.

-- "Why this might suit you" and "What it would take" for one career (option 6), written once for the data they were written from:
-- data_key is a digest of the student's confirmed data, the career's record and the dataset version, so a change to any of them
-- writes a new one in place of this.
CREATE TABLE recommendation_explanations (
    user_id    BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    career_id  VARCHAR(10)  NOT NULL,
    data_key   VARCHAR(64)  NOT NULL,
    why        TEXT         NOT NULL,
    what_it_takes TEXT      NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_recommendation_explanations PRIMARY KEY (user_id, career_id)
);

-- The model's re-order of the first careers of a list (option 8; off unless app.recommender.rerank is on), kept for the data it was
-- made from, so the list does not change between visits.
CREATE TABLE recommendation_orders (
    user_id    BIGINT       NOT NULL PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
    data_key   VARCHAR(64)  NOT NULL,
    career_ids TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL
);

-- The explanations and the re-order are a model use of their own, so their model can move without the chat's and their tokens are
-- counted apart in llm_usage.
ALTER TABLE llm_usage DROP CONSTRAINT ck_llm_usage_use;
ALTER TABLE llm_usage ADD CONSTRAINT ck_llm_usage_use CHECK (use IN ('chat', 'coaching', 'interview', 'background', 'interest',
    'recommend'));
