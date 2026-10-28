-- Version 2, Sprint 5A (v2 plan 6.11, item 5A.2; Decisions 97 and 98, D2): each career's distinctive knowledge areas, its tools and
-- technology and its detailed work activities, from its O*NET occupation. They are written by the documentation repository's
-- tools/occupation_extras.py into datasets/occupation-extras.csv and loaded here by the careers import beside the record, so the card,
-- the career facts the assistant reads, "What it would take" and CV coaching read one copy. Each holds the dataset's own words, joined
-- by "; " as the other list fields are; empty where O*NET lists nothing that passes the rules. Curated data, not personal data.
ALTER TABLE career_records
    ADD COLUMN knowledge  TEXT NOT NULL DEFAULT '',
    ADD COLUMN tools      TEXT NOT NULL DEFAULT '',
    ADD COLUMN activities TEXT NOT NULL DEFAULT '';
