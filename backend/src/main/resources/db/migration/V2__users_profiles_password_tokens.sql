-- Figures 4.7/4.8 as amended by Decision 41 (FR-01, FR-02, FR-11, FR-12).
-- Timestamps are timestamptz: they record instants, and the backend and the
-- database must agree on them regardless of either one's time zone.

CREATE TABLE users (
    user_id        BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email          VARCHAR(254) NOT NULL,
    -- Null until the student sets a password through the emailed link (FR-12).
    password_hash  VARCHAR(255),
    role           VARCHAR(20)  NOT NULL,
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    -- Carried in every token and checked per request; a reset increments it (FR-01, FR-11).
    token_version  INTEGER      NOT NULL DEFAULT 0,
    -- When the student accepted the consent statement (DR-06); null for administrators.
    consented_at   TIMESTAMPTZ,
    CONSTRAINT uk_users_email UNIQUE (email),
    -- Addresses are stored normalised, so the unique constraint is case-insensitive.
    CONSTRAINT ck_users_email_lower CHECK (email = lower(email)),
    CONSTRAINT ck_users_role CHECK (role IN ('STUDENT', 'ADMINISTRATOR'))
);

-- One profile per student (Section 3.5.3's 1:1 pairing as a unique foreign key).
-- Deleting a user deletes the profile with it (DR-08, FR-10).
CREATE TABLE student_profiles (
    student_profile_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id              BIGINT NOT NULL,
    declared_skills      JSONB  NOT NULL DEFAULT '[]'::jsonb,
    interests            JSONB  NOT NULL DEFAULT '[]'::jsonb,
    -- The degree programme plus an optional list of course names; no grades (FR-02).
    course_history       JSONB  NOT NULL DEFAULT '{"programme": null, "courses": []}'::jsonb,
    personal_constraints JSONB  NOT NULL DEFAULT '[]'::jsonb,
    CONSTRAINT uk_student_profiles_user UNIQUE (user_id),
    CONSTRAINT fk_student_profiles_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE
);

-- Set-password links for registration (FR-12) and recovery (FR-11).
-- Only the SHA-256 of the token is stored, so a database leak yields no usable link.
CREATE TABLE password_tokens (
    password_token_id BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id           BIGINT      NOT NULL,
    token_hash        VARCHAR(64) NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    expires_at        TIMESTAMPTZ NOT NULL,
    used_at           TIMESTAMPTZ,
    CONSTRAINT uk_password_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_tokens_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE
);

-- The two message limits count rows by account and by time (FR-11 rule 9).
CREATE INDEX ix_password_tokens_user_created ON password_tokens (user_id, created_at);
CREATE INDEX ix_password_tokens_created ON password_tokens (created_at);
