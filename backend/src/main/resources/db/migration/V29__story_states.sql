-- Sprint 8E.4 (second-redesign-plan.md): a story the student kept has a state, so the Stories page can show what is still to be filed.
--   to-file      kept, and not yet put in the record or set aside for interviews (what a new story is)
--   in-record    the student added it to their record
--   interviews   the student kept it for interviews only
-- and the day the state last changed, from which a story still to file stops being offered in "To file" after 30 days (it stays under
-- "All"). Only a story (kind STORY) has a state. A story created after this has none written yet and is read as to-file from its
-- creation date, so no insert path has to know about this column. The state is on the student's own row: it is deleted with the account
-- by the cascade that already holds the item (FR-10, DR-08).
ALTER TABLE student_facts
    ADD COLUMN story_state    VARCHAR(12),
    ADD COLUMN story_state_at TIMESTAMPTZ;

-- the stories already kept all start as to file, from the day they were last written
UPDATE student_facts SET story_state = 'to-file', story_state_at = updated_at WHERE kind = 'STORY';

ALTER TABLE student_facts
    ADD CONSTRAINT ck_student_facts_story_state
        CHECK (story_state IS NULL OR (kind = 'STORY' AND story_state IN ('to-file', 'in-record', 'interviews')));
