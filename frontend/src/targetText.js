// Decision 149: a career outside the catalogue as a target for CV coaching, interview practice and a CV version. A direction's profile
// is written by the model, once per title, and shared; every screen that shows one says so in these words, beside the career it names.

/** The one sentence wherever a target is a direction: the coaching review, the practice transcript, the CV builder and the forms. */
export const MODEL_WRITTEN = 'A direction written by the model, not checked by us.'

/** The coaching review's line over a direction's requirements, in place of the career's. */
export const FROM_DIRECTION =
  "No job description was given, so these are the direction's skills, the work it involves and what it takes you to know, as the model wrote them."

/** While a direction handed over from Careers (or chosen in the picker) has its profile read or written. */
export const WRITING_PROFILE = (title) => `Getting “${title}” ready. A new career takes a few seconds, once.`

// Decision 150: where a direction shows up outside the forms (a list of sessions or runs, the interview progress, the history in the sidebar
// and the drawer), it is named by its title with this short tag, so a student never mistakes the model's profile for a checked career.
export const WRITTEN_BY_MODEL = 'written by the model'

/** The tag for a session or run whose career is a direction, or null for a catalogue career or a job description alone. */
export const directionTag = (item) => (item?.career?.kind === 'direction' ? WRITTEN_BY_MODEL : null)

/** The directions a practised requirement was practised for, as the progress shows them: "Data ethics specialist (written by the model)". */
export const directionsFor = (titles) => `${titles.join(', ')} (${WRITTEN_BY_MODEL})`

/** A target names a direction when its id has that prefix (`direction:12`). */
export const isDirection = (target) => typeof target === 'string' && target.startsWith('direction:')
