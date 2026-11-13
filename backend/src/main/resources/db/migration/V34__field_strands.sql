-- Decision 146: the interest check's second layer, strands within a field.
--
-- student_picture gains the entry type 'strand': a work entry about a strand within a field (datasets/field-strands.json) rather than
-- a kind of work; its kind column holds the strand's identifier (field.slug, longer than a kind's), with a direction and a strength
-- as a work entry has. The scorer's strand term reads it to reorder careers within that field only. It comes from a line kept from
-- the check's second layer, and the student can change or remove it on "The work I want" like any work entry.
ALTER TABLE student_picture ALTER COLUMN kind TYPE VARCHAR(64);
ALTER TABLE student_picture DROP CONSTRAINT ck_student_picture_type;
ALTER TABLE student_picture ADD CONSTRAINT ck_student_picture_type
    CHECK (entry_type IN ('work', 'fact', 'rules-out', 'rules-in', 'constraint', 'strand'));
ALTER TABLE student_picture DROP CONSTRAINT ck_student_picture_work;
ALTER TABLE student_picture ADD CONSTRAINT ck_student_picture_work
    CHECK ((entry_type IN ('work', 'strand')) = (kind IS NOT NULL AND direction IS NOT NULL AND strength IS NOT NULL));
ALTER TABLE student_picture DROP CONSTRAINT ck_student_picture_value;
ALTER TABLE student_picture ADD CONSTRAINT ck_student_picture_value
    CHECK (entry_type IN ('work', 'strand') OR length(btrim(value)) > 0);

-- interest_facets.strand: the strand (an id of field-strands.json) a line kept from the second layer's say-back is about, set by the
-- check's code, as kind is for a line about a kind of work; a line has one or the other or neither, never both. A line with a strand
-- always has its direction and strength. Personal data, as the rest of the row: deleted with the account (FR-10).
ALTER TABLE interest_facets ADD COLUMN strand VARCHAR(64);
ALTER TABLE interest_facets ADD CONSTRAINT ck_interest_facets_strand
    CHECK (strand IS NULL OR (direction IS NOT NULL AND strength IS NOT NULL AND kind IS NULL));
