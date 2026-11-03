-- Decision 102 (R-2, R-3, N-3, N-4; v2 plan 6.20, Sprint 6B): one picture of each career and one of the student, in the same kinds
-- of work (datasets/work-kinds.json), read by one scorer.
--
-- career_records.picture: the career's value for each kind of work, 0 to 1, as "kind=value" pairs in work-kinds.json's order,
-- separated by ";", exactly as career-pictures.csv gives them (the documentation repository's tools/career_pictures.py). Curated
-- data, like the rest of the row: FR-10 leaves it untouched.
ALTER TABLE career_records ADD COLUMN picture TEXT NOT NULL DEFAULT '';

-- student_picture: what is known about one student, each entry recorded as fields, never matched as raw words.
--   work        a kind of work the student wants (for) or would rather avoid (against), strong or mild;
--   fact        something the student brings (a skill, experience), in a few words, for the text match of "what they bring";
--   rules-out   a career a kept decision rules out (value: the career's identifier); rules-in: one it rules in;
--   constraint  a limit a kept constraint states (value: an id of curation-rules.json's recommender.v2.constraint_notes).
-- source and source_ref name what the entry was read from (the profile's programme, interests or note; a facet; a kept memory item;
-- a career marked Interested; a saved interest check), and source_digest the words read, so an entry whose source changed or went
-- is dropped. An entry the student changed on the Profile screen has source 'you' and no digest: it is theirs and stays.
-- Personal data: deleted with the account (FR-10) by the cascade.
CREATE TABLE student_picture (
    entry_id      BIGSERIAL    PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    entry_type    VARCHAR(12)  NOT NULL,
    kind          VARCHAR(32),
    direction     VARCHAR(8),
    strength      VARCHAR(8),
    value         VARCHAR(400),
    words         VARCHAR(400),
    source        VARCHAR(12)  NOT NULL,
    origin        VARCHAR(12),
    source_ref    VARCHAR(64),
    source_digest VARCHAR(64),
    from_card     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_student_picture_type CHECK (entry_type IN ('work', 'fact', 'rules-out', 'rules-in', 'constraint')),
    CONSTRAINT ck_student_picture_direction CHECK (direction IN ('for', 'against')),
    CONSTRAINT ck_student_picture_strength CHECK (strength IN ('strong', 'mild')),
    CONSTRAINT ck_student_picture_source CHECK (source IN ('programme', 'interests', 'note', 'facet', 'memory', 'mark', 'check', 'you')),
    CONSTRAINT ck_student_picture_work CHECK ((entry_type = 'work') = (kind IS NOT NULL AND direction IS NOT NULL AND strength IS NOT NULL)),
    CONSTRAINT ck_student_picture_value CHECK (entry_type = 'work' OR length(btrim(value)) > 0)
);
CREATE INDEX ix_student_picture_user ON student_picture (user_id);

-- picture_sources: which of a student's sources the model has read, and the words it read (their digest). A source whose digest is
-- not the current one is read again; one no longer there is forgotten with its entries.
CREATE TABLE picture_sources (
    user_id    BIGINT      NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    source     VARCHAR(12) NOT NULL,
    source_ref VARCHAR(64) NOT NULL,
    digest     VARCHAR(64) NOT NULL,
    read_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, source, source_ref)
);

-- Decision 102(d), N-1: a list is made from whatever is known, so a student with no saved profile (only an interest check, say) gets
-- one too. A stored list therefore names its student directly, and its profile only when there is one. Both cascade (FR-10).
ALTER TABLE recommendations
    ALTER COLUMN student_profile_id DROP NOT NULL,
    ADD COLUMN user_id BIGINT REFERENCES users (user_id) ON DELETE CASCADE;
UPDATE recommendations r SET user_id = p.user_id FROM student_profiles p WHERE p.student_profile_id = r.student_profile_id;
ALTER TABLE recommendations ADD CONSTRAINT ck_recommendations_owner CHECK (user_id IS NOT NULL OR student_profile_id IS NOT NULL);
