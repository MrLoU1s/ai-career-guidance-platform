// When the chat screen changes what it says while an answer is on its way (Decision 53, D4 and D5).
// Kept in a module of their own so that tests can shorten them instead of waiting a real minute.

/**
 * After this long the progress text admits the answer is slow. An answer takes a few seconds on the hosted model and the
 * server gives up at 60 s (Decision 90), so 20 s marks "longer than usual" without crying wolf.
 */
export const SLOW_AFTER_MS = 20_000

/** How often the page asks whether its own question is waiting for the model (D5), only while one is in flight. */
export const STATUS_POLL_MS = 5_000
