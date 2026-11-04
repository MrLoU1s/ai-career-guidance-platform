import { useCallback, useEffect, useState } from 'react'

import { getProfile, saveProfile } from '../api.js'
import { EntryGroup } from '../components/EntryGroup.jsx'
import { InterestPanel } from '../components/InterestPanel.jsx'
import { PicturePanel } from '../components/PicturePanel.jsx'
import { MemoryPanel } from '../components/MemoryPanel.jsx'
import { SessionsPanel } from '../components/SessionsPanel.jsx'
import { AccountDeletionPanel } from '../components/AccountDeletionPanel.jsx'
import { ErrorMessage, FieldError, PrimaryButton, inputClass } from '../components/ui.jsx'
import { ASPIRATION_CONSENT, ASPIRATION_HINT, ASPIRATION_TITLE } from '../aspiration.js'
import { describe } from '../errors.js'
import { PROFILE_LIMITS as LIMITS } from '../profileLimits.js'
import { PROFILE_NOTICE, ROUTE_PREFERENCES } from '../routePreferences.js'

const EMPTY = { declaredSkills: [], interests: [], programme: '', courses: [], personalConstraints: [], aspiration: '' }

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

// FR-02 / UC-02, screen S8 (Figure 4.15): the four groups, per-field errors from the server, and the two ticked
// route preferences. The caps are stated in the hints; the server enforces them and its messages are shown as sent.
export function Profile() {
  const [load, setLoad] = useState('loading')
  const [loadError, setLoadError] = useState(null)
  const [draft, setDraft] = useState(EMPTY)
  const [busy, setBusy] = useState(false)
  const [saved, setSaved] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})

  const fetchProfile = useCallback(() => {
    setLoad('loading')
    setLoadError(null)
    getProfile()
      .then((profile) => {
        setDraft(toDraft(profile))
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
    setSaved(false)
    setFieldErrors((current) =>
      Object.fromEntries(
        Object.entries(current).filter(([field]) => !paths.some((path) => field === path || field.startsWith(`${path}[`))),
      ),
    )
  }

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setSaved(false)
    setError(null)
    setFieldErrors({})
    try {
      const profile = await saveProfile(toRequest(draft))
      setDraft(toDraft(profile))
      setSaved(true)
    } catch (failure) {
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
    }
    setBusy(false)
  }

  function togglePreference(id, ticked) {
    const next = ticked ? [...draft.personalConstraints, id] : draft.personalConstraints.filter((other) => other !== id)
    edit({ personalConstraints: next }, 'personalConstraints')
  }

  if (load === 'loading') {
    return (
      <p role="status" className="text-muted-ink">
        Loading your profile…
      </p>
    )
  }
  if (load === 'failed') {
    return (
      <div className="flex max-w-xl flex-col items-start gap-4">
        <ErrorMessage>{loadError}</ErrorMessage>
        <button
          type="button"
          onClick={fetchProfile}
          className="rounded-lg border border-primary px-4 py-2 font-semibold text-ink transition duration-150 hover:bg-muted-bg"
        >
          Try again
        </button>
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

  return (
    <div className="flex flex-col gap-6">
      <form noValidate onSubmit={submit} className="flex flex-col gap-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="flex max-w-2xl flex-col gap-2">
            <h1 className="text-3xl">Your profile</h1>
            <p className="text-muted-ink">
              Write these in your own words. Recommendations need at least a programme and one skill {'—'} less than
              that still saves.
            </p>
          </div>
          <PrimaryButton type="submit" disabled={busy}>
            {busy ? 'Saving…' : 'Save profile'}
          </PrimaryButton>
        </div>
        <div aria-live="polite" className="flex flex-col gap-2">
          <ErrorMessage>{error}</ErrorMessage>
          {saved && <p role="status" className="rounded-lg bg-muted-bg px-4 py-2">Profile saved.</p>}
          {elsewhere.map(([field, message]) => (
            <FieldError key={field}>{`${field}: ${message}`}</FieldError>
          ))}
        </div>
        <div className="grid gap-6 lg:grid-cols-2">
          <EntryGroup
            id="skills"
            title="Declared skills"
            entries={draft.declaredSkills}
            onChange={(entries) => edit({ declaredSkills: entries }, 'declaredSkills')}
            addLabel="Add a skill"
            hint={`One skill per entry, up to ${LIMITS.maxSkillLength} characters. Up to ${LIMITS.maxSkills} skills.`}
            error={skills.list}
            entryErrors={skills.entries}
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
              <p id="programme-hint" className="text-muted-ink">
                Programme needed for recommendations. Up to {LIMITS.maxProgrammeLength} characters.
              </p>
              <FieldError id="programme-error">{fieldErrors['courseHistory.programme']}</FieldError>
            </div>
          </EntryGroup>
          <section
            aria-labelledby="constraints-title"
            className="flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
          >
            <h2 id="constraints-title" className="text-xl">
              Personal constraints
            </h2>
            <fieldset className="flex flex-col gap-2">
              <legend className="sr-only">Route preferences</legend>
              {ROUTE_PREFERENCES.map((preference) => (
                <label key={preference.id} htmlFor={`preference-${preference.id}`} className="flex items-start gap-2">
                  <input
                    id={`preference-${preference.id}`}
                    type="checkbox"
                    checked={draft.personalConstraints.includes(preference.id)}
                    onChange={(event) => togglePreference(preference.id, event.target.checked)}
                    className="mt-1 size-4 shrink-0 accent-primary"
                  />
                  {preference.label}
                </label>
              ))}
            </fieldset>
            <p className="text-muted-ink">{PROFILE_NOTICE}</p>
            <div aria-live="polite" className="flex flex-col gap-2">
              <FieldError>{preferences.list}</FieldError>
              {Object.entries(preferences.entries).map(([index, message]) => (
                <FieldError key={index}>{message}</FieldError>
              ))}
            </div>
          </section>
          <section className="flex flex-col gap-3 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft lg:col-span-2">
            <h2 className="text-xl">
              <label htmlFor="aspiration">{ASPIRATION_TITLE}</label>
            </h2>
            <textarea
              id="aspiration"
              rows={4}
              value={draft.aspiration}
              onChange={(event) => edit({ aspiration: event.target.value }, 'aspiration')}
              aria-invalid={Boolean(aspirationError)}
              aria-describedby={`aspiration-hint aspiration-consent${aspirationError ? ' aspiration-error' : ''}`}
              className={inputClass}
            />
            <p id="aspiration-hint" className="text-muted-ink">
              {ASPIRATION_HINT} Up to {LIMITS.maxAspirationLength} characters; {draft.aspiration.length} so far.
            </p>
            <p id="aspiration-consent" className="text-muted-ink">
              {ASPIRATION_CONSENT}
            </p>
            <FieldError id="aspiration-error">{aspirationError}</FieldError>
          </section>
        </div>
      </form>
      {/* Outside the form: their buttons act at once and are never part of saving the profile (items M3; Decision 83). */}
      <PicturePanel />
      <InterestPanel />
      <MemoryPanel />
      <SessionsPanel />
      <AccountDeletionPanel />
    </div>
  )
}
