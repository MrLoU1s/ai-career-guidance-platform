-- Decision 150 (Sprint SP): the gap log's new kind, DIRECTION. Every time a student acts on a career outside the catalogue (a coaching
-- run, a practice session, a CV version aimed at it, or a title typed under "Something else") one is added to the day's count for the
-- direction's normalised title, so the directions students reach for most are the catalogue's growth list (design record X3).
-- Like the other kinds it holds no user and no student text: a count by day, kind, topic and version, where the topic is a career's
-- title (a public name, never a student's words) and the version is the careers dataset the catalogue lacked it in. A row cannot say
-- who acted, so FR-10's deletion has nothing to remove and a purge leaves the table as it is.
ALTER TABLE gap_log DROP CONSTRAINT ck_gap_log_kind;
ALTER TABLE gap_log ADD CONSTRAINT ck_gap_log_kind CHECK (kind IN ('NOT_COVERED', 'UNHELPFUL', 'WEB', 'DIRECTION'));
