-- Version 2, Sprint 5B (v2 plan 6.11, items 5B.1 to 5B.7; Decisions 97 and 99): interview practice as a session of its own.
--
-- A session holds its blueprint (the questions, each tied to a requirement and a format, and the points a strong answer covers,
-- fixed and stored before the student answers), the student's answers with the feedback on each, and the report at the end. It is
-- the student's own data: deleted with the account (FR-10's purge; PersonalDataSchemaTest), never read for anyone else, never
-- trains anything (DR-04, DR-08).
--
-- The sessions of version 1 stay where they are, as conversations of kind INTERVIEW: they can still be read, and no longer answered.

CREATE TABLE interview_sessions (
    interview_session_id BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id              BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    -- No cascade: a career is retired, never deleted, and a past session keeps its reference.
    career_id            VARCHAR(10)  NOT NULL REFERENCES career_records (career_id),
    job_description_id   BIGINT       REFERENCES job_descriptions (job_description_id) ON DELETE SET NULL,
    job_title            VARCHAR(120),
    -- the job description's text as the session read it, so its requirements' quotes stay checkable after it is deleted
    job_text             TEXT,
    -- PREPARING while the blueprint and its points are written; READY while it is being answered; FINISHED; FAILED
    status               VARCHAR(10)  NOT NULL,
    -- the blueprint: requirements, questions with their points and sources, the field; fixed once READY
    plan                 JSONB        NOT NULL DEFAULT '{}'::jsonb,
    -- where the session is: the question being asked, a follow-up if one is open, and preparation's stage or failure
    progress             JSONB        NOT NULL DEFAULT '{}'::jsonb,
    -- the student's answers, each with its feedback, in order
    turns                JSONB        NOT NULL DEFAULT '[]'::jsonb,
    -- the report, written by rule when the session finishes
    report               JSONB,
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_interview_sessions_status CHECK (status IN ('PREPARING', 'READY', 'FINISHED', 'FAILED'))
);
CREATE INDEX ix_interview_sessions_user ON interview_sessions (user_id, created_at);
