// When the CV Review screen changes what it says while a review is on its way (cv-review-sprint-specification.md,
// Part 6; R2). Kept in a module of their own so that tests can shorten them instead of waiting four real minutes.

/**
 * After this long the progress text admits the review is slow. A review is expected to take two to four minutes (the
 * slowest of 20 measured was 342 s) and the server gives up at ten (Decision 61(b)), so five minutes marks "longer than
 * usual" without crying wolf.
 */
export const REVIEW_SLOW_AFTER_MS = 300_000
