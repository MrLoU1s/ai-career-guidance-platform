-- The UI redesign, phase 3 (Decision 132): a student's name, shown only inside the app, and how the app addresses them. The name is
-- never sent to the language model (OutboundRedactor's rule is unchanged). Both hang from the users row, so FR-10's deletion removes them
-- with the student (DR-08).
ALTER TABLE users ADD COLUMN display_name VARCHAR(80);
ALTER TABLE users ADD COLUMN address_as VARCHAR(12) NOT NULL DEFAULT 'FIRST_NAME'
    CHECK (address_as IN ('FIRST_NAME', 'FULL_NAME', 'NONE'));
