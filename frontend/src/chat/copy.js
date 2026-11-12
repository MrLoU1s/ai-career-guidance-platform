// The words the chat screen adds of its own (derived copy, Decision 52(a); Decision 53, D4). Everything else it shows
// is the server's: the answers, the "not covered" reply, and the refusal and retry messages, as sent.

export const EMPTY_THREAD =
  'Ask about careers, courses, skills, CVs or interviews. Answers show where their facts come from.'
// the first thing the empty assistant says when it has no greeting of its own to give (design-system.md §23)
export const GREETING = 'Hello. What would you like help with today?'
export const PLACEHOLDER_FIRST = 'Ask me a career question…'
export const PLACEHOLDER_FOLLOW_UP = 'Ask a follow-up…'
export const NO_CONVERSATIONS = 'No conversations yet.'
// T-15 (Sprint 8C.4, layer 6): the history while it loads, and the button an empty history ends in, which puts the student in the box
export const HISTORY_LOADING = 'Loading your conversations…'
export const ASK_FIRST = 'Ask your first question'
export const THREAD_LOADING = 'Loading the conversation…'
// Item P3: the heading over the questions an empty conversation offers. Picking one only fills the box.
export const STARTERS_HEADING = 'Questions to start with'

// While an answer is on its way. On the hosted model (Decision 90) an answer takes a few seconds; the server gives up at 60 s.
// The step the server reports replaces the general sentence (Decision 92, plan M-22: no separate "taking longer" sentence and no
// status polling in the chat, since the stream itself says when a question is queued).
export const PROGRESS = 'Working on your answer…'
export const SLOW = 'This is taking longer than usual. It can take up to a minute.'
export const NEXT_IN_LINE = 'Your question is next in line.'
// The steps the server reports while it works (item B4). A guidance turn says what each tool it uses is doing; the flows report
// the older steps. A step this list does not know leaves the general sentence above.
export const STEP_COPY = {
  thinking: 'Thinking…',
  understanding: 'Reading your question…',
  'reading-profile': 'Looking at your profile…',
  reading: 'Reading the platform’s careers data…',
  searching: 'Searching the knowledge base…',
  'searching-web': 'Searching trusted sites…',
  queued: NEXT_IN_LINE,
  writing: 'Writing your answer…',
}
// The web tier (v2 plan 6.6): the band drawn where the server's own "From the web" line stands (design-system.md §8.2), and the
// web pages in the sources sheet, each with its site and the day it was read.
export const WEB_BAND = 'From the web'
export const WEB_BAND_NOTE = 'Not from the platform’s checked sources'
export const WEB_SOURCES = 'From the web'
export const WEB_READ = 'Read on'

// When the request itself, and not the server, ended without an answer (a timeout, after the thread was re-read).
export const NO_ANSWER = 'No answer arrived. Please try again.'
export const OTHER_CONVERSATION = 'Your question in another conversation is still being answered.'

// Cards under an answer (items A1 and A3). The data in a card is the server's; these are the labels the screen puts on it.
export const CARD_SKILLS = 'Skills'
export { ACTIVITIES_LABEL as CARD_ACTIVITIES, KNOWLEDGE_LABEL as CARD_KNOWLEDGE, TOOLS_LABEL as CARD_TOOLS } from '../recommendationsText.js'
export const CARD_ROUTES = 'How to enter'
export const CARD_FIELDS = 'Related fields of study'
export const CARD_SOURCE = 'Source'
export const CARD_REVIEW_CV = 'Coach my CV for this career'
export const CARD_LAST_REVIEW = 'Your last CV coaching'
export const CARD_REVIEW_FOR = 'For'
export const CARD_SHOWN = 'Your CV shows'
export const CARD_NOT_SHOWN = 'Not shown yet, or only partly'
export const CARD_OPEN_REVIEW = 'Open that coaching'
export const CARD_RECOMMENDED = 'Your recommended careers'
export const CARD_COMPARISON = 'Side by side'

// A profile change the assistant offered (item A1e). Nothing is saved until Add is pressed.
export const CONFIRM_ADD = 'Add'
export const CONFIRM_NO = 'No thanks'
export const CONFIRM_SAVING = 'Saving…'
export const CONFIRM_ADDED = 'Added to your profile.'
export const CONFIRM_ALREADY = 'Already on your profile.'
export const CONFIRM_DECLINED = 'Nothing was changed.'

