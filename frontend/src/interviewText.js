import { jobLabel } from './jobLabel.js'
import { directionTag } from './targetText.js'
// The words the Interview Practice screens add of their own (derived copy, Decision 52(a); FR-06, version 2: Decision 99). Everything
// else they show is the server's, as sent: each question, the points, the feedback, the follow-ups and the refusals. Nothing here names
// a score, a mark, a grade, a rating or a readiness: FR-06 forbids showing one, and a test holds that.

export const HEADING = 'Interview practice'
export const INTRO = 'Practise answering the questions a career’s interviews ask, one answer at a time.'
export const HOW_IT_WORKS =
  'Choose a career, and a job description if you have one. You will be asked questions in the way that field interviews: why you want the work, examples from your experience, and technical or situational questions. After each answer you see which points a strong answer covers that yours did, and which it did not yet.'

export const CAREER_LABEL = 'Career to practise for'
export const CHOOSE_CAREER = 'Choose a career'
export const LOADING_CAREERS = 'Loading the careers…'
export const NO_CAREERS = 'There are no careers to practise for yet.'

export const JOB_LABEL = 'Job description (optional)'
export const JOB_HELP =
  'With a job description, the questions test what the job asks for. Without one, they test what the career asks for.'
export const NO_JOB = 'No job description'
export const LOADING_JOBS = 'Loading your job descriptions…'
export const jobOption = (job) => `${job.title} · ${job.words} words`
export const ADD_JOB = 'Paste a new job description'
export const JOB_TITLE_LABEL = 'Name it (optional)'
export const JOB_TEXT_LABEL = 'The job description'
export const KEEP_JOB = 'Keep this job description'

// Where the examples will come from (Decision 74): chosen before the session starts, optional, and sent only when chosen.
export const EXAMPLE_KIND_LABEL = 'Where will your examples come from?'
export const EXAMPLE_KINDS = [
  { value: '', label: 'No preference' },
  { value: 'study', label: 'Study or projects' },
  { value: 'volunteering', label: 'Volunteering' },
  { value: 'work', label: 'Paid work or work experience' },
]

export const START = 'Start practice'
/** Said beside the career when "Start practice" is pressed without one (T-03: the button stays enabled and says what it needs). */
export const NEEDS_CAREER = 'Choose a career first.'
/** Said beside the box when "Keep this job description" is pressed with nothing in it (T-03). */
export const NEEDS_JOB_TEXT = 'Paste the job description first.'
export const STARTING = 'Starting…'

export const PAST_SESSIONS = 'Your practice sessions'
// Sprint 8E.5: the session to go back to, first on the page, and the one group the form is
export const CONTINUE_HEADING = 'Continue where you left off'
export const PRACTICE_GROUP = 'Set up a practice'
export const LOADING_SESSIONS = 'Loading your sessions…'
export const NO_SESSIONS = 'No practice sessions yet.'
// T-15 (Sprint 8C.4, layer 6): the button an empty list of sessions ends in; it takes the student to the career field above
export const PRACTISE_FIRST = 'Choose a career to practise for'
export const EARLIER_SESSIONS = 'From the earlier version (read only)'
export const STATUS_TAG = { PREPARING: 'being prepared', READY: 'in progress', FINISHED: 'finished', FAILED: 'could not be prepared' }

// The history of the Interview tab (Sprint 8E.2): a row is the career, then the job description's name when there is one, and one quiet line,
// how far the session went and its state. No model is asked for a title.
export const HISTORY_OPEN = 'Open your practice sessions'
export const HISTORY_SEARCH = 'Search practice sessions'
export const HISTORY_SEARCH_PLACEHOLDER = 'Search titles'
export const historyNone = (query) => `No practice session matches “${query}”.`
export const sessionTitle = (session) => [session.career.title, session.jobTitle].filter(Boolean).join(' · ')
export const sessionQuiet = (session) =>
  [`${session.answered} of ${session.planned} answered · ${STATUS_TAG[session.status] ?? session.status}`, directionTag(session)]
    .filter(Boolean)
    .join(' · ')
export const EARLIER_QUIET = 'From the earlier version'

/** One line of the list: the career (and job), when it began, and how far it went. */
export function sessionLabel(session, formatted) {
  const job = session.jobTitle ? ` (${session.jobTitle})` : ''
  return `${session.career.title}${job} · ${formatted} · ${session.answered} of ${session.planned} answered`
}
export const earlierLabel = (session, formatted) => `${session.careerTitle ?? 'A career'} · ${formatted}`

// I6: progress across sessions, by rule from the finished sessions: no score.
export const PROGRESS_HEADING = 'Your practice so far'
export const PRACTISED = 'What you have practised'
export const RETURNING = 'Keeps coming back'
export const RETURNING_HELP = 'In two or more sessions, your answers on these left out points a strong answer covers.'
export const sessionsCount = (n) => `${n} ${n === 1 ? 'session' : 'sessions'}`

