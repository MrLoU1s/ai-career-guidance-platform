-- The quality overhaul of 2026-11-12 (Decisions 141 and 142).
--
-- Decision 141(d): a student keeps up to 16 lines about the work they would enjoy or would rather avoid (it was 8, Decision 95(c) and
-- V24): the exploration's new lines were being refused at the cap instead of kept.
ALTER TABLE interest_facets DROP CONSTRAINT ck_interest_facets_position;
ALTER TABLE interest_facets ADD CONSTRAINT ck_interest_facets_position CHECK (position BETWEEN 1 AND 16);

-- Decision 142: "Directions beyond the catalogue", three to five career directions the model writes from everything the student
-- confirmed and the platform's own list, labelled as the model's general knowledge and not the platform's checked data. Written once
-- for the data they were written from (data_key, as recommendation_explanations' is) so a second visit costs nothing. Personal data,
-- written from the student's own: deleted with the account (FR-10), read only by the student's own requests.
CREATE TABLE recommendation_directions (
    user_id    BIGINT       NOT NULL PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
    data_key   VARCHAR(64)  NOT NULL,
    directions TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL
);
