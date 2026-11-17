-- Decision 154: the administrator's console. Three small additions, none of which holds anything a student wrote.
--
-- users.created_at: when the account was made, so "new accounts today" and "new accounts" (under 7 days) can be shown. Accounts that
-- already exist are given the time they agreed to the consent statement, which for a self-made account is the moment it was created;
-- an administrator's account has none and stays empty. New rows get the time the row is written.
ALTER TABLE users ADD COLUMN created_at TIMESTAMPTZ;
UPDATE users SET created_at = consented_at WHERE created_at IS NULL;
ALTER TABLE users ALTER COLUMN created_at SET DEFAULT now();

-- admin_actions (V37): why a student was deactivated, from a fixed list (never free text, so it cannot hold personal data), and how an
-- import ended (APPLIED, NO_CHANGE or REFUSED).
ALTER TABLE admin_actions ADD COLUMN reason  VARCHAR(20);
ALTER TABLE admin_actions ADD COLUMN outcome VARCHAR(20);

-- A setting the administrator changes while the server runs. Today only 'sign_up_open' ('true' or 'false'); a missing row means the
-- server's own setting (SIGNUP_OPEN) applies. Closing sign-up in a flood cannot wait for a restart of the backend.
CREATE TABLE app_settings (
    name        VARCHAR(40)  PRIMARY KEY,
    value       VARCHAR(40)  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
