-- Version 2, Sprint 7B (v2 plan 6.18 and 6.19; FR-13; Decisions 100(g), (h) and 108): the student's record and the CVs built from it.
--
-- record_entries: what the student has done, one row per entry, in six kinds, each saved only on the student's own press (from the
-- form, a guided conversation's card, a CV they uploaded and confirmed entry by entry, a kept story, or a project CV coaching proposed).
-- There is no column for a name, a contact detail or a referee: those are typed at download, kept in the browser and never stored
-- (FR-13 rule 3). Personal data: deleted with the account (FR-10) by the cascade, never read for anyone else, never trains anything.
CREATE TABLE record_entries (
    record_entry_id BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT        NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    kind            VARCHAR(16)   NOT NULL,
    title           VARCHAR(150)  NOT NULL,
    organisation    VARCHAR(150),
    -- as the student writes them ("Sept 2023", "2027", "Present"); never parsed, so never changed
    start_text      VARCHAR(30),
    end_text        VARCHAR(30),
    -- what they did, how and with what result: up to eight lines
    lines           JSONB         NOT NULL DEFAULT '[]'::jsonb,
    link            VARCHAR(300),
    -- a project's status, set only by the student's press; null for every other kind
    status          VARCHAR(10),
    -- where the entry came from: form, conversation, cv, story, coaching
    source          VARCHAR(12)   NOT NULL,
    -- for a project CV coaching proposed: the requirement it serves, in the job description's or the career's words
    requirement     VARCHAR(300),
    created_at      TIMESTAMPTZ   NOT NULL,
    updated_at      TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_record_entries_kind CHECK (kind IN ('education', 'work', 'project', 'activity', 'skill', 'certification')),
    CONSTRAINT ck_record_entries_status CHECK ((kind = 'project') = (status IS NOT NULL)
        AND (status IS NULL OR status IN ('suggested', 'started', 'built'))),
    CONSTRAINT ck_record_entries_source CHECK (source IN ('form', 'conversation', 'cv', 'story', 'coaching'))
);
CREATE INDEX ix_record_entries_user ON record_entries (user_id, kind, created_at);

-- cv_versions: a CV the student makes from the record, usually one per job: which entries it holds, in what order, the profile
-- statement the student typed, and any lines this version words differently (a rewrite the student chose to use). The file itself is
-- made on each download and never kept.
CREATE TABLE cv_versions (
    cv_version_id      BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    name               VARCHAR(80)  NOT NULL,
    job_description_id BIGINT       REFERENCES job_descriptions (job_description_id) ON DELETE SET NULL,
    profile_text       VARCHAR(600),
    -- the record entries it holds, in order: [id, ...]; an entry deleted from the record leaves every version
    entries            JSONB        NOT NULL DEFAULT '[]'::jsonb,
    -- {"<entry id>": ["line", ...]}: this version's own wording of an entry's lines
    wording            JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_cv_versions_user ON cv_versions (user_id, updated_at);

-- A coaching run made from a version (FR-13 rule 13) records which; the run keeps its text if the version is deleted.
ALTER TABLE coaching_runs ADD COLUMN cv_version_id BIGINT REFERENCES cv_versions (cv_version_id) ON DELETE SET NULL;
