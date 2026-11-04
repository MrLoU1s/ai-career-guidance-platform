-- Decision 110 (Muiyuro, 2026-11-04; task U-4): version 1's one-call CV reviews (V7) are deleted. Since Sprint 5A replaced that
-- review with CV coaching (coaching_runs, V20) nothing has written or read this table, and no screen shows its rows, so it kept
-- students' CV text for no purpose. Its index and both foreign keys go with it. The deploy's backup is the only copy kept.
DROP TABLE cv_reviews;
