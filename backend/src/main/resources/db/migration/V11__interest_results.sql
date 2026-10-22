-- The result of the interest check (Decision 83(c); where-to-start plan, Phase 2): the six scores of the O*NET Mini Interest
-- Profiler, which a student takes on the /interests screen, and nothing else of it. One row per student, the latest result only;
-- taking the check again replaces it. The student's answer to each of the 30 items is NOT stored, only the six sums (0 to 20 each),
-- the instrument and its answer scale, and when it was taken. It hangs from users, so FR-10's deletion removes it with the
-- student (DR-08; PersonalDataSchemaTest), and nothing curated refers to it, so a purge leaves the datasets untouched. The result
-- is used only to list careers linked to the student's interests and to say why each is listed; it is never given to the language
-- model (Decision 83(c)), so no prompt, memory note or summary is built from this table.
CREATE TABLE interest_results (
    user_id    BIGINT       PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
    -- the Holland types in their usual order: Realistic, Investigative, Artistic, Social, Enterprising, Conventional
    score_r    SMALLINT     NOT NULL,
    score_i    SMALLINT     NOT NULL,
    score_a    SMALLINT     NOT NULL,
    score_s    SMALLINT     NOT NULL,
    score_e    SMALLINT     NOT NULL,
    score_c    SMALLINT     NOT NULL,
    instrument VARCHAR(20)  NOT NULL,
    scale      VARCHAR(20)  NOT NULL,
    taken_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_interest_results_scores CHECK (
        score_r BETWEEN 0 AND 20 AND score_i BETWEEN 0 AND 20 AND score_a BETWEEN 0 AND 20
        AND score_s BETWEEN 0 AND 20 AND score_e BETWEEN 0 AND 20 AND score_c BETWEEN 0 AND 20),
    -- a flat profile (six equal scores) points nowhere and is never saved
    CONSTRAINT ck_interest_results_not_flat CHECK (
        NOT (score_r = score_i AND score_i = score_a AND score_a = score_s AND score_s = score_e AND score_e = score_c))
);