// Sprint 8B, E3 (Decision 100(i); e3-conversation-branches-plan.md §5.17): editing, regenerating, the version arrows and Stop. Plain
// controls: Sprint 8C styles them. Every earlier version is kept and can be switched back to.
export const EDIT = 'Edit'
export const EDIT_LABEL = 'Edit your message'
export const SAVE_EDIT = 'Send'
export const SEND_EDIT_LABEL = 'Send the edited question'
export const CANCEL = 'Cancel'
export const REGENERATE = 'Regenerate'
export const PREVIOUS_VERSION = 'Previous version'
export const NEXT_VERSION = 'Next version'
export const versionOf = (index, count) => `${index} of ${count}`
export const STOP = 'Stop'
export const STOPPING = 'Stopping…'
export const STOPPED = 'Stopped'

// Decision 112(f): a conversation can be renamed and deleted, from its More menu (8C.4's composites layer; the top bar's title menu and
// each history row's at the shell layer). Renaming is a small sheet; deleting asks first in a sheet, never in a browser dialog (T-11).
export const CONVERSATION_MORE = 'More for this conversation'
export const RENAME = 'Rename'
export const RENAME_TITLE = 'Rename conversation'
export const CONVERSATION_NAME = 'Conversation name'
export const SAVE_NAME = 'Save name'
export const DELETE_CONVERSATION = 'Delete conversation'
export const DELETE_TITLE = 'Delete this conversation?'
export const DELETE_CONFIRM = 'Its messages are deleted and cannot be brought back. What you kept from it stays.'

// Sprint 8C.4, the conversation layer (design-system.md §18; Decision 120): the composer, the history and the conversation's bar. They go
// to the wording layer's table with the rest.
export const ASSISTANT_TITLE = 'Assistant'
export const NEW_CONVERSATION = 'New conversation'
export const WRITE_FIRST = 'Write your question first.'
export const SEND_WHEN_DONE = 'You can send this when the answer is finished.'
export const HISTORY_TITLE = 'Your conversations'
export const HISTORY_OPEN = 'Open your conversations'
export const HISTORY_SEARCH = 'Search conversations'
// the same search, in the words that fit the drawer's 248 px at the largest text ("Search conversations" was cut at its last letter)
export const HISTORY_SEARCH_PLACEHOLDER = 'Search titles'
export const HISTORY_MATCHES = 'Matching conversations'
export const historyNone = (query) => `No conversation matches “${query}”.`
export const moreFor = (label) => `More for ${label}`
export const TODAY = 'Today'
export const YESTERDAY = 'Yesterday'
export const EARLIER_THIS_WEEK = 'Earlier this week'

// Sprint 8C.3: the assistant's turn as the contract draws it (design-system.md §8; Decision 115). Each turn is labelled for screen
// readers; the sources are chips that open a sheet; the state of an interrupted answer is said in the thread, under its question.
export const YOU_SAID = 'You said'
export const ASSISTANT_SAID = 'The assistant said'
export const SOURCES = 'Sources'
export const SOURCES_SHEET = 'Sources for this answer'
export const FROM_KNOWLEDGE_BASE = 'The platform’s knowledge base'
export const CREDITS = 'Sources and credits'
export const sourceLabel = (position, title) => `Source ${position}: ${title}`
export const webLabel = (number, site) => `Web source W${number}: ${site}`
export const COPY = 'Copy the answer'
export const COPIED = 'Copied'
export const RECOVERING = 'Connection lost. Trying again…'
export const NOT_ANSWERED = 'Couldn’t get the answer.'
export const TRY_AGAIN = 'Try again'
export const ANSWER_READY = 'Answer ready'
export const JUMP_TO_LATEST = 'Jump to latest'
export const VERSIONS = 'Versions'

// Sprint 8C.4, the shell layer (design-system.md §19; Decision 121): the empty assistant's two strips, which take the Dashboard's place
// (T-02, DB-1; Decision 112(c)). They go to the wording layer's table with the rest.
export const NEXT_STEP_HEADING = 'Suggested next step'
export const FILL_IN_FORM = 'Fill in the form instead'
export const LEFT_OFF_HEADING = 'Continue where you left off'
export const LEFT_OFF_COACHING = 'Your last CV coaching'
export const LEFT_OFF_PRACTICE = 'Your last practice'
export const LEFT_OFF_INTERESTED = 'Careers you marked Interested'

// Decision 142 and 143(d): the recommendations card's reasons and directions, and the draft card.
export const CARD_DIRECTIONS = 'Directions beyond our catalogue'
export const CARD_NEAREST = 'Closest in our catalogue'
export const CARD_DRAFT_COPY = 'Copy'
export const CARD_DRAFT_COPIED = 'Copied'
export const CARD_DRAFT_EDIT = 'Edit the draft here, then copy it.'
