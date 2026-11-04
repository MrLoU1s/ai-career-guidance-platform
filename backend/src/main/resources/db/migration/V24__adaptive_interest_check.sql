-- Decision 102 (R-5, R-6; v2 plan 6.20, Sprint 6C): the adaptive interest check replaces the O*NET Mini Interest Profiler.
--
-- interest_checks: that a student took the adaptive check, when, from which version of the question bank, and the summary it gave
-- in O*NET's six kinds of interest (Decision 102(f)): up to two letters of R, I, A, S, E, C, the one the answers leaned towards most
-- first, empty when they leaned towards none. No answer to any question is kept, and no number. One row per student, the latest;
-- taking the check again replaces it. Personal data: deleted with the account (FR-10) by the cascade.
CREATE TABLE interest_checks (
    user_id      BIGINT      PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
    bank_version VARCHAR(20) NOT NULL,
    leaning      VARCHAR(2)  NOT NULL,
    taken_at     TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_interest_checks_leaning CHECK (leaning ~ '^[RIASEC]{0,2}$')
);

-- interest_facets.kind: the kind of work (an id of datasets/work-kinds.json) a line kept from the adaptive check's say-back is about,
-- set by the check's code; a line kept in the student's own edited words, from a card in a conversation, or before this migration has
-- none, and is read by the model as before. A line with a kind always has its direction and strength.
ALTER TABLE interest_facets ADD COLUMN kind VARCHAR(32);
ALTER TABLE interest_facets ADD CONSTRAINT ck_interest_facets_kind CHECK (kind IS NULL OR (direction IS NOT NULL AND strength IS NOT NULL));

-- The say-back offers up to eight lines (one per kind of work with enough evidence), so a student keeps up to eight.
ALTER TABLE interest_facets DROP CONSTRAINT ck_interest_facets_position;
ALTER TABLE interest_facets ADD CONSTRAINT ck_interest_facets_position CHECK (position BETWEEN 1 AND 8);

-- R-6: the Mini-IP's saved results (interest_results) and the anonymous pilot's past rows (interest_pilot_responses) stay; a saved
-- result is read as weak evidence until the student takes the adaptive check, which replaces it.
