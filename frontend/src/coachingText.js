import { jobLabel } from './jobLabel.js'
import { directionTag } from './targetText.js'
// The words the CV Coaching screens add of their own (v2 plan 6.11; Decisions 97 and 98). Everything else they show is the server's,
// as sent: the requirements and their quotes, what the CV shows of each, the projects, the rewrites, the cited points, and every
// refusal. Coaching shows no grade of any kind, no score, percentage, rating, readiness value or verdict (FR-05's non-outputs, kept):
// a test reads every string below and the screens' source.

export const HEADING = 'CV coaching'
export const INTRO = 'Coach your CV against a real job description, a career, or both.'
// T-15 (Sprint 8C.4, layer 6): what the screen said at its head before, kept whole behind "How this works"
export const HOW_IT_WORKS =
  'You will see what the job asks for, what your CV shows of each, projects built on what you already have that would show what is missing, your own lines worded for the job, and how screening software may read your file.'

export const FILE_LABEL = 'Your CV'
export const FILE_HELP =
  'A text-based PDF or Word (.docx) file, up to 5 MB, 8 pages and 3,000 words. Scanned CVs cannot be read. Only the text is kept, never the file.'
export const CHOOSE_FILE = 'Choose a file'

export const CAREER_LABEL = 'Career (optional)'
export const NO_TARGET_CAREER = 'No career'
export const CAREER_HELP = "With a career, coaching adds what the career asks for that your profile does not show yet."
export const LOADING_CAREERS = 'Loading careers…'

export const JOB_HEADING = 'Job description (optional)'
export const JOB_HELP =
  'Paste a job advert or upload it (PDF, Word or a text file). It is kept for you to use again, and you can delete it at any time.'
export const NO_JOB = 'No job description'
export const JOB_TITLE_LABEL = 'Name it (optional)'
export const JOB_TEXT_LABEL = 'Paste the job description'
export const KEEP_JOB = 'Keep this job description'
export const UPLOAD_JOB = 'Upload a job description'
/** The undo notice's words after a job description is deleted (T-11). */
export const JOB_DELETED = 'Job description deleted.'
export const LOADING_JOBS = 'Loading your job descriptions…'
export const jobOption = (job) => `${jobLabel(job.title)} · ${job.words} words`
export const deleteJobLabel = (job) => `Delete the job description ${jobLabel(job.title)}`

export const SUBMIT = 'Coach my CV'
// Sprint 8E.5: the screen's two short groups
export const YOUR_CV = 'Your CV'
export const COACH_AGAINST = 'What to coach it against'
export const NEEDS_TARGET = 'Choose a career, a job description, or both.'
/** Said beside the file control when "Coach my CV" is pressed without a CV (T-03: the button stays enabled and says what it needs). */
export const NEEDS_FILE = 'Choose your CV file first.'
/** Said beside the box when "Keep this job description" is pressed with nothing in it (T-03). */
export const NEEDS_JOB_TEXT = 'Paste the job description first.'

/** The largest file the server reads (cv-coaching.max-bytes, 5 MB). A larger one is never sent. */
export const MAX_FILE_BYTES = 5 * 1024 * 1024
/** The server's own refusal (CvUnreadableException.Reason.TOO_LARGE), word for word: a test holds the two together. */
export const TOO_LARGE = 'This file is larger than 5 MB, so it cannot be read. Upload a smaller copy as a PDF or Word (.docx) file.'

// A run (C6): a background job whose parts arrive one by one. The screen reads it again every few seconds while it runs; a closed
// tab loses nothing, because the parts are stored as they are ready.
export const RUN_HEADING = (when) => `Coaching of ${when}`
export const RUN_FOR = ({ career, jobTitle }) =>
  [jobTitle ? `Job: ${jobLabel(jobTitle)}` : null, career ? `Career: ${career.title}` : null].filter(Boolean).join(' · ')
export const RUNNING =
  'Your CV is being coached. Each part appears here as soon as it is ready, usually within a minute or two. You can leave this page and come back: nothing is lost.'
