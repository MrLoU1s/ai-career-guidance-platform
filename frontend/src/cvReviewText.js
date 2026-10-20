// The words the CV Review screen adds of its own (derived copy, Decision 52(a); cv-review-sprint-specification.md,
// Part 6, CR1). Everything else it shows is the server's, as sent: the suggestions, the career's skills, the document
// titles, and every refusal message. FR-05 forbids showing a grade of any kind, a verdict or a rewrite, so nothing here
// names one: a test reads every string below and the screen's source.

export const HEADING = 'CV review'

export const FILE_LABEL = 'Your CV'
export const FILE_HELP =
  'A text-based PDF or Word (.docx) file, up to 5 MB and 4 pages. Scanned CVs cannot be read. Your file is read and not kept.'
export const CHOOSE_FILE = 'Choose a file'
export const NO_FILE = 'No file chosen'

export const CAREER_LABEL = 'Target career (optional)'
export const NO_TARGET_CAREER = 'No target career'
export const CAREER_HELP = "With a career, the review adds a section on that career's required skills."
export const LOADING_CAREERS = 'Loading careers…'

export const SUBMIT = 'Review this CV'

// While the review runs: a plain request and response (NFR-10), so one honest sentence and no percentage or countdown.
// Measured on the development machine on 2026-10-16 under Decision 61's limits (20 reviews): median 142 s, 90th
// percentile 220 s, slowest 342 s, against the server's limit of 600 s. The server's own figures wait for a deployment.
// The sentence is Decision 61(f): the wait is stated, not engineered away.
export const PROGRESS = 'Reading your CV and writing feedback. This usually takes two to four minutes.'
export const SLOW = 'This is taking longer than usual. It can take up to ten minutes.'
export const NEXT_IN_LINE = 'Your review is next in line.'

export const PANELS = [
  { key: 'content', title: 'Content' },
  { key: 'structure', title: 'Structure' },
  { key: 'presentation', title: 'Presentation' },
]
export const NO_SUGGESTIONS = 'No suggestions for this section.'

// Decision 75: what is read straight off the CV's text, with no model. A finding is a check on the text and never a verdict, and the
// student's own line is quoted so they can see what was read.
export const SHOWS_TITLE = 'What your CV shows'
export const LOOK_AT_TITLE = 'Things to look at'
export const ANALYSIS_NOTE =
  "These two sections are read straight from your CV's text, without a model. A PDF can break lines in odd places, so \"I could not find\" means the text did not show it, not that it is absent."
export const NOTHING_TO_LOOK_AT = 'Nothing in these checks needs a second look.'
/** One check: what was found (or not), the student's own line(s) it is about, and the guidance that applies. */
export const lookAtText = ({ finding, quotes, advice }) =>
  [finding, ...(quotes ?? []).map((quote) => `Your line: "${quote}".`), advice].join(' ')

export const RETRIEVED_FROM = 'Retrieved from:'
export const SOURCES_AND_CREDITS = 'Sources and credits'
// True of every review, because every review is grounded in the same CV-preparation passages and none of them is
// Kenyan (Decision 49: a country's convention is never passed off as Kenyan practice; the Decision 58 amendment).
export const OUTSIDE_KENYA =
  'Some of this guidance comes from the UK National Careers Service and other sources outside Kenya. Practice in Kenya may differ.'

/** The largest file the server reads (cv-review.max-bytes, 5 MB). A larger one is never sent. */
export const MAX_FILE_BYTES = 5 * 1024 * 1024
/** The server's own refusal (CvUnreadableException.Reason.TOO_LARGE), word for word: a test holds the two together. */
export const TOO_LARGE =
  'This file is larger than 5 MB, so it cannot be read. Upload a smaller copy of your CV as a PDF or Word (.docx) file.'

export const requiredSkillsHeading = (career) => `Required skills for ${career}`
export const skillShown = (skill, quote) => `${skill}: shown, in the line "${quote}"`
export const skillNotShown = (skill) => `${skill}: not clearly shown in the CV`

/** "{section}: the line "{quote}". {change}", or "{section}: {change}" when the suggestion is about something missing. */
export function suggestionText({ section, quote, change }) {
  return quote ? `${section}: the line "${quote}". ${change}` : `${section}: ${change}`
}

export const reviewHeading = (when) => `Review of ${when}`
export const targetCareerLine = (career) => (career ? `Target career: ${career.title}` : NO_TARGET_CAREER)

// Past reviews and the opened review (Stage 3; specification Part 6, G-h point 1). A past review is read-only: the
// only control on its screen is the link back to a new one. A review that is not the student's is the server's 404
// message, shown as sent.
export const PAST_REVIEWS = 'Past reviews'
export const NO_PAST_REVIEWS = 'No past reviews yet.'
export const LOADING_PAST_REVIEWS = 'Loading past reviews…'
export const LOADING_REVIEW = 'Loading the review…'
export const START_NEW_REVIEW = 'Start a new review'

const when = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})
/** "10 Oct 2026, 09:41", in the reader's own time zone. */
export const formatWhen = (instant) => when.format(new Date(instant))

/** "10 Oct 2026, 09:41 · Software Engineer", or "· No target career": one line of the Past reviews list. */
export const pastReviewLabel = (instant, career) => `${formatWhen(instant)} · ${career ? career.title : NO_TARGET_CAREER}`

/** The chosen file's size as the student reads it: "812 KB", "1.2 MB". */
export function formatSize(bytes) {
  if (bytes < 1024 * 1024) {
    return `${Math.max(1, Math.round(bytes / 1024))} KB`
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

// Item J4: the button that opens a conversation about this review, where the assistant explains its suggestions.
export const DISCUSS_THIS_REVIEW = 'Discuss this review'
