// The words of the assistant's memory on screen (item M3; Decision 80): the "What I remember about you" panel on the Profile
// screen, the link to it from the chat, and the chat's Remember card. The server's own messages (a refusal, a full list) are
// shown as it gives them.

export const MEMORY_TITLE = 'What I remember about you'
export const MEMORY_LINK = 'What I remember about you'
export const MEMORY_INTRO =
  'Short notes the assistant keeps so it can pick up where you left off. The most recent ones are added to what the ' +
  'language model reads, on the same server, and they are never used to train any model.'
export const MEMORY_UNAVAILABLE = 'Memory is switched off on this server, so the assistant keeps no new notes and uses none.'
export const MEMORY_UNAVAILABLE_KEPT = 'The notes it kept before are listed below, and you can delete them.'
export const MEMORY_SWITCH = 'Remember things between conversations'
export const MEMORY_OFF_WARNING = 'Switching memory off deletes all your notes.'
export const MEMORY_OFF_CONFIRM = 'Switch off and delete my notes'
export const MEMORY_CANCEL = 'Cancel'
export const MEMORY_EMPTY =
  'No notes yet. The assistant notes the careers you look at, the CVs you review and the interviews you practise for, ' +
  'and anything you ask it to remember.'
export const MEMORY_OFF_EMPTY = 'Memory is off. Switch it on and the assistant will start keeping notes.'
export const MEMORY_DELETE = 'Delete'
export const MEMORY_KEEP = 'Keep'
export const MEMORY_CLEAR = 'Delete all notes'
export const MEMORY_CLEAR_WARNING = 'This deletes every note. It cannot be undone.'
export const MEMORY_CLEAR_CONFIRM = 'Delete them all'
export const MEMORY_LOADING = 'Loading your notes…'

/** What each kind of note is, in the panel. A pending suggestion says it is not used until kept (Decision 80(d)). */
export function kindLabel(note) {
  if (note.pending) {
    return 'Suggested from a conversation. Not used until you keep it.'
  }
  switch (note.kind) {
    case 'STATED':
      return 'You asked me to remember this.'
    case 'EXTRACTED':
      return 'Suggested from a conversation, and kept by you.'
    default:
      return 'From what you did on the platform.'
  }
}

// The chat's Remember card (the offer under "remember that ...").
export const REMEMBER_BUTTON = 'Remember'
export const REMEMBERED = 'Remembered. You can see or delete it on your Profile screen.'
export const REMEMBER_DECLINED = 'Nothing was kept.'
