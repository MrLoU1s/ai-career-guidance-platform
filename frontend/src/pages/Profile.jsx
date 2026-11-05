import { useCallback, useEffect, useRef, useState } from 'react'

import { getProfile, saveProfile } from '../api.js'
import { LogOut } from 'lucide-react'

import { useAuth } from '../auth/AuthContext.jsx'
import { EntryGroup } from '../components/EntryGroup.jsx'
import { InterestPanel } from '../components/InterestPanel.jsx'
import { PicturePanel } from '../components/PicturePanel.jsx'
import { MemoryPanel } from '../components/MemoryPanel.jsx'
import { StoriesPanel } from '../components/StoriesPanel.jsx'
import { SessionsPanel } from '../components/SessionsPanel.jsx'
import { AccountDeletionPanel } from '../components/AccountDeletionPanel.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage, FieldError, inputClass } from '../components/ui.jsx'
import { ASPIRATION_AUTOSAVE, ASPIRATION_CONSENT, ASPIRATION_HINT, ASPIRATION_TITLE } from '../aspiration.js'
import { describe } from '../errors.js'
import { clearDraft, readDraft, sameValue, writeDraft } from '../drafts.js'
import { PROFILE_LIMITS as LIMITS } from '../profileLimits.js'
import { PROFILE_NOTICE, ROUTE_PREFERENCES } from '../routePreferences.js'
import { Button, Checkbox, buttonClass, choiceRowClass } from '../components/controls.jsx'

const EMPTY = { declaredSkills: [], interests: [], programme: '', courses: [], personalConstraints: [], aspiration: '' }

/** Where the unsaved edits are kept on the device (T-21), and how long the student can stop typing before a section saves itself. */
const DRAFT = 'profile'
export const AUTOSAVE_MS = 1500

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
function errorsFor(fieldErrors, path) {
  const entries = {}
  const prefix = `${path}[`
  for (const [field, message] of Object.entries(fieldErrors)) {
    if (field.startsWith(prefix) && field.endsWith(']')) {
      entries[Number(field.slice(prefix.length, -1))] = message
    }
  }
  return { list: fieldErrors[path], entries }
}

const KNOWN_PATHS = [
  'declaredSkills',
  'interests',
  'courseHistory.programme',
  'courseHistory.courses',
  'personalConstraints',
  'aspiration',
]

/**
 * The profile's five sections, each saved on its own (T-14; Decision 111): the fields of the draft each holds and the server's paths for
 * them. A section saved alone sends the whole profile through the existing `PUT /profile`, with every other section as it was last saved
 * (so what is half typed in another section is neither sent nor lost).
 */
const SECTIONS = {
  skills: { label: 'Save skills', fields: ['declaredSkills'], paths: ['declaredSkills'], automatic: true },
  interests: { label: 'Save interests', fields: ['interests'], paths: ['interests'], automatic: true },
  course: {
    label: 'Save course history',
    fields: ['programme', 'courses'],
    paths: ['courseHistory.programme', 'courseHistory.courses'],
    automatic: true,
  },
  constraints: { label: 'Save preferences', fields: ['personalConstraints'], paths: ['personalConstraints'], automatic: true },
  // the note about what the student enjoys saves itself like the rest (Muiyuro, 2026-11-05: forgetting to press Save lost the note); the
  // screen says so beside its consent line, which is the one the assistant's card shares and is unchanged (Decision 73)
  aspiration: { label: 'Save what you enjoy', fields: ['aspiration'], paths: ['aspiration'], automatic: true },
}

const pick = (draft, fields) => Object.fromEntries(fields.map((field) => [field, draft[field]]))
const inSection = (field, paths) => paths.some((path) => field === path || field.startsWith(`${path}[`))

/** A section's own Save, and "Saved" in its place when it has been (T-14): the words stay in the page, so a screen reader hears them. */
function SaveRow({ name, busy, saved, onSave }) {
  return (
    <div className="flex flex-wrap items-center gap-4">
      <Button busy={busy === name} onClick={() => onSave(name)}>
        {SECTIONS[name].label}
      </Button>
      <p role="status" className="text-text-secondary">
        {saved === name ? 'Saved' : ''}
      </p>
    </div>
  )
}

