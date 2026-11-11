-- Sprint 8E.8 (second-redesign-plan.md; Decision 134; sprint-8e-specification.md, FR-12 and FR-11 as changed): the six-digit codes that
-- take the place of every emailed link, for creating an account and for choosing a new password.
--
-- A code is asked for before its account may exist, so a row cannot hang from users. It therefore holds nothing that names a person:
--   address_hash  a keyed hash (HMAC-SHA-256 with the server's signing key) of the address the code was sent to, never the address
--   code_hash     a keyed hash of the purpose, the address and the code, never the code (a plain hash of six digits could be reversed
--                 by trying the million there are; a database copy without the server's key yields neither the code nor the address)
--   purpose       register or reset
--   attempts      wrong tries so far; five cancel the code
--   used_at       when it was used, or cancelled by a newer code or by too many tries
-- A code works once and for ten minutes. Rows older than a day are deleted whenever a code is issued, and FR-10's purge empties the
-- table (AdminPersonalDataService.purgeStudents); the rows of the last hour are what the sending limits count.
CREATE TABLE account_codes (
    account_code_id BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    address_hash    VARCHAR(64)  NOT NULL,
    purpose         VARCHAR(10)  NOT NULL,
    code_hash       VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    expires_at      TIMESTAMPTZ  NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    used_at         TIMESTAMPTZ,
    CONSTRAINT ck_account_codes_purpose CHECK (purpose IN ('register', 'reset'))
);
CREATE INDEX ix_account_codes_address ON account_codes (address_hash, purpose, created_at);
CREATE INDEX ix_account_codes_created ON account_codes (created_at);
