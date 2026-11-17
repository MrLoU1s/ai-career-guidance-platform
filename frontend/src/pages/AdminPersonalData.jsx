import { useCallback, useEffect, useState } from 'react'
import { CircleCheck, Clock, FileClock, ShieldCheck, Trash2, UserX } from 'lucide-react'

import { deleteStudent, listAccounts, lookUpPerson, purgeStudents } from '../api.js'
import {
  ADMINISTRATOR_NOT_DELETABLE,
  NOTHING_FOUND,
  PURGE_PHRASE,
  deletedMany,
  deletedOne,
  formatDate,
  studentAccounts,
} from '../adminText.js'
import { Initials, PageIntro, Panel, StatusChip } from '../components/AdminParts.jsx'
import { Sheet, KEEP } from '../components/Sheet.jsx'
import { Button, fieldClass } from '../components/controls.jsx'
import { ErrorMessage, FieldError, PrimaryButton, noteClass } from '../components/ui.jsx'
import { describe } from '../errors.js'

/** The sheet that asks before a person's data goes for good: it names what goes, and the address or phrase is typed again to confirm. */
function ConfirmByTyping({ title, confirm, expected, label, onConfirm, onClose, children }) {
  const [typed, setTyped] = useState('')
  const [failure, setFailure] = useState(null)
  const [busy, setBusy] = useState(false)

  async function press() {
    if (typed.trim() !== expected) {
      setFailure(`Type ${expected === PURGE_PHRASE ? `"${PURGE_PHRASE}"` : 'the address'} exactly as shown, then press again.`)
      return
    }
    setFailure(null)
    setBusy(true)
    try {
      await onConfirm()
    } catch (error) {
      setFailure(describe(error))
      setBusy(false)
    }
  }

  return (
    <Sheet
      title={title}
      onClose={onClose}
      footer={
        <div className="grid grid-cols-2 gap-2">
          <Button onClick={onClose}>{KEEP}</Button>
          <Button kind="destructive-confirm" busy={busy} onClick={press}>
            {confirm}
          </Button>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        {children}
        <div className="flex flex-col gap-2">
          <label htmlFor="confirm-typing" className="font-semibold">
            {label}
          </label>
          <input id="confirm-typing" type="text" autoComplete="off" value={typed} onChange={(event) => setTyped(event.target.value)} className={fieldClass} />
        </div>
        <div aria-live="polite" className="empty:hidden">
          <ErrorMessage>{failure}</ErrorMessage>
        </div>
      </div>
    </Sheet>
  )
}

// FR-10 / UC-10, screen AS3 (Decision 55, 154), redesigned: find a person by address and, if they are a student, delete their data. Deleting
// is permanent and sits behind a sheet that asks for the address again. The screen shows an account's address and state and nothing a student
// wrote, and reports what happened without counting any of it (FR-10 "Not output"). It is pushed from Accounts, so Back returns there.
export function AdminPersonalData() {
  const [address, setAddress] = useState('')
  const [looking, setLooking] = useState(false)
  const [found, setFound] = useState(null)
  const [lookupMessage, setLookupMessage] = useState(null)
  const [lookupFieldError, setLookupFieldError] = useState(null)
  const [deleted, setDeleted] = useState(null)
  const [confirmOne, setConfirmOne] = useState(false)
  // Everyone.
  const [students, setStudents] = useState(null)
  // Decision 153: the server says whether it allows deleting everyone at all; until it has said, the section is not drawn
  const [purgeEnabled, setPurgeEnabled] = useState(false)
  const [countError, setCountError] = useState(null)
  const [purged, setPurged] = useState(null)
  const [confirmAll, setConfirmAll] = useState(false)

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

  useEffect(() => {
    loadCount()
  }, [loadCount])

  async function lookUp(event) {
    event.preventDefault()
    setLooking(true)
    setFound(null)
    setLookupMessage(null)
    setLookupFieldError(null)
    setDeleted(null)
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
    await deleteStudent(found.id)
    setDeleted(deletedOne(found.email))
    setFound(null)
    setAddress('')
    setConfirmOne(false)
    await loadCount()
  }

  async function purge() {
    try {
      const result = await purgeStudents(students)
      setPurged(deletedMany(result.deleted))
      setConfirmAll(false)
    } finally {
      await loadCount()
    }
  }

  return (
    <>
      <PageIntro
        title="Look up a person"
        lead="Find an account by its address. You can see where it stands and delete one student's data. You cannot see anything they wrote."
      />

      <Panel title="Find a person">
        <form noValidate onSubmit={lookUp} className="flex flex-col gap-4">
          <div className="flex flex-col gap-2">
            <label htmlFor="lookup-email" className="text-subhead font-semibold">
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
              className={fieldClass}
            />
            <FieldError id="lookup-email-error">{lookupFieldError}</FieldError>
          </div>
          <PrimaryButton type="submit" busy={looking} disabled={address.trim() === ''} className="self-start">
            {looking ? 'Looking…' : 'Look up'}
          </PrimaryButton>
        </form>
        <div aria-live="polite" className="flex flex-col gap-2 empty:hidden">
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
      </Panel>

      {found && (
        <Panel title="This account">
          <div className="flex items-center gap-3 rounded-card bg-page p-4">
            <Initials address={found.email} />
            <div className="flex min-w-0 flex-col gap-2">
              <span className="font-semibold break-all">{found.email}</span>
              <span className="flex flex-wrap gap-2">
                {found.role === 'ADMINISTRATOR' ? (
                  <StatusChip icon={ShieldCheck}>Administrator</StatusChip>
                ) : (
                  <>
                    {!found.active && <StatusChip icon={UserX}>Deactivated</StatusChip>}
                    {found.active && !found.passwordSet && <StatusChip icon={Clock}>Waiting for a password</StatusChip>}
                    {found.active && found.passwordSet && <StatusChip icon={CircleCheck}>Active</StatusChip>}
                    <StatusChip icon={FileClock}>{found.consentCurrent ? 'Consent is current' : 'Will be asked to agree again'}</StatusChip>
                  </>
                )}
              </span>
            </div>
          </div>
          {found.deletionDueAt && (
            <p className="text-subhead text-text-secondary">They asked to delete their own account. It is deleted on {formatDate(found.deletionDueAt)}, unless they restore it.</p>
          )}
          {found.role === 'ADMINISTRATOR' && <p className={noteClass}>{ADMINISTRATOR_NOT_DELETABLE}</p>}
          {found.role === 'STUDENT' && (
            <Button kind="destructive" onClick={() => setConfirmOne(true)} className="self-start">
              <Trash2 aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
              Delete account and data
            </Button>
          )}
        </Panel>
      )}

      {purgeEnabled && (
        <Panel
          title="Delete all students' data"
          lead="Switched on at the server. Deleting is permanent, and administrator accounts are not touched."
        >
          {countError && <ErrorMessage>{countError}</ErrorMessage>}
          {purged && (
            <p role="status" className={noteClass}>
              {purged}
            </p>
          )}
          {students === null && !countError && <p className="text-text-secondary">Counting student accounts…</p>}
          {students === 0 && <p className="text-text-secondary">There are no student accounts to delete.</p>}
          {students > 0 && (
            <>
              <p>{studentAccounts(students)} will be deleted, with everything held for {students === 1 ? 'it' : 'them'}.</p>
              <Button kind="destructive" onClick={() => setConfirmAll(true)} className="self-start">
                Delete all students
              </Button>
            </>
          )}
        </Panel>
      )}

      {confirmOne && found && (
        <ConfirmByTyping
          title="Delete this person's data?"
          confirm="Delete account and data"
          expected={found.email}
          label="Type the address again to confirm"
          onConfirm={deleteOne}
          onClose={() => setConfirmOne(false)}
        >
          <p>
            <span className="font-semibold break-all">{found.email}</span> and everything held for it goes for good. It cannot be undone. The knowledge base and the careers data are not touched.
          </p>
        </ConfirmByTyping>
      )}
      {confirmAll && (
        <ConfirmByTyping
          title="Delete all students' data?"
          confirm="Delete all students"
          expected={PURGE_PHRASE}
          label={`Type "${PURGE_PHRASE}" to confirm`}
          onConfirm={purge}
          onClose={() => setConfirmAll(false)}
        >
          <p>{studentAccounts(students ?? 0)} and all personal data held for {students === 1 ? 'it' : 'them'} will be deleted. It cannot be undone.</p>
        </ConfirmByTyping>
      )}
    </>
  )
}
