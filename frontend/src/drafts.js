import { useCallback, useEffect, useRef, useState } from 'react'

// Work that is not lost (T-21, IX-03, IX-04, IX-10; design-system.md §21). What a student has typed and not yet sent or saved is kept on the
// device, in the tab's own session storage, and put back when they return: the chat box (one per conversation), Profile, the record's form,
// a CV version and an interview answer. It goes when the tab closes, when the student signs out, and when someone else signs in; a session
// that ended on its own (a 401) keeps it, so signing in again finds the words where they were left. Nothing here is ever sent anywhere.

/** How long a student can stop changing something before it saves itself (T-21: Profile and a CV version have no Save to forget). */
export const AUTOSAVE_MS = 1500

const PREFIX = 'careerguidance.draft.'
const OWNER = `${PREFIX}owner`

function store() {
  try {
    return window.sessionStorage
  } catch {
    return null
  }
}

/** What was kept under `key`, or null. A value that cannot be read is treated as absent. */
export function readDraft(key) {
  try {
    const raw = store()?.getItem(PREFIX + key)
    return raw == null ? null : JSON.parse(raw)
  } catch {
    return null
  }
}

/** Keeps `value` under `key`; a storage that is full or blocked loses the draft and nothing else. */
export function writeDraft(key, value) {
  try {
    store()?.setItem(PREFIX + key, JSON.stringify(value))
  } catch {
    // private mode, blocked site data or a full quota: the screen works without it
  }
}

export function clearDraft(key) {
  try {
    store()?.removeItem(PREFIX + key)
  } catch {
    // nothing to clear then
  }
}

/** Every draft goes: the student signed out, or another student is signing in on this tab. */
export function clearAllDrafts() {
  try {
    const held = store()
    if (held === null) {
      return
    }
    const keys = []
    for (let index = 0; index < held.length; index += 1) {
      const key = held.key(index)
      if (key?.startsWith(PREFIX)) {
        keys.push(key)
      }
    }
    keys.forEach((key) => held.removeItem(key))
  } catch {
    // nothing to clear then
  }
}

/**
 * Drafts belong to the student who typed them. Signing in as someone other than whoever the tab's drafts were typed by clears them first
 * (a shared computer): the email is only compared, and kept in session storage beside the drafts it guards, never anywhere else.
 */
export function claimDrafts(email) {
  const who = String(email ?? '').trim().toLowerCase()
  try {
    const held = store()
    if (held === null) {
      return
    }
    const owner = held.getItem(OWNER)
    if (owner !== null && owner !== who) {
      clearAllDrafts()
    }
    held.setItem(OWNER, who)
  } catch {
    // without storage there is nothing to guard
  }
}

export const sameValue = (a, b) => JSON.stringify(a) === JSON.stringify(b)

/**
 * A value that is kept while it is being typed (T-21): `[value, set, clear]`, like `useState`, with the value put back from the device
 * when the screen opens again. A `null` key keeps nothing. When the key changes (another conversation) the value is the one kept under
 * the new key, and what was typed under the old one stays there.
 *
 * @param initial the value of a blank draft; a value equal to it is not kept, so an emptied box leaves nothing behind
 * @param seed a value that arrives with the screen (the question "Ask in chat" carries): shown in place of what was kept, and not kept
 *   itself until the student changes it, so it never reappears on a later visit
 * @param carry `carry(oldKey, newKey)`, asked when the key changes: true keeps what is in the box and moves it to the new key (a question
 *   just sent from a new conversation, whose answer moves the address to the conversation it made, while the student is already typing the
 *   next one), and false takes the new key's own draft
 * @param set `set(next, { keep: false })` changes the value without keeping it
 */
export function useDraft(key, { initial = '', seed = null, carry = null } = {}) {
  const read = (at) => (at === null ? initial : (readDraft(at) ?? initial))
  const [state, setState] = useState(() => ({ key, value: seed ?? read(key), kept: seed === null, from: null }))
  // the render that sees the key change takes the new key's draft (react.dev, "storing information from previous renders")
  if (state.key !== key) {
    const moved = carry?.(state.key, key) === true
    setState({ key, value: moved ? state.value : read(key), kept: true, from: moved ? state.key : null })
  }
  const blank = useRef(initial)
  blank.current = initial

  useEffect(() => {
    if (state.from !== null) {
      // what was carried left its old key behind, which would otherwise greet the next conversation
      clearDraft(state.from)
    }
    if (state.key === null || !state.kept) {
      return
    }
    if (sameValue(state.value, blank.current)) {
      clearDraft(state.key)
    } else {
      writeDraft(state.key, state.value)
    }
  }, [state])

  const set = useCallback((next, { keep = true } = {}) => {
    setState((previous) => ({ ...previous, value: typeof next === 'function' ? next(previous.value) : next, kept: keep }))
  }, [])
  const clear = useCallback(() => {
    setState((previous) => {
      if (previous.key !== null) {
        clearDraft(previous.key)
      }
      return { ...previous, value: blank.current, kept: true }
    })
  }, [])

  return [state.key === key ? state.value : read(key), set, clear]
}