export const INTERRUPTED = 'This coaching stopped before it finished. The parts below are the ones it completed. You can run it again.'
export const LOADING_RUN = 'Loading the coaching…'
export const START_NEW = 'Coach another CV'
export const DISCUSS = 'Discuss this coaching'

export const PART_TITLES = {
  requirements: 'What the job asks for',
  evidence: 'What your CV shows of each',
  projects: 'Projects that would show what is missing',
  rewrites: 'Your lines, worded for the job',
  strongCv: 'What a strong CV for this work shows',
  analysis: 'What your CV shows on its own',
  screening: 'How screening software may read this file',
}
export const PART_ORDER = ['requirements', 'evidence', 'projects', 'rewrites', 'strongCv', 'analysis', 'screening']
export const PART_PENDING = 'Waiting for the parts before it.'
// The summary a run opens on, and the line under each part's title while it is closed (T-09, Sprint 8C.4 layer 5). Counts of what the run
// holds, never a grade: coaching shows no score, percentage, rating or readiness (FR-05).
export const partsReady = (done, total) => `${done} of ${total} parts ready`
export const evidenceCounts = ({ shown, partly, missing }) => `What your CV shows: ${shown} shown, ${partly} partly shown, ${missing} not shown yet`
export const projectsCount = (n) => (n === 0 ? 'No gap to build a project for' : `${n} ${n === 1 ? 'project' : 'projects'} to show what is missing`)
export const projectsLine = (n) => (n === 0 ? 'No gap to build a project for' : `${n} ${n === 1 ? 'project' : 'projects'}`)
export const PART_FAILED = 'Could not be made'
export const PART_ABSENT = 'Not part of this coaching'
export const requirementsCount = (n) => `${n} ${n === 1 ? 'requirement' : 'requirements'}`
export const evidenceLine = (n) => `${n} ${n === 1 ? 'requirement' : 'requirements'} checked against your CV`
export const rewritesCount = (n) => (n === 0 ? 'No line rewritten' : `${n} ${n === 1 ? 'line' : 'lines'} reworded`)
export const pointsCount = (n) => `${n} ${n === 1 ? 'point' : 'points'}`
export const lookAtCount = (n) => (n === 0 ? 'Nothing needs a second look' : `${n} ${n === 1 ? 'thing' : 'things'} to look at`)
export const fixCount = (n) => (n === 0 ? 'Nothing to change' : `${n} ${n === 1 ? 'thing' : 'things'} to change`)
export const PART_RUNNING = 'Working on this part…'

export const FROM_CAREER =
  "No job description was given, so these are what the career asks for: its skills, the work it involves, some of what it takes you to know, and the way into it."
export const REQUIRED = 'Required'
export const PREFERRED = 'Preferred'
export const theJobSays = (quote) => `The job description says: "${quote}"`

export const STATUS_WORDS = { shown: 'Shown', partly: 'Partly shown', missing: 'Not shown yet' }
export const yourLine = (quote) => `Your line: "${quote}"`

export const PROJECT_FOR = (requirement) => `For: ${requirement}`
export const STACK = 'Uses'
export const WEEKS = (weeks) => `About ${weeks} ${weeks === 1 ? 'week' : 'weeks'}, part time`
export const MILESTONES = 'Steps'
export const SHOW_IT = 'How to show it'
export const CV_LINE = 'The line it would earn on your CV'
// Decision 100(e): beside every project's line, word for word as the plan gives it; nothing is printed on the CV itself.
export const PROJECT_NOTICE =
  'This project is here to show what it could look like on your CV. Build it before you send this CV, and make sure you can explain it in an interview.'
export const BUILDS_ON = 'Builds on'
export const DATA_FROM = 'Data'
export const NO_GAPS =
  'No project is suggested. Either your CV already shows what is asked, or what is missing is a qualification or a licence, which a project cannot stand in for, or no safe project fitted.'
export const CAREER_GAP = (career) => `${career} also asks for these, which your profile does not show yet:`

