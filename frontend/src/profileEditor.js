import { useCallback, useEffect, useRef, useState } from 'react'

import { getProfile, saveProfile } from './api.js'
import { describe } from './errors.js'
import { AUTOSAVE_MS, clearDraft, readDraft, sameValue, writeDraft } from './drafts.js'

const EMPTY = { declaredSkills: [], interests: [], programme: '', courses: [], personalConstraints: [], aspiration: '' }

/** Where the unsaved edits are kept on the device (T-21). */
const DRAFT = 'profile'
/** How long after a save that got no answer (not one the server refused) it is tried again. */
const RETRY_MS = 5000

const isList = (value) => Array.isArray(value) && value.every((item) => typeof item === 'string')

/** What was kept on the device, field by field and only where it still has the right shape; the rest is what the server holds. */
function restored(server, kept) {
  if (kept === null || typeof kept !== 'object') {
    return server
  }
  const next = { ...server }
  for (const [field, value] of Object.entries(kept)) {
    if (field in server && (Array.isArray(server[field]) ? isList(value) : typeof value === 'string')) {
      next[field] = value
    }
  }
  return next
}

/** What the server holds, as the screen edits it. The programme is one text; a missing one is an empty box. */
function toDraft(profile) {
  return {
    declaredSkills: profile?.declaredSkills ?? [],
    interests: profile?.interests ?? [],
    programme: profile?.courseHistory?.programme ?? '',
    courses: profile?.courseHistory?.courses ?? [],
    personalConstraints: profile?.personalConstraints ?? [],
    aspiration: profile?.aspiration ?? '',
  }
}

/**
 * The four groups of FR-02 and the student's note about what they enjoy (Decision 73), and nothing else: no grade, no mark, no
 * free-text constraint. An emptied note is sent as an empty text, which removes it.
 */
function toRequest(draft) {
  return {
    declaredSkills: draft.declaredSkills,
    interests: draft.interests,
    courseHistory: { programme: draft.programme, courses: draft.courses },
    personalConstraints: draft.personalConstraints,
    aspiration: draft.aspiration,
  }
}

/**
 * Splits the server's field errors into what one group shows: a message about the whole list (path "interests"),
 * and messages about single entries (paths "interests[2]"), by position. The messages are the server's, as sent.
 */
export function errorsFor(fieldErrors, path) {
  const entries = {}
  const prefix = `${path}[`
  for (const [field, message] of Object.entries(fieldErrors)) {
    if (field.startsWith(prefix) && field.endsWith(']')) {
      entries[Number(field.slice(prefix.length, -1))] = message
    }
  }
  return { list: fieldErrors[path], entries }
}

export const KNOWN_PATHS = [
  'declaredSkills',
  'interests',
  'courseHistory.programme',
  'courseHistory.courses',
  'personalConstraints',
  'aspiration',
]

/**
 * The profile has no Save to forget (T-21; Muiyuro, 2026-11-05, after using the per-section Saves of Decision 121): everything on the screen,
 * the note about what the student enjoys included, saves itself a moment after they stop changing it, through the existing `PUT /profile`.
 * The sections are only where a change was made, so that "Saving…" and "Saved" stand under the section the student is working in.
 */
const SECTIONS = {
  skills: ['declaredSkills'],
  interests: ['interests'],
  course: ['programme', 'courses'],
  constraints: ['personalConstraints'],
  aspiration: ['aspiration'],
}
const sectionOf = (changes) => Object.entries(SECTIONS).find(([, fields]) => fields.some((field) => field in changes))?.[0] ?? null

/**
 * The profile's editing, shared by the screens that edit it (the redesign, phase 3): About you, The work I want and Limits on your plans each
 * load the profile and save the whole of it a moment after the student stops changing it, through the existing `PUT /profile`. What was typed
 * and not saved comes back after leaving (T-21). The hub only reads it (`useProfileSummary`).
 */
