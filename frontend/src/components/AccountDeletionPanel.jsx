import { useState } from 'react'

import { getDeletionDate, scheduleDeletion } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { describe } from '../errors.js'
import { ErrorMessage, destructiveButtonClass, secondaryButtonClass } from './ui.jsx'

// One date format everywhere (ui-audit K-29): "18 Nov 2026, 19:12", in the reader's own time zone.
const when = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })
export const deletionDate = (iso) => when.format(new Date(iso))

export const DELETE_ACCOUNT = 'Delete my account'
export const KEEP_ACCOUNT = 'Keep my account'
export const deletionWarning = (date) =>
  `Your account and everything in it will be deleted on ${date}: your profile, conversations, what the assistant remembers, your ` +
  'interest check and picture, your recommendations, your record and CV versions, your coaching and your interview practice. ' +
  'Until then you can sign in to restore it, and nothing will be lost. After that it cannot be undone.'
export const deletionNotice = (date) => `Your account will be deleted on ${date}. To keep it, sign in before then.`

/**
 * FR-14 (Decision 112(a); sprint-8b-specification.md): "Delete my account" in Profile's account section. The confirmation, in the
 * page and never a browser dialog, names what is deleted and the date it happens; the press signs out everywhere and shows the date on
 * the sign-in page. A plain panel: Sprint 8C styles it.
 */
export function AccountDeletionPanel() {
  const { signOut } = useAuth()
  const [due, setDue] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  async function ask() {
    setError(null)
    setBusy(true)
    try {
      setDue((await getDeletionDate()).deletionDueAt)
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  async function confirm() {
    setBusy(true)
    setError(null)
    try {
      const scheduled = await scheduleDeletion()
      signOut({ notice: deletionNotice(deletionDate(scheduled.deletionDueAt)) })
    } catch (failure) {
      setError(describe(failure))
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby="delete-account-title" className="flex flex-col gap-3 rounded-2xl border border-border-tint bg-surface p-6">
      <h2 id="delete-account-title" className="text-xl">
        Delete your account
      </h2>
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
      {due === null ? (
        <div>
          <button type="button" className={`${secondaryButtonClass} min-h-11`} onClick={ask} disabled={busy}>
            {DELETE_ACCOUNT}
          </button>
        </div>
      ) : (
        <div className="flex flex-col gap-3">
          <p>{deletionWarning(deletionDate(due))}</p>
          <div className="flex flex-wrap gap-3">
            <button type="button" className={`${destructiveButtonClass} min-h-11`} onClick={confirm} disabled={busy}>
              {DELETE_ACCOUNT}
            </button>
            <button type="button" className={`${secondaryButtonClass} min-h-11`} onClick={() => setDue(null)} disabled={busy}>
              {KEEP_ACCOUNT}
            </button>
          </div>
        </div>
      )}
    </section>
  )
}
