-- Sprint 8E.7 (second-redesign-plan.md; Decisions 136 and 137; sprint-8e-specification.md, "FR-13 (as changed)" and "Skills in one place").
--
-- 1. An entry of the record may say where: a town, a campus, "Remote". Every kind but a skill, which stays a name alone. Dates
--    (start_text, end_text), separate lines (lines) and a link (link) were already columns of an entry (V25), so nothing else is added,
--    and no existing value is rewritten: every entry reads back exactly as it was, with no location.
ALTER TABLE record_entries ADD COLUMN location VARCHAR(80);
ALTER TABLE record_entries ADD CONSTRAINT ck_record_entries_location CHECK (kind <> 'skill' OR location IS NULL);

-- 2. Skills are kept in one place, the record. Each profile's declared skills that the student's record does not already hold (compared
--    without case or surrounding spaces, and once where the profile itself repeated one) become skill entries, in the profile's order,
--    after any skill entries the record already had. Then the profile's column goes: the profile's chips, the ranking and everything
--    else that read it read the record's skill entries. Personal data, deleted with the account by record_entries' cascade as before.
INSERT INTO record_entries (user_id, kind, title, lines, source, created_at, updated_at)
SELECT p.user_id, 'skill', left(btrim(s.skill), 150), '[]'::jsonb, 'form', now(), now()
FROM student_profiles p
CROSS JOIN LATERAL jsonb_array_elements_text(p.declared_skills) WITH ORDINALITY AS s(skill, ord)
WHERE btrim(s.skill) <> ''
  AND NOT EXISTS (
        SELECT 1 FROM record_entries r
        WHERE r.user_id = p.user_id AND r.kind = 'skill' AND lower(btrim(r.title)) = lower(btrim(s.skill)))
  AND NOT EXISTS (
        SELECT 1 FROM jsonb_array_elements_text(p.declared_skills) WITH ORDINALITY AS d(skill, ord)
        WHERE d.ord < s.ord AND lower(btrim(d.skill)) = lower(btrim(s.skill)))
ORDER BY p.user_id, s.ord;

ALTER TABLE student_profiles DROP COLUMN declared_skills;