// One session.
export const BACK_TO_LIST = 'Back to Interview practice'
export const SESSION_LOADING = 'Loading the session…'
// T-17 (Sprint 8C.4, layer 6): the heading of a session until its career arrives, and of one that is not there
export const SESSION_TITLE = 'Practice session'
export const EARLIER_TITLE = 'Earlier practice'
export const sessionHeading = (careerTitle) => `Practice interview: ${careerTitle}`
export const forJob = (jobTitle) => `For the job: ${jobLabel(jobTitle)}`
export const PREPARING_STAGES = {
  requirements: 'Reading what the job asks for…',
  questions: 'Planning questions in the way this field interviews…',
  points: 'Working out what a strong answer to each question covers…',
}
export const PREPARING_NOTE = 'This takes up to a minute. You can leave this page; the session will be ready when you come back.'
export const PREPARE_POLL_MS = 2500

/** How often the list of sessions is read again while one of them is being prepared, and the student is looking (T-23). */
export const SESSIONS_POLL_MS = 5000
export const progressLine = (asked, planned) => `Question ${asked} of ${planned}`

export const questionHeading = (number, planned, formatName) => `Question ${number} of ${planned} · ${formatName}`
export const TESTS = 'It tests'
export const theJobSays = (quote) => `The job description says: "${quote}"`
export const HOW_FIELD = 'How this field interviews'
export const DRAW_ON = 'You could draw on'
export const DRAW_FROM = { memory: 'A story you kept', cv: 'From your CV' }

export const YOUR_ANSWER = 'Your answer'
export const SKIPPED = 'You skipped this question.'
export const MOVED_ON = 'You moved on from the follow-up.'
export const followUpLabel = (kind) => (kind === 'harder' ? 'A harder follow-up' : 'Follow-up')
export const COVERED = 'Your answer covered'
export const COVERED_BEFORE = 'Covered in your earlier answer'
export const MISSED = 'A strong answer would also cover'
export const youSaid = (quote) => `You said: "${quote}"`
export const STRONG = 'What was strong'
export const methodHeading = (label) => `The method: ${label}`
export const exampleHeading = (method) => `An example by a fictional candidate (${method})`
export const EXAMPLE_NOTE = 'It shows the shape of an answer. Use your own experience, never these words.'
export const SOURCE_PREFIX = 'From'
export const WORDING_DROPPED = 'Part of the feedback was left out because it did not keep to the rules for feedback.'
export const STRONGER = 'Show a stronger version'
export const STRONGER_WORKING = 'Writing…'
export const PLACEHOLDER_NOTE = 'Replace anything in square brackets with what really happened, or leave it out.'

export const ANSWER_LABEL = 'Your answer'
export const FOLLOW_UP_LABEL = 'Your answer to the follow-up'
export const ANSWER_PLACEHOLDER = 'Write your answer here…'
export const SEND_ANSWER = 'Send answer'
/** Said under the box when "Send answer" is pressed with it empty (T-03: the button stays enabled and says what it needs). */
export const NEEDS_ANSWER = 'Write your answer first, or skip the question.'
export const SENDING = 'Reading your answer…'
export const SKIP = 'Skip this question'
export const SKIP_SHORT = 'Skip'
export const MOVE_ON_SHORT = 'Move on'
export const NEXT_QUESTION = 'Next question'
export const WHY_ASKED = 'Why this is asked'
export const MOVE_ON = 'Move on to the next question'
export const END = 'End the practice'
/** The sheet that asks before a practice ends (T-11): ending is final, so it asks first, in words that say what happens. */
export const END_TITLE = 'End the practice?'
/** What the sheet says it will do, with how far the student has got and that what they did is kept (the redesign's phase 2). */
export const endWarning = (answered, planned) =>
  `${answered} of ${planned} answered. Your answers and the feedback are kept and you get your report. The questions you have not reached are left out, and a finished practice cannot be taken up again.`
export const END_WARNING =
  'The questions you have not reached are left out, and you get your report on the ones you answered. A finished practice cannot be taken up again.'
export const charactersLeft = (length, max) => `${length.toLocaleString('en-GB')} of ${max.toLocaleString('en-GB')} characters`

// The end (I6).
export const REPORT_HEADING = 'Your session'
export const REPORT_NOT_ANSWERED = 'Not answered.'
export const TO_WORK_ON = 'To work on next time'
export const NOTHING_TO_WORK_ON = 'Every question you answered covered all its points.'
export const storiesOffered = (n) =>
  n === 1
    ? 'One story you told is waiting for you to keep, in Memory, in Settings. Once kept, it is in Stories on your You screen.'
    : `${n} stories you told are waiting for you to keep, in Memory, in Settings. Once kept, they are in Stories on your You screen.`
export const FINISHED_NOTE = 'This practice session is finished. Your answers and the feedback are kept here.'
export const START_ANOTHER = 'Start another practice'
export const NEW_PRACTICE = 'New practice'
export const TYPING = 'Reading your answer'

/** A source of a point, named for the student from the session's list. */
export function sourceName(source) {
  if (!source) {
    return null
  }
  if (source.kind === 'job') {
    return 'the job description'
  }
  return source.title
}

// T-09 (Sprint 8C.4, layer 5): the report's summary and the line under each closed question. Counts of points, never a grade (FR-06).
export const BY_QUESTION = 'Question by question'
export const answeredOf = (answered, total) => `${answered} of ${total} ${total === 1 ? 'question' : 'questions'} answered`
export const coveredCount = (covered, missed) =>
  `${covered} ${covered === 1 ? 'point' : 'points'} covered${missed > 0 ? `, ${missed} to add` : ''}`