// FR-02 / UC-02, screen S8 (Figure 4.15): the four groups, per-field errors from the server, and the two ticked
// route preferences. The caps are stated in the hints; the server enforces them and its messages are shown as sent.
export function Profile() {
  const [load, setLoad] = useState('loading')
  const [loadError, setLoadError] = useState(null)
  const [draft, setDraft] = useState(EMPTY)
  // what the server holds, as the screen edits it: a section saved alone sends the others as they were last saved
  const [server, setServer] = useState(EMPTY)
  const [busy, setBusy] = useState(null)
  const [saved, setSaved] = useState(null)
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

  // Any edit takes back "Profile saved." and the errors of the group edited: they were about the old text.
  function edit(changes, ...paths) {
    setDraft((current) => ({ ...current, ...changes }))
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

  // The sections that are lists and ticks save themselves a moment after the student stops changing them (T-21, "saving as they
  // change"), through the same Save, with "Saved" in place; a section whose content the server refused is not sent again until the
  // student changes it.
  const refused = useRef({})
  const latest = useRef(null)
  useEffect(() => {
    if (load !== 'ready' || busy !== null) {
      return undefined
    }
    const timers = Object.entries(SECTIONS)
      .filter(([, { automatic }]) => automatic)
      .filter(([name, { fields }]) => {
        const content = JSON.stringify(pick(draft, fields))
        return content !== JSON.stringify(pick(server, fields)) && refused.current[name] !== content
      })
      .map(([name]) => setTimeout(() => latest.current?.(name), AUTOSAVE_MS))
    return () => timers.forEach(clearTimeout)
  }, [draft, server, load, busy])

  async function save(name) {
    const { fields, paths } = SECTIONS[name]
    setBusy(name)
    setSaved(null)
    setError(null)
    setFieldErrors((current) => Object.fromEntries(Object.entries(current).filter(([field]) => !inSection(field, paths))))
    try {
      const sent = pick(draft, fields)
      const profile = await saveProfile(toRequest({ ...server, ...sent }))
      const now = toDraft(profile)
      setServer(now)
      // the server's own wording of what was saved replaces the section, unless the student has kept typing meanwhile: those words are
      // theirs and are saved on the next pause (T-21)
      setDraft((current) => (sameValue(pick(current, fields), sent) ? { ...current, ...pick(now, fields) } : current))
      setSaved(name)
      delete refused.current[name]
    } catch (failure) {
      refused.current[name] = JSON.stringify(pick(draft, fields))
      setError({ section: name, message: describe(failure) })
      setFieldErrors((current) => ({ ...current, ...(failure.fieldErrors ?? {}) }))
    }
    setBusy(null)
  }

  latest.current = save

  function togglePreference(id, ticked) {
    const next = ticked ? [...draft.personalConstraints, id] : draft.personalConstraints.filter((other) => other !== id)
    edit({ personalConstraints: next }, 'personalConstraints')
  }

  // The heading is drawn in every state, at the same place, so the screen always has its one h1 and focus on it survives the load (T-17).
  const head = (
    <div className="flex max-w-content flex-col gap-2">
      <h1 className="text-title-1">Your profile</h1>
      <p className="text-text-secondary">
        Write these in your own words. Recommendations need at least a programme and one skill {'—'} less than that still saves. Each
        section saves on its own.
      </p>
    </div>
  )
  if (load === 'loading') {
    return (
      <div className="flex flex-col gap-6">
        {head}
        <Loading what="Loading your profile…">
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <SkeletonCard lines={3} />
            <SkeletonCard lines={3} />
            <SkeletonCard lines={3} />
            <SkeletonCard lines={3} />
          </div>
        </Loading>
      </div>
    )
  }
  if (load === 'failed') {
    return (
      <div className="flex flex-col gap-6">
        {head}
        <LoadFailed what="Your profile" onRetry={fetchProfile}>
          {loadError}
        </LoadFailed>
      </div>
    )
  }

  const skills = errorsFor(fieldErrors, 'declaredSkills')
  const interests = errorsFor(fieldErrors, 'interests')
  const courses = errorsFor(fieldErrors, 'courseHistory.courses')
  const preferences = errorsFor(fieldErrors, 'personalConstraints')
  const aspirationError = fieldErrors.aspiration
  // Anything the server names that the screen has no place for is still shown, never dropped.
  const elsewhere = Object.entries(fieldErrors).filter(
    ([field]) => !KNOWN_PATHS.some((path) => field === path || field.startsWith(`${path}[`)),
  )

  const aboutSection = (name) => (error?.section === name ? error.message : null)
  const saveRow = (name) => <SaveRow name={name} busy={busy} saved={saved} onSave={save} />

  return (
    <div className="flex flex-col gap-6">
      {head}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <EntryGroup
          id="skills"
          title="Declared skills"
          entries={draft.declaredSkills}
          onChange={(entries) => edit({ declaredSkills: entries }, 'declaredSkills')}
          addLabel="Add a skill"
          hint={`One skill per entry, up to ${LIMITS.maxSkillLength} characters. Up to ${LIMITS.maxSkills} skills.`}
          error={skills.list}
          entryErrors={skills.entries}
          footer={
            <>
              <ErrorMessage>{aboutSection('skills')}</ErrorMessage>
              {saveRow('skills')}
            </>
          }
        />
        <EntryGroup
          id="interests"
          title="Interests"
          entries={draft.interests}
          onChange={(entries) => edit({ interests: entries }, 'interests')}
          addLabel="Add an interest"
          hint={`One interest per entry, up to ${LIMITS.maxInterestLength} characters. Up to ${LIMITS.maxInterests} interests.`}
          error={interests.list}
          entryErrors={interests.entries}
          footer={
            <>
              <ErrorMessage>{aboutSection('interests')}</ErrorMessage>
              {saveRow('interests')}
            </>
          }
        />
        <EntryGroup
          id="courses"
          title="Course history"
          entries={draft.courses}
          onChange={(entries) => edit({ courses: entries }, 'courseHistory.courses')}
          addLabel="Add a course name"
          hint={`Course names are optional, up to ${LIMITS.maxCourseLength} characters each. Up to ${LIMITS.maxCourses} courses.`}
          error={courses.list}
          entryErrors={courses.entries}
          footer={
            <>
              <ErrorMessage>{aboutSection('course')}</ErrorMessage>
              {saveRow('course')}
            </>
          }
        >
          <div className="flex flex-col gap-2">
            <label htmlFor="programme" className="font-semibold">
              Programme
            </label>
            <input
              id="programme"
              type="text"
              value={draft.programme}
              onChange={(event) => edit({ programme: event.target.value }, 'courseHistory.programme')}
              aria-invalid={Boolean(fieldErrors['courseHistory.programme'])}
              aria-describedby={`programme-hint${fieldErrors['courseHistory.programme'] ? ' programme-error' : ''}`}
              className={inputClass}
            />
            <p id="programme-hint" className="text-text-secondary">
              Programme needed for recommendations. Up to {LIMITS.maxProgrammeLength} characters.
            </p>
            <FieldError id="programme-error">{fieldErrors['courseHistory.programme']}</FieldError>
          </div>
        </EntryGroup>
        <section aria-labelledby="constraints-title" className="flex flex-col gap-4 rounded-card bg-grouped p-6">
          <h2 id="constraints-title" className="text-title-2">
            Personal constraints
          </h2>
          <fieldset className="flex flex-col gap-2">
            <legend className="sr-only">Route preferences</legend>
            {ROUTE_PREFERENCES.map((preference) => (
              <label key={preference.id} htmlFor={`preference-${preference.id}`} className={choiceRowClass}>
                <Checkbox
                  id={`preference-${preference.id}`}
                  checked={draft.personalConstraints.includes(preference.id)}
                  onChange={(event) => togglePreference(preference.id, event.target.checked)}
                />
                {preference.label}
              </label>
            ))}
          </fieldset>
          <p className="text-text-secondary">{PROFILE_NOTICE}</p>
          <div aria-live="polite" className="flex flex-col gap-2">
            <FieldError>{preferences.list}</FieldError>
            {Object.entries(preferences.entries).map(([index, message]) => (
              <FieldError key={index}>{message}</FieldError>
            ))}
            <ErrorMessage>{aboutSection('constraints')}</ErrorMessage>
          </div>
          {saveRow('constraints')}
        </section>
        <section className="flex flex-col gap-3 rounded-card bg-grouped p-6 lg:col-span-2">
          <h2 className="text-title-2">
            <label htmlFor="aspiration">{ASPIRATION_TITLE}</label>
          </h2>
          <textarea
            id="aspiration"
            rows={4}
            value={draft.aspiration}
            onChange={(event) => edit({ aspiration: event.target.value }, 'aspiration')}
            aria-invalid={Boolean(aspirationError)}
            aria-describedby={`aspiration-hint aspiration-consent aspiration-autosave${aspirationError ? ' aspiration-error' : ''}`}
            className={inputClass}
          />
          <p id="aspiration-hint" className="text-text-secondary">
            {ASPIRATION_HINT} Up to {LIMITS.maxAspirationLength} characters; {draft.aspiration.length} so far.
          </p>
          <p id="aspiration-consent" className="text-text-secondary">
            {ASPIRATION_CONSENT}
          </p>
          <p id="aspiration-autosave" className="text-text-secondary">
            {ASPIRATION_AUTOSAVE}
          </p>
          <FieldError id="aspiration-error">{aspirationError}</FieldError>
          <div aria-live="polite" className="flex flex-col gap-2">
            <ErrorMessage>{aboutSection('aspiration')}</ErrorMessage>
            {elsewhere.map(([field, message]) => (
              <FieldError key={field}>{`${field}: ${message}`}</FieldError>
            ))}
          </div>
          {saveRow('aspiration')}
        </section>
      </div>
      {/* What the platform keeps about the student, each with its own heading (T-04); they act at once and are never part of saving
          the profile (items M3; Decision 83) */}
      <PicturePanel />
      <InterestPanel />
      <MemoryPanel />
      <StoriesPanel />
      <AccountPanel />
      <SessionsPanel />
      <AccountDeletionPanel />
    </div>
  )
}

/** Sign out (T-01): it left the navigation, which is five areas, for the account section of Profile. */
function AccountPanel() {
  const { signOut } = useAuth()
  return (
    <section aria-labelledby="account-title" className="flex flex-col gap-3 rounded-card bg-grouped p-6">
      <h2 id="account-title" className="text-title-2">
        Account
      </h2>
      <div>
        <button type="button" onClick={() => signOut()} className={`${buttonClass('secondary')} gap-2`}>
          <LogOut aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          Sign out
        </button>
      </div>
    </section>
  )
}
