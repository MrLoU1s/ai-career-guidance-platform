// When the CV Review screen changes what it says while a review is on its way (cv-review-sprint-specification.md,
// Part 6; R2). Kept in a module of their own so that tests can shorten them instead of waiting real minutes.

/**
 * After this long the progress text admits the review is slow. On the hosted model a review is expected to take about a
 * minute and the server gives up at three (Decision 90), so 90 s marks "longer than usual" without crying wolf.
 */
export const REVIEW_SLOW_AFTER_MS = 90_000
