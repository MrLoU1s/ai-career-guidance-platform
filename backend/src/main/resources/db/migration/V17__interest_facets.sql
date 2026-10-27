-- Version 2, Sprint 4A (v2 plan 6.10; Decision 95): the interest check's second part is written by the language model, and what the
-- student keeps from it are facets, a few words each about the work they would enjoy.
--
-- Decision 89's task cards are gone, and so are the answers to them, which were personal data: the table is dropped with its rows,
-- and the anonymous pilot table keeps only the Mini-IP part (its card answers are dropped with their column). The pilot's other
-- columns, its setting and its export are unchanged.
DROP TABLE interest_cards;

ALTER TABLE interest_pilot_responses DROP COLUMN card_answers;

-- interest_facets: what the student kept, on their own press, from the say-back at the end of the interest check (source 'check')
-- or from a card the assistant offered in a guided exploration (source 'conversation'). At most six; the text is the model's
-- words or the student's own edit of them, cleaned like a memory item. A facet is the student's profile, not their memory: it
-- stays when memory is off, is read into the student block and orders "Careers linked to your interests". A check that saves
-- facets replaces every facet; the Profile screen's control deletes them with the interest result; deleting the account deletes
-- them (FR-10). The answers the facets came from are never stored.
CREATE TABLE interest_facets (
    facet_id   BIGSERIAL    PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    position   SMALLINT     NOT NULL,
    content    VARCHAR(160) NOT NULL,
    source     VARCHAR(12)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_interest_facets_position UNIQUE (user_id, position),
    CONSTRAINT ck_interest_facets_position CHECK (position BETWEEN 1 AND 6),
    CONSTRAINT ck_interest_facets_source CHECK (source IN ('check', 'conversation')),
    CONSTRAINT ck_interest_facets_content CHECK (length(btrim(content)) > 0)
);

-- The adaptive questions are a model use of their own, so their model can move without the chat's and their tokens are counted
-- apart in llm_usage.
ALTER TABLE llm_usage DROP CONSTRAINT ck_llm_usage_use;
ALTER TABLE llm_usage ADD CONSTRAINT ck_llm_usage_use CHECK (use IN ('chat', 'coaching', 'interview', 'background', 'interest'));
