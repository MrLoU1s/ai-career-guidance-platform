// The words the CV Coaching screens add of their own (v2 plan 6.11; Decisions 97 and 98). Everything else they show is the server's,
// as sent: the requirements and their quotes, what the CV shows of each, the projects, the rewrites, the cited points, and every
// refusal. Coaching shows no grade of any kind, no score, percentage, rating, readiness value or verdict (FR-05's non-outputs, kept):
// a test reads every string below and the screens' source.

export const HEADING = 'CV coaching'
export const INTRO =
  'Coach your CV against a real job description, a career, or both. You will see what the job asks for, what your CV shows of each, projects that would show what is missing, and your own lines worded for the job.'

export const FILE_LABEL = 'Your CV'
export const FILE_HELP =
  'A text-based PDF or Word (.docx) file, up to 5 MB, 8 pages and 3,000 words. Scanned CVs cannot be read. Only the text is kept, never the file.'
export const CHOOSE_FILE = 'Choose a file'
export const NO_FILE = 'No file chosen'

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
export const DELETE_JOB = 'Delete'
export const LOADING_JOBS = 'Loading your job descriptions…'
export const jobOption = (job) => `${job.title} · ${job.words} words`
export const deleteJobLabel = (job) => `Delete the job description ${job.title}`

export const SUBMIT = 'Coach my CV'
export const NEEDS_TARGET = 'Choose a career, a job description, or both.'

/** The largest file the server reads (cv-coaching.max-bytes, 5 MB). A larger one is never sent. */
export const MAX_FILE_BYTES = 5 * 1024 * 1024
/** The server's own refusal (CvUnreadableException.Reason.TOO_LARGE), word for word: a test holds the two together. */
export const TOO_LARGE = 'This file is larger than 5 MB, so it cannot be read. Upload a smaller copy as a PDF or Word (.docx) file.'

// A run (C6): a background job whose parts arrive one by one. The screen reads it again every few seconds while it runs; a closed
// tab loses nothing, because the parts are stored as they are ready.
export const RUN_HEADING = (when) => `Coaching of ${when}`
export const RUN_FOR = ({ career, jobTitle }) =>
  [jobTitle ? `Job: ${jobTitle}` : null, career ? `Career: ${career.title}` : null].filter(Boolean).join(' · ')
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
}
export const PART_ORDER = ['requirements', 'evidence', 'projects', 'rewrites', 'strongCv', 'analysis']
export const PART_PENDING = 'Waiting for the parts before it.'
export const PART_RUNNING = 'Working on this part…'

export const FROM_CAREER = "No job description was given, so these are the career's own skills, knowledge areas and tools."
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
export const CV_LINE = 'The line it would earn (fill in what is in brackets)'
export const DATA_FROM = 'Data'
export const NO_GAPS = 'Your CV shows everything the job asks for, so there is no gap to build a project for.'
export const CAREER_GAP = (career) => `${career} also asks for these, which your profile does not show yet:`

export const ORIGINAL = 'Your line'
export const REWRITE = 'Worded for the job'
export const NO_REWRITES = 'No line could be rewritten without adding something you did not write.'
export const refusedNote = (count) =>
  count === 0
    ? null
    : `${count} ${count === 1 ? 'rewrite was' : 'rewrites were'} left out because ${count === 1 ? 'it' : 'they'} added a fact your line did not hold.`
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

export const PAST_RUNS = 'Past coaching'
export const NO_PAST_RUNS = 'No past coaching yet.'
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
export const pastRunLabel = (run) => [formatWhen(run.createdAt), run.jobTitle, run.career?.title].filter(Boolean).join(' · ')

/** The chosen file's size as the student reads it: "812 KB", "1.2 MB". */
export function formatSize(bytes) {
  if (bytes < 1024 * 1024) {
    return `${Math.max(1, Math.round(bytes / 1024))} KB`
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

/** How often a running run is read again. */
export const RUN_POLL_MS = 2500