export const ORIGINAL = 'Your line'
export const REWRITE = 'Worded for the job'
export const NO_REWRITES = 'No line of your CV was rewritten for this job.'
// Decision 100(e): a rewrite that adds something is shown, never refused, and says what it adds.
export const addsNote = (facts) =>
  `This adds what your line did not say: ${facts.join(', ')}. Keep it only if it is true, and make sure you can explain it.`
export const PLACEHOLDER_NOTE = 'Replace anything in square brackets with your own figure or name, or leave it out.'

export const SOURCES = 'Sources'
export const SOURCES_AND_CREDITS = 'Sources and credits'
export const OUTSIDE_KENYA =
  'Some of this guidance comes from the UK National Careers Service and other sources outside Kenya. Practice in Kenya may differ.'

// Decision 75: what is read straight off the CV's text, with no model.
export const LOOK_AT_TITLE = 'Things to look at'
export const ANALYSIS_NOTE =
  "This part is read straight from your CV's text, without a model. A PDF can break lines in odd places, so \"I could not find\" means the text did not show it, not that it is absent."
export const NOTHING_TO_LOOK_AT = 'Nothing in these checks needs a second look.'
export const lookAtText = ({ finding, quotes, advice }) =>
  [finding, ...(quotes ?? []).map((quote) => `Your line: "${quote}".`), advice].join(' ')

// Decision 100(f): how screening software may read the file, by rule. The one place coaching names the software.
export const SCREENING_NOTE =
  'Some employers put applications through screening software, often called an applicant tracking system or ATS, before a person reads them. This part is read straight from your file, without a model: it shows your text in the order a simple reader takes it, and what in the file such software may misread. It says nothing about what any one employer uses.'
export const ORDER_TITLE = 'Your text, in the order it was read from the file'
export const ORDER_HELP = 'If the lines below jump between sections, software that reads the same way may mix them too.'
export const FIX = 'What to do'
export const fromGuidance = (titles) => `From the knowledge base: ${titles.join('; ')}.`
export const NOTHING_TO_FIX = 'Nothing in these checks looks hard for screening software to read.'
export const SCREENING_ABSENT = 'This coaching was run before this part existed. Coach your CV again to see it.'

export const PAST_RUNS = 'Past coaching'
export const NO_PAST_RUNS = 'No past coaching yet.'
// T-15 (Sprint 8C.4, layer 6): the button an empty list of past coaching ends in; it takes the student to the CV field above
export const COACH_FIRST = 'Choose a CV to coach'
export const LOADING_PAST_RUNS = 'Loading past coaching…'

const when = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})
/** "10 Oct 2026, 09:41", in the reader's own time zone. */
export const formatWhen = (instant) => when.format(new Date(instant))
/** What each run in the list says it is doing (T-23, ST-10): one word beside it, so a run at work, a finished one and one that stopped are told apart. */
export const RUN_STATUS = { RUNNING: 'Working', DONE: 'Ready', FAILED: 'Interrupted' }

/** How often the list is read again while one of its runs is at work, and the student is looking. */
export const LIST_POLL_MS = 5000

// The history of the CV tab (Sprint 8E.2): a row is the career, then the job description's name when there is one, and one quiet line, the
// run's status. No model is asked for a title. A run with neither is named by its date.
export const HISTORY_OPEN = 'Open your past coaching'
export const HISTORY_SEARCH = 'Search past coaching'
export const HISTORY_SEARCH_PLACEHOLDER = 'Search titles'
export const historyNone = (query) => `No coaching matches “${query}”.`
/** A run's quiet line in the history: its status, and the tag when it was coached against a direction beyond the catalogue (Decision 150). */
export const runQuiet = (run) => [RUN_STATUS[run.status] ?? run.status, directionTag(run)].filter(Boolean).join(' · ')
export const runTitle = (run) => [run.career?.title, run.jobTitle].filter(Boolean).join(' · ') || formatWhen(run.createdAt)

export const pastRunLabel = (run) => [formatWhen(run.createdAt), run.jobTitle, run.career?.title].filter(Boolean).join(' · ')

/** How often a running run is read again. */
export const RUN_POLL_MS = 2500
