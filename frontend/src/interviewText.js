// The words the Interview Practice screens add of their own (derived copy, Decision 52(a); FR-06, item G3). Everything else they
// show is the server's, as sent: the opening, each question, the guidance, and the refusal and retry messages. Nothing here names
// a score, a mark, a grade, a rating or a readiness: FR-06 forbids showing one, and a test holds that.

export const HEADING = 'Interview practice'
export const INTRO =
  'Choose a career and practise answering questions for it, one at a time. After each answer you get written guidance on how to strengthen it.'

export const CAREER_LABEL = 'Career to practise for'
export const CHOOSE_CAREER = 'Choose a career'
export const LOADING_CAREERS = 'Loading the careers…'
export const NO_CAREERS = 'There are no careers to practise for yet.'
// Where the examples will come from (Decision 74): chosen before the session starts, optional, and sent only when chosen.
export const EXAMPLE_KIND_LABEL = 'Where will your examples come from?'
export const EXAMPLE_KINDS = [
  { value: '', label: 'No preference' },
  { value: 'study', label: 'Study or projects' },
  { value: 'volunteering', label: 'Volunteering' },
  { value: 'work', label: 'Paid work or work experience' },
]

export const START = 'Start practice'
export const STARTING = 'Starting…'

export const PAST_SESSIONS = 'Your practice sessions'
export const LOADING_SESSIONS = 'Loading your sessions…'
export const NO_SESSIONS = 'No practice sessions yet.'
export const FINISHED_TAG = 'finished'

/** One line of the list: the career, when it began, and how far it went. */
export function sessionLabel(session, formatted) {
  return `${session.careerTitle} · ${formatted} · ${session.answered} of ${session.planned} answered`
}

export const BACK_TO_LIST = 'Back to Interview practice'
export const SESSION_LOADING = 'Loading the session…'
export const ANSWER_LABEL = 'Your answer'
export const ANSWER_PLACEHOLDER = 'Write your answer here…'
export const SEND_ANSWER = 'Send answer'
export const FINISHED_NOTE = 'This practice session is finished. Your answers and the guidance are kept here, and you can read them again.'
export const START_ANOTHER = 'Start another practice'
// The words stored for the student's press of "Show me a stronger version" (Decision 83(e)); the server stores its own whatever is sent.
export const REWRITE_QUESTION = 'Show me a stronger version'

/** The count under the box, against the longest answer the server accepts. */
export function charactersLeft(length, max) {
  return `${length} of ${max} characters`
}

/** Heading of one session. */
export function sessionHeading(careerTitle) {
  return `Practice interview: ${careerTitle}`
}

/** How far a session has gone, from the server's own counts. */
export function progress(answered, planned) {
  return `${answered} of ${planned} answered`
}