export function useProfileEditor() {
  const [load, setLoad] = useState('loading')
  const [loadError, setLoadError] = useState(null)
  const [draft, setDraft] = useState(EMPTY)
  // what the server holds, as the screen edits it: a section saved alone sends the others as they were last saved
  const [server, setServer] = useState(EMPTY)
  // the section the student last changed, which is where "Saving…" and "Saved" are said; busy is that section while a save is under way
  const [busy, setBusy] = useState(null)
  const [saved, setSaved] = useState(null)
  const [where, setWhere] = useState(null)
  const [attempt, setAttempt] = useState(0)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})

  const fetchProfile = useCallback(() => {
    setLoad('loading')
    setLoadError(null)
    getProfile()
      .then((profile) => {
        const held = toDraft(profile)
        setServer(held)
        // what the student typed and had not saved when they left comes back (T-21)
        setDraft(restored(held, readDraft(DRAFT)))
        setLoad('ready')
      })
      .catch((failure) => {
        setLoadError(describe(failure))
        setLoad('failed')
      })
  }, [])

  useEffect(() => {
    fetchProfile()
  }, [fetchProfile])

  // Any edit takes back "Saved" and the errors of the group edited: they were about the old text.
  function edit(changes, ...paths) {
    setDraft((current) => ({ ...current, ...changes }))
    setWhere(sectionOf(changes))
    setSaved(null)
    setFieldErrors((current) =>
      Object.fromEntries(
        Object.entries(current).filter(([field]) => !paths.some((path) => field === path || field.startsWith(`${path}[`))),
      ),
    )
  }

  // what is on the screen and not yet saved is kept on the device (T-21), and goes when the two agree
  useEffect(() => {
    if (load !== 'ready') {
      return
    }
    if (sameValue(draft, server)) {
      clearDraft(DRAFT)
    } else {
      writeDraft(DRAFT, draft)
    }
  }, [draft, server, load])

  // What is on the screen saves itself a moment after the student stops changing it (T-21). The whole profile is sent, as the existing
  // `PUT` takes it. Content the server refused (a 4xx) is not sent again until the student changes it; a save that got no answer, or a
  // server error, is tried again after a few seconds.
  const refused = useRef(null)
  const latest = useRef(null)
  const retrying = useRef(null)
  useEffect(() => () => clearTimeout(retrying.current), [])
  useEffect(() => {
    if (load !== 'ready' || busy !== null || sameValue(draft, server) || refused.current === JSON.stringify(draft)) {
      return undefined
    }
    const timer = setTimeout(() => latest.current?.(), AUTOSAVE_MS)
    return () => clearTimeout(timer)
  }, [draft, server, load, busy, attempt])

  async function save() {
    const sent = draft
    const here = where ?? 'skills'
    setBusy(here)
    setSaved(null)
    setError(null)
    setFieldErrors({})
    try {
      const profile = await saveProfile(toRequest(sent))
      const now = toDraft(profile)
      setServer(now)
      // the server's own wording of what was saved replaces the screen's, unless the student has kept typing meanwhile: those words are
      // theirs and are saved on the next pause
      setDraft((current) => (sameValue(current, sent) ? now : current))
      setSaved(here)
      refused.current = null
    } catch (failure) {
      const answered = failure?.kind === 'http' && failure.status >= 400 && failure.status < 500
      if (answered) {
        refused.current = JSON.stringify(sent)
      } else {
        clearTimeout(retrying.current)
        retrying.current = setTimeout(() => setAttempt((count) => count + 1), RETRY_MS)
      }
      setError({ section: here, message: describe(failure) })
      setFieldErrors(failure.fieldErrors ?? {})
    }
    setBusy(null)
  }

  latest.current = save

  function togglePreference(id, ticked) {
    const next = ticked ? [...draft.personalConstraints, id] : draft.personalConstraints.filter((other) => other !== id)
    edit({ personalConstraints: next }, 'personalConstraints')
  }
  return { load, loadError, fetchProfile, draft, edit, busy, saved, error, fieldErrors, togglePreference }
}

/** A read of the profile for the hub's summary lines: nothing to edit, so nothing to save. */
export function useProfileSummary() {
  const [state, setState] = useState({ load: 'loading', draft: EMPTY, error: null })
  const fetchProfile = useCallback(() => {
    setState((current) => ({ ...current, load: 'loading' }))
    getProfile()
      .then((profile) => setState({ load: 'ready', draft: restored(toDraft(profile), readDraft(DRAFT)), error: null }))
      .catch((failure) => setState({ load: 'failed', draft: EMPTY, error: describe(failure) }))
  }, [])
  useEffect(() => {
    fetchProfile()
  }, [fetchProfile])
  return { ...state, fetchProfile }
}
