-- The gap log (design record item X3): what the knowledge base did not answer well, so that Muiyuro knows what to add next. It is an
-- aggregate: for each day, kind, topic and knowledge-base version, a count. It holds NO user and NO student text, so it is not personal
-- data, hangs from no account, and is not removed by FR-10 (PersonalDataSchemaTest names it, with this reason).
--   NOT_COVERED  a question the knowledge base did not cover (the not-covered reply); topic is the nearest document category, or 'none'.
--   UNHELPFUL    an answer the student marked "Not helpful"; topic is the category of the document the answer leaned on first (or the
--                tool that built it), or 'none'. Changing the vote back takes the count down again.
-- Nothing in a row says who voted or what was asked, and counts are per day, so a row cannot be matched to a conversation.
CREATE TABLE gap_log (
    day        DATE         NOT NULL,
    kind       VARCHAR(12)  NOT NULL,
    topic      VARCHAR(60)  NOT NULL,
    kb_version VARCHAR(20)  NOT NULL,
    count      INTEGER      NOT NULL,
    PRIMARY KEY (day, kind, topic, kb_version),
    CONSTRAINT ck_gap_log_kind CHECK (kind IN ('NOT_COVERED', 'UNHELPFUL')),
    CONSTRAINT ck_gap_log_count CHECK (count >= 0)
);
