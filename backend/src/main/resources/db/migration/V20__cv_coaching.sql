-- Version 2, Sprint 5A (v2 plan 6.11, items 5A.4 to 5A.8; Decisions 97 and 98): CV coaching against a job description.
--
-- Both tables hold a student's own data (their CV's text, the job descriptions they keep, and what was written from them): they are
-- deleted with the account (FR-10's purge; PersonalDataSchemaTest), never read by anything but the student's own requests, and never
-- train anything (DR-04, DR-08). The uploaded files are never stored: only the text extracted from them.
--
-- cv_reviews (V7) is left as it is: the old one-call review is no longer offered, and its rows are still deleted with their account.
-- Dropping the table would delete students' past reviews, which the plan does not name; a later decision can.

-- A job description the student pasted or uploaded, kept so it can be used again and deleted when they wish (C1).
CREATE TABLE job_descriptions (
    job_description_id BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    -- the student's own name for it, or its first line
    title              VARCHAR(120) NOT NULL,
    text               TEXT         NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_job_descriptions_user ON job_descriptions (user_id, created_at);

-- One coaching run (C6): a background job whose parts are stored as each is ready, so a closed tab or a stalled connection loses
-- nothing. The job description's text is kept with the run, so every quote can still be checked after the student deletes the job
-- description itself (the link is then cleared).
CREATE TABLE coaching_runs (
    coaching_run_id    BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    -- No cascade: a career is retired, never deleted, and a past run keeps its reference.
    career_id          VARCHAR(10)  REFERENCES career_records (career_id),
    job_description_id BIGINT       REFERENCES job_descriptions (job_description_id) ON DELETE SET NULL,
    job_title          VARCHAR(120),
    job_text           TEXT,
    cv_text            TEXT         NOT NULL,
    -- RUNNING until every part is done or one could not be; DONE; FAILED (the parts already stored stay shown)
    status             VARCHAR(10)  NOT NULL,
    -- part name -> {status, ...content}; written part by part as the job goes
    parts              JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_coaching_runs_status CHECK (status IN ('RUNNING', 'DONE', 'FAILED')),
    CONSTRAINT ck_coaching_runs_target CHECK (career_id IS NOT NULL OR job_text IS NOT NULL)
);
CREATE INDEX ix_coaching_runs_user ON coaching_runs (user_id, created_at);
