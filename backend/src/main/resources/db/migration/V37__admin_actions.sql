-- Decision 153: a record of what an administrator did. One row for each action that changes an account, deletes personal data or imports
-- the datasets: who (the administrator's account number), what, which account it concerned (a number, never an email address or a
-- name) and when. Until now nothing recorded who had deactivated or deleted whom.
--
-- It holds no student data. The target is a bare account number; once that student's row is deleted the number leads nowhere, which is
-- why the rows survive a deletion: they are the record that a deletion happened. No key to users on either column, so deleting a student
-- neither cascades into this table nor blocks. Read it with the query in RUNBOOK.md ("The administrator's record").
CREATE TABLE admin_actions (
    id          BIGSERIAL PRIMARY KEY,
    admin_id    BIGINT       NOT NULL,
    action      VARCHAR(40)  NOT NULL,
    target_id   BIGINT,
    count       INTEGER,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX ix_admin_actions_created ON admin_actions (created_at DESC);
