import { useCallback, useEffect, useState } from 'react'

import { deleteStudent, listAccounts, lookUpPerson, purgeStudents } from '../api.js'
import {
  ADMINISTRATOR_NOT_DELETABLE,
  NOTHING_FOUND,
  PURGE_PHRASE,
  deletedMany,
  deletedOne,
  formatDate,
  roleLabel,
  stateOf,
  studentAccounts,
} from '../adminText.js'
import { ErrorMessage, FieldError, cardClass, destructiveButtonClass, inputClass, noteClass, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'

// FR-10 / UC-10, screen AS3 (Decision 55, Part 4). Deleting is permanent and is behind a typed confirmation: for
// one person the address is typed again, for everyone a fixed phrase. A person is found by address (sent in the
// request body, never a URL) and then named by id. The screen shows an account's address and state and nothing a
// student wrote, and reports what happened without counting any of it (FR-10 "Not output").
export function AdminPersonalData() {
  // One person.
  const [address, setAddress] = useState('')
  const [looking, setLooking] = useState(false)
  const [found, setFound] = useState(null)
  const [lookupMessage, setLookupMessage] = useState(null)
  const [lookupFieldError, setLookupFieldError] = useState(null)
  const [retyped, setRetyped] = useState('')
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState(null)
  const [deleted, setDeleted] = useState(null)

  // Everyone.
  const [students, setStudents] = useState(null)
  // Decision 153: the server says whether it allows deleting everyone at all; until it has said, the section is shown
  const [purgeEnabled, setPurgeEnabled] = useState(true)
  const [countError, setCountError] = useState(null)
  const [phrase, setPhrase] = useState('')
  const [purging, setPurging] = useState(false)
  const [purgeError, setPurgeError] = useState(null)
  const [purged, setPurged] = useState(null)

  const loadCount = useCallback(async () => {
    setCountError(null)
    try {
      const list = await listAccounts()
      setStudents(list.students)
      setPurgeEnabled(list.purgeEnabled !== false)
    } catch (failure) {
      setCountError(describe(failure))
    }
  }, [])

  // The number of student accounts is read on arrival, and again after anything that changes it.
  useEffect(() => {
    loadCount()
  }, [loadCount])

  async function lookUp(event) {
    event.preventDefault()
    setLooking(true)
    setFound(null)
    setLookupMessage(null)
    setLookupFieldError(null)
    setDeleteError(null)
    setDeleted(null)
    setRetyped('')
    try {
      setFound(await lookUpPerson(address))
    } catch (failure) {
      if (failure.status === 404) {
        setLookupMessage(NOTHING_FOUND)
      } else if (failure.fieldErrors?.email) {
        setLookupFieldError(failure.fieldErrors.email)
      } else {
        setLookupMessage(describe(failure))
      }
    } finally {
      setLooking(false)
    }
  }

  async function deleteOne() {
    setDeleting(true)
    setDeleteError(null)
    try {
      await deleteStudent(found.id)
      setDeleted(deletedOne(found.email))
      setFound(null)
      setAddress('')
      setRetyped('')
      await loadCount()
    } catch (failure) {
      setDeleteError(describe(failure))
    } finally {
      setDeleting(false)
    }
  }

  async function purge() {
    setPurging(true)
    setPurgeError(null)
    setPurged(null)
    try {
      const result = await purgeStudents(students)
      setPurged(deletedMany(result.deleted))
      setPhrase('')
      await loadCount()
    } catch (failure) {
      setPurgeError(describe(failure))
      setPhrase('')
      await loadCount()
    } finally {
      setPurging(false)
    }
  }

  const canDeleteOne = found !== null && found.role === 'STUDENT' && retyped.trim() === found.email

  return (
    <>
      <h1 className="text-title-1">Personal data</h1>
      <p className="text-text-secondary">
        Deleting is permanent. It removes the account and everything held for it, and does not touch the careers data
        or the knowledge base.
      </p>

      <section aria-labelledby="delete-one-title" className={cardClass}>
        <h2 id="delete-one-title" className="text-title-2">
          Delete one person&rsquo;s data
        </h2>
        <div aria-live="polite" className="flex flex-col gap-2">
          {deleted && (
            <p role="status" className={noteClass}>
              {deleted}
            </p>
          )}
          {lookupMessage && (
            <p role="status" className={noteClass}>
              {lookupMessage}
            </p>
          )}
        </div>
        <form noValidate onSubmit={lookUp} className="flex flex-col gap-4">
          <div className="flex flex-col gap-2">
            <label htmlFor="lookup-email" className="font-semibold">
              Email address
            </label>
            <input
              id="lookup-email"
              type="email"
              autoComplete="off"
              required
              value={address}
              onChange={(event) => setAddress(event.target.value)}
              aria-invalid={Boolean(lookupFieldError)}
              aria-describedby={lookupFieldError ? 'lookup-email-error' : undefined}
              className={inputClass}
            />
            <FieldError id="lookup-email-error">{lookupFieldError}</FieldError>
          </div>
          <button type="submit" disabled={looking || address.trim() === ''} className={`${secondaryButtonClass} self-start`}>
            {looking ? 'Looking…' : 'Look up'}
          </button>
        </form>

        {found && found.role === 'ADMINISTRATOR' && (
          <p role="status" className={noteClass}>
            {ADMINISTRATOR_NOT_DELETABLE}
          </p>
        )}
        {found && found.role === 'STUDENT' && (
          <div className="flex flex-col gap-4 border-t border-separator pt-4">
            <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1">
              <dt className="font-semibold">Address</dt>
              <dd className="break-all">{found.email}</dd>
              <dt className="font-semibold">Role</dt>
              <dd>{roleLabel(found.role)}</dd>
              <dt className="font-semibold">State</dt>
              <dd>{stateOf(found)}</dd>
              <dt className="font-semibold">Consent</dt>
              <dd>{found.consentCurrent ? 'Current' : 'Asked again at next sign-in'}</dd>
              {found.deletionDueAt && (
                <>
                  <dt className="font-semibold">Their own deletion</dt>
                  <dd>Due {formatDate(found.deletionDueAt)}</dd>
                </>
              )}
            </dl>
            <ErrorMessage>{deleteError}</ErrorMessage>
            <div className="flex flex-col gap-2">
              <label htmlFor="retype-email" className="font-semibold">
                Type the address again to confirm
              </label>
              <input
                id="retype-email"
                type="text"
                autoComplete="off"
                value={retyped}
                onChange={(event) => setRetyped(event.target.value)}
                className={inputClass}
              />
            </div>
            <button
              type="button"
              disabled={!canDeleteOne || deleting}
              onClick={deleteOne}
              className={`${destructiveButtonClass} self-start`}
            >
              {deleting ? 'Deleting…' : 'Delete account and data'}
            </button>
          </div>
        )}
      </section>

      {purgeEnabled && (
      <section aria-labelledby="delete-all-title" className={cardClass}>
        <h2 id="delete-all-title" className="text-title-2">
          Delete all students&rsquo; data
        </h2>
        <div aria-live="polite" className="flex flex-col gap-2">
          <ErrorMessage>{purgeError}</ErrorMessage>
          {purged && (
            <p role="status" className={noteClass}>
              {purged}
            </p>
          )}
        </div>
        {countError && (
          <div className="flex flex-col items-start gap-4">
            <ErrorMessage>{countError}</ErrorMessage>
            <button type="button" onClick={loadCount} className={secondaryButtonClass}>
              Try again
            </button>
          </div>
        )}
        {!countError && students === null && <p className="text-text-secondary">Counting student accounts…</p>}
        {students === 0 && <p className="text-text-secondary">There are no student accounts to delete.</p>}
        {students > 0 && (
          <>
            <p>{studentAccounts(students)} will be deleted.</p>
            <p className="text-text-secondary">
              Everything held for {students === 1 ? 'it' : 'them'} goes too. Administrator accounts are not touched.
            </p>
            <div className="flex flex-col gap-2">
              <label htmlFor="purge-phrase" className="font-semibold">
                Type &ldquo;{PURGE_PHRASE}&rdquo; to confirm
              </label>
              <input
                id="purge-phrase"
                type="text"
                autoComplete="off"
                value={phrase}
                onChange={(event) => setPhrase(event.target.value)}
                className={inputClass}
              />
            </div>
            <button
              type="button"
              disabled={phrase !== PURGE_PHRASE || purging}
              onClick={purge}
              className={`${destructiveButtonClass} self-start`}
            >
              {purging ? 'Deleting…' : 'Delete all students'}
            </button>
          </>
        )}
      </section>
      )}
    </>
  )
}
