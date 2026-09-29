-- Personal constraints become the two route preferences a student ticks (Decision 46, moved forward into the
-- frontend sprint by Decision 53, D7). The column and the API field keep their names (Figures 4.7 and 4.8 already
-- draw them); what changes is the content: not free text, but a subset of the ids in curation-rules.json's
-- recommender.route_preferences (avoid-internship, avoid-exam).
--
-- Free text cannot be mapped to a tick, so a profile whose list holds anything else is cleared, not guessed. The
-- count of profiles cleared is reported as a notice in the database log. Before running this on a database that
-- holds real students, count them first:
--   SELECT count(*) FROM student_profiles
--    WHERE NOT (personal_constraints <@ '["avoid-internship","avoid-exam"]'::jsonb);

DO $$
DECLARE
    cleared integer;
BEGIN
    UPDATE student_profiles
       SET personal_constraints = '[]'::jsonb
     WHERE NOT (personal_constraints <@ '["avoid-internship","avoid-exam"]'::jsonb);
    GET DIAGNOSTICS cleared = ROW_COUNT;
    RAISE NOTICE 'route preferences: % profile(s) held free-text constraints and were cleared', cleared;
END
$$;

-- The database itself now refuses free text (FR-02 acceptance: no free-text constraint field exists). The two ids
-- below must equal the rule file's; a backend test compares them.
ALTER TABLE student_profiles
    ADD CONSTRAINT ck_student_profiles_route_preferences
    CHECK (jsonb_typeof(personal_constraints) = 'array'
           AND personal_constraints <@ '["avoid-internship","avoid-exam"]'::jsonb);
