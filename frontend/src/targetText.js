// Decision 149: a career outside the catalogue as a target for CV coaching, interview practice and a CV version. A direction's profile
// is written by the model, once per title, and shared; every screen that shows one says so in these words, beside the career it names.

/** The one sentence wherever a target is a direction: the coaching review, the practice transcript, the CV builder and the forms. */
export const MODEL_WRITTEN = 'A direction written by the model, not checked by us.'

/** The coaching review's line over a direction's requirements, in place of the career's. */
export const FROM_DIRECTION =
  "No job description was given, so these are the direction's skills, knowledge areas and tools, as the model wrote them."

/** While a direction handed over from Careers (or chosen in the picker) has its profile read or written. */
export const WRITING_PROFILE = (title) => `Getting “${title}” ready. A new career takes a few seconds, once.`

/** A target names a direction when its id has that prefix (`direction:12`). */
export const isDirection = (target) => typeof target === 'string' && target.startsWith('direction:')
