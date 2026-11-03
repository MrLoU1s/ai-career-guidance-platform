-- Decision 102(a), R-1: each line a student kept from the interest check carries a direction (for: work they would enjoy;
-- against: work they would rather avoid) and a strength, recorded by the model as fields, never by a word list, and without
-- changing the line's words. Both are null until the line is labelled; an unlabelled line is neutral in every ranking (it never
-- lifts a career and is never shown as a reason). Lines kept before this migration are labelled once by the background job.
ALTER TABLE interest_facets
    ADD COLUMN direction text CHECK (direction IN ('for', 'against')),
    ADD COLUMN strength text CHECK (strength IN ('strong', 'mild')),
    ADD CONSTRAINT interest_facets_label_whole CHECK ((direction IS NULL) = (strength IS NULL));
