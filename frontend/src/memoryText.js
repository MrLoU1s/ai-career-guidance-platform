// The words of the assistant's memory on screen (v2 plan 6.9; Decision 93): the "What I remember about you" panel on the Profile
// screen, the link to it from the chat, the chat's Remember card and the keep card for suggestions. The server's own messages (a
// refusal, a full list) are shown as it gives them.

export const MEMORY_TITLE = 'What I remember about you'
export const MEMORY_LINK = 'What I remember about you'
export const MEMORY_INTRO =
  'What the assistant knows about you, so it can pick up where you left off: what you asked it to remember, what you did on ' +
  'the platform, and suggestions from your conversations that you chose to keep. It is added to what the language model ' +
  'reads when it answers you, and it is never used to train any model. You can change or delete anything here.'
export const MEMORY_UNAVAILABLE = 'Memory is switched off on this server, so the assistant keeps nothing new and uses nothing.'
export const MEMORY_UNAVAILABLE_KEPT = 'What it kept before is listed below, and you can delete it.'
export const MEMORY_SWITCH = 'Remember things between conversations'
export const MEMORY_OFF_WARNING =
  'Switching memory off deletes everything listed here, and the summaries of your conversations used to greet you.'
export const MEMORY_OFF_CONFIRM = 'Switch off and delete'
/** The sheet's title before memory is switched off, which deletes it (T-11). */
export const MEMORY_OFF_TITLE = 'Switch memory off?'
export const MEMORY_CANCEL = 'Cancel'
export const MEMORY_EMPTY =
  'Nothing yet. The assistant notes the careers you look at, the CVs you review and the interviews you practise for, ' +
  'anything you ask it to remember, and, after a conversation, suggests things worth keeping.'
export const MEMORY_OFF_EMPTY = 'Memory is off. Switch it on and the assistant will start remembering.'
export const MEMORY_DELETE = 'Delete'
/** The undo notice's words after one item is deleted (T-11). */
export const MEMORY_DELETED = 'Deleted from what I remember.'
export const MEMORY_KEEP = 'Keep'
export const MEMORY_DISMISS = 'Do not keep'
export const MEMORY_DOWNLOAD = 'Download what is remembered'
export const MEMORY_NO_LONGER_CURRENT = 'No longer current'
export const MEMORY_NO_LONGER_CURRENT_NOTE = 'Kept for your record, but not used for advice'
export const MEMORY_EDIT = 'Edit'
export const MEMORY_SAVE = 'Save'
export const MEMORY_EDIT_LABEL = 'Change the words'
/** Said under the box when Save is pressed with it empty (T-03: Save stays enabled and says what it needs). */
export const MEMORY_NEEDS_TEXT = 'Write the words first, or cancel.'
export const MEMORY_CLEAR = 'Delete everything'
export const MEMORY_CLEAR_WARNING = 'This deletes everything listed here and the summaries used to greet you. It cannot be undone.'
export const MEMORY_CLEAR_CONFIRM = 'Delete it all'
/** The sheet's title before everything remembered is deleted (T-11). */
export const MEMORY_CLEAR_TITLE = 'Delete everything I remember?'
export const MEMORY_LOADING = 'Loading what I remember…'

export const MEMORY_PENDING_HEADING = 'Suggested from your conversations'
export const MEMORY_PENDING_INTRO = 'Not used until you keep them. Edit one first if it is not quite right.'
export const MEMORY_RETIRED_HEADING = 'No longer current'
export const MEMORY_RETIRED_INTRO = 'Kept for your record and never used. Delete any you do not need.'

/** The kinds, in the order the panel lists them, with their headings (v2 plan 6.9). */
export const KINDS = [
  ['GOAL', 'Goals'],
  ['INTEREST', 'Interests'],
  ['STRENGTH', 'Strengths'],
  ['CONSTRAINT', 'Limits on your plans'],
  ['CONCERN', 'Concerns'],
  ['DECISION', 'Decisions'],
  ['PROGRESS', 'Progress'],
  ['STORY', 'Stories for interviews'],
  ['NOTE', 'Notes'],
]

/** One kind's name in a sentence ("a goal"). */
export function kindName(kind) {
  const found = KINDS.find(([key]) => key === kind)
  return found ? found[1].toLowerCase() : 'notes'
}

/** Where an item came from, under its text. */
export function sourceLabel(note) {
  if (note.pending) {
    if (note.proposal === 'UPDATE') {
      return `Would replace: ${note.replacing ?? 'an item'}`
    }
    if (note.proposal === 'RETIRE') {
      return `Would mark as no longer current: ${note.replacing ?? 'an item'}`
    }
    return 'Suggested from a conversation. Not used until you keep it.'
  }
  switch (note.source) {
    case 'STATED':
      return 'In your own words.'
    case 'INFERRED':
      return 'Suggested from a conversation, and kept by you.'
    default:
      return 'From what you did on the platform.'
  }
}

// The chat's Remember card (the offer under "remember that ...").
export const REMEMBER_BUTTON = 'Remember'
export const REMEMBERED = 'Remembered. You can see, change or delete it on your Profile screen.'
export const REMEMBER_DECLINED = 'Nothing was kept.'

// The keep card on an empty conversation: what the memory job suggested after the last one (Decision 80(d)).
export function keepHeading(count) {
  return count === 1
    ? 'I noted one thing from our last conversation. Keep it?'
    : `I noted ${count} things from our last conversation. Keep them?`
}
export const KEEP_INTRO = 'Nothing is used until you keep it.'
export const KEEP_NO = 'No'
export const KEPT = 'Kept.'
export const NOT_KEPT = 'Not kept.'

// Decision 102(c), N-3: a decision's keep card names the careers the assistant read it as ruling out or settling on, so the student
// sees what keeping it does before pressing Remember. A career it rules out leaves every list until the note is deleted.
export const RULES_OUT = 'This rules out: '
export const RULES_IN = 'This settles on: '
