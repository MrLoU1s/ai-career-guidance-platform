-- The careers dataset and stored recommendations (Figures 4.7 and 4.8; FR-04, FR-07; Decision 56, R2).

-- A derived load of datasets/careers.csv, the version-controlled copy (Decision 28). The import validates the
-- whole copy against curation-rules.json and replaces nothing piecemeal: it is applied completely or not at all.
-- Provenance stays in the version-controlled files and is validated at import, so there is no provenance column.
CREATE TABLE career_records (
    -- The identifier the career has in the curated file, so a stored ranking names the same career after any import.
    career_id        VARCHAR(10)  PRIMARY KEY,
    -- Not drawn in Figure 4.8 (a recorded deviation): industry is derived from this code (Decision 40(a)), and the
    -- import checks the derivation, which needs the code.
    kesco_code       VARCHAR(20)  NOT NULL,
    -- Unbounded: the length caps live in curation-rules.json and are enforced by the import, so a cap change
    -- needs no migration.
    title            VARCHAR      NOT NULL,
    description      TEXT         NOT NULL,
    required_skills  TEXT         NOT NULL,
    related_fields   TEXT         NOT NULL,
    industry         VARCHAR      NOT NULL,
    entry_routes     TEXT         NOT NULL,
    -- Derived from entry_routes, never typed (Decision 46(c)); read only to attach route notes after ranking.
    route_internship BOOLEAN      NOT NULL,
    route_exam       BOOLEAN      NOT NULL,
    -- Retiring a career sets this; a row is never deleted, because recommendation_items refers to it (FR-07).
    status           VARCHAR(10)  NOT NULL,
    -- Not drawn in Figure 4.8 (a recorded deviation): the dataset version of the import that wrote the row, which
    -- is what the recommender must hold before it may rank.
    dataset_version  VARCHAR(20)  NOT NULL,
    CONSTRAINT ck_career_records_status CHECK (status IN ('active', 'retired'))
);

-- One ranking, computed on request from the profile alone (G-a point 3). A student's personal data: deleting the
-- profile, which deleting the student does, deletes it (DR-08, FR-10; PersonalDataSchemaTest).
CREATE TABLE recommendations (
    recommendation_id  BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    student_profile_id BIGINT       NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL,
    -- What produced the ranking, so a stored result can be tied to its data and settings (P15).
    dataset_version    VARCHAR(20)  NOT NULL,
    ranking_config     VARCHAR(1000) NOT NULL,
    CONSTRAINT fk_recommendations_profile FOREIGN KEY (student_profile_id)
        REFERENCES student_profiles (student_profile_id) ON DELETE CASCADE
);

CREATE INDEX ix_recommendations_profile ON recommendations (student_profile_id);

-- The ranked careers of one recommendation. The similarity is stored for evaluation and never leaves the backend
-- in a response (FR-04 Not output).
CREATE TABLE recommendation_items (
    recommendation_id BIGINT           NOT NULL,
    career_id         VARCHAR(10)      NOT NULL,
    rank              INTEGER          NOT NULL,
    similarity_score  DOUBLE PRECISION NOT NULL,
    CONSTRAINT pk_recommendation_items PRIMARY KEY (recommendation_id, career_id),
    CONSTRAINT uk_recommendation_items_rank UNIQUE (recommendation_id, rank),
    CONSTRAINT ck_recommendation_items_rank CHECK (rank >= 1),
    CONSTRAINT fk_recommendation_items_recommendation FOREIGN KEY (recommendation_id)
        REFERENCES recommendations (recommendation_id) ON DELETE CASCADE,
    -- No cascade: a career is retired, never deleted, so this key only ever refuses a deletion.
    CONSTRAINT fk_recommendation_items_career FOREIGN KEY (career_id)
        REFERENCES career_records (career_id)
);
