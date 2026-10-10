-- Figure 4.8's cv_reviews (FR-05, UC-05; G-b, G-e point 7, G-h; Decision 58, R5). A student's personal data: deleting
-- the student deletes their reviews (DR-08, FR-10; PersonalDataSchemaTest). The uploaded file is never stored, here or
-- anywhere: only the text extracted from it and the feedback are kept (G-b point 2).

CREATE TABLE cv_reviews (
    cv_review_id        BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id             BIGINT       NOT NULL,
    -- The optional target career (G-b point 3). No cascade: a career is retired, never deleted, and a past review
    -- keeps its reference (G-b exceptions), so this key only ever refuses a deletion of the career.
    career_id           VARCHAR(10),
    -- The text extracted from the file, kept so that every quoted line can be checked against what was reviewed.
    submitted_cv        TEXT         NOT NULL,
    -- The three fixed panels, the Relevance panel with a career, and the counts of the checks (never shown).
    structured_feedback JSONB        NOT NULL,
    -- The passages the review was given (G-e point 7): no foreign key to kb_passages, so re-curating the knowledge
    -- base never erases the evidence.
    grounding           JSONB        NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL,
    CONSTRAINT fk_cv_reviews_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_cv_reviews_career FOREIGN KEY (career_id) REFERENCES career_records (career_id)
);

CREATE INDEX ix_cv_reviews_user ON cv_reviews (user_id, created_at);
