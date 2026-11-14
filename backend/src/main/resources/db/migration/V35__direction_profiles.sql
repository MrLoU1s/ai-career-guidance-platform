-- Decision 149 (Sprint SO): a career outside the catalogue as a target for CV coaching, interview practice and a CV version.

-- One profile per direction title, written once by the model and shared across students (approved by Muiyuro). It holds no user id
-- and nothing personal: the prompt that wrote it carried the title, the direction's general "how people enter" text and the nearest
-- catalogue careers' checked data, never anything about a student. A bad profile is cleared by deleting its row (RUNBOOK.md); the next
-- request for the title writes it again, and runs, sessions and versions that pointed at it keep their title.
CREATE TABLE direction_profiles (
    direction_profile_id BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- the title folded to lower case, accents dropped, every run of other characters one space: "Data-ethics Specialist" and
    -- "data ethics specialist" are one profile
    title_key            VARCHAR(80)  NOT NULL UNIQUE,
    title                VARCHAR(80)  NOT NULL,
    description          TEXT         NOT NULL,
    skills               JSONB        NOT NULL,
    knowledge            JSONB        NOT NULL,
    tools                JSONB        NOT NULL,
    activities           JSONB        NOT NULL,
    -- the field of datasets/field-strands.json most of the nearest careers share (Decision 147), by rule; null when none has one
    field_id             VARCHAR(20),
    -- the nearest catalogue careers' ids, best first, by rule (never named by the model): [ "C001", ... ]
    nearest              JSONB        NOT NULL DEFAULT '[]'::jsonb,
    prompt_version       VARCHAR(8)   NOT NULL,
    created_at           TIMESTAMPTZ  NOT NULL
);

-- What a coaching run was coached against: a catalogue career, a direction profile or a job description alone. The title is kept
-- with the run, so clearing a profile leaves the run readable.
ALTER TABLE coaching_runs ADD COLUMN target_kind VARCHAR(10);
ALTER TABLE coaching_runs ADD COLUMN direction_profile_id BIGINT REFERENCES direction_profiles (direction_profile_id) ON DELETE SET NULL;
ALTER TABLE coaching_runs ADD COLUMN target_title VARCHAR(80);
UPDATE coaching_runs SET target_kind = CASE WHEN career_id IS NULL THEN 'job' ELSE 'career' END;
ALTER TABLE coaching_runs ALTER COLUMN target_kind SET NOT NULL;
ALTER TABLE coaching_runs ALTER COLUMN target_kind SET DEFAULT 'career';
-- V20's check asked for a career or a job description; a run may now be for a direction alone (its title is kept with it)
ALTER TABLE coaching_runs DROP CONSTRAINT ck_coaching_runs_target;
ALTER TABLE coaching_runs ADD CONSTRAINT ck_coaching_runs_target
    CHECK (career_id IS NOT NULL OR job_text IS NOT NULL OR (target_kind = 'direction' AND target_title IS NOT NULL));

-- A practice session is for a catalogue career or a direction profile; a direction's session has no career id.
ALTER TABLE interview_sessions ALTER COLUMN career_id DROP NOT NULL;
ALTER TABLE interview_sessions ADD COLUMN target_kind VARCHAR(10) NOT NULL DEFAULT 'career';
ALTER TABLE interview_sessions ADD COLUMN direction_profile_id BIGINT REFERENCES direction_profiles (direction_profile_id) ON DELETE SET NULL;
ALTER TABLE interview_sessions ADD COLUMN target_title VARCHAR(80);
ALTER TABLE interview_sessions ADD CONSTRAINT ck_interview_sessions_target
    CHECK (career_id IS NOT NULL OR target_kind = 'direction');

-- A CV version may be aimed at a career or a direction beside its job description: the prefixed id ("career:C001",
-- "direction:12"), read by the profile statement's suggestions and the line rewrites.
ALTER TABLE cv_versions ADD COLUMN target VARCHAR(40);
