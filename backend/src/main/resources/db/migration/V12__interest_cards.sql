-- The second part of the interest check (Decision 89(d); Decision 88): the student's answers to the task cards and their ticks on the
-- title cards, kept beside the six scores, and an anonymous table for the Strathmore pilot.
--
-- interest_cards: one row for each task card answered (kind 'task', ref the card's identifier, answer -1, 0 or 1: No, Not sure, Yes)
-- and one for each career ticked on a title card (kind 'title', ref the career's identifier, answer 1). Together they re-order
-- "Careers linked to your interests" on every visit and let the reason quote the task the student said they would enjoy. They hang
-- from interest_results, which hangs from users, so deleting the result (the Profile panel's control) or the account (FR-10)
-- deletes them with it, and a save replaces the scores and these rows in one transaction. Nothing here is given to the language
-- model (Decision 83(c) holds).
CREATE TABLE interest_cards (
    user_id  BIGINT      NOT NULL REFERENCES interest_results (user_id) ON DELETE CASCADE,
    -- the order the cards were shown in: the task cards, then the title cards (at most 8 and 2)
    position SMALLINT    NOT NULL,
    kind     VARCHAR(5)  NOT NULL,
    ref      VARCHAR(20) NOT NULL,
    answer   SMALLINT    NOT NULL,
    PRIMARY KEY (user_id, kind, ref),
    CONSTRAINT ck_interest_cards_position CHECK (position BETWEEN 1 AND 10),
    CONSTRAINT ck_interest_cards_kind CHECK (kind IN ('task', 'title')),
    CONSTRAINT ck_interest_cards_answer CHECK (answer BETWEEN -1 AND 1),
    -- a tick is a Yes; an unticked career is not stored
    CONSTRAINT ck_interest_cards_tick CHECK (kind = 'task' OR answer = 1)
);

-- interest_pilot_responses: the anonymous, opt-in rows of the Strathmore pilot (Decision 89(d), (i)), written on Finish only while the
-- server setting app.interest.pilot.enabled is on and the student ticked the box. A row holds a random key, the Monday of the week it
-- was collected (the week, not the time, so that it cannot be matched to an interest_results.taken_at), the instrument, the 30 item
-- answers and the task-card answers by card identifier, and nothing else: no user, no exact time, no career tick. It is linked to
-- nobody, so it cannot be withdrawn, and the consent box says so; FR-10's purge empties the table with the accounts. No screen
-- shows it: the researcher reads it with the aggregate export in scripts/.
CREATE TABLE interest_pilot_responses (
    response_id    UUID         PRIMARY KEY,
    collected_week DATE         NOT NULL,
    instrument     VARCHAR(20)  NOT NULL,
    item_answers   SMALLINT[]   NOT NULL,
    card_answers   JSONB        NOT NULL,
    CONSTRAINT ck_interest_pilot_week CHECK (EXTRACT(ISODOW FROM collected_week) = 1),
    CONSTRAINT ck_interest_pilot_items CHECK (cardinality(item_answers) = 30)
);
