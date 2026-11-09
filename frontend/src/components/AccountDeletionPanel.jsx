import { useRef, useState } from 'react'

import { getDeletionDate, scheduleDeletion } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { describe } from '../errors.js'
import { Button } from './controls.jsx'
import { ConfirmSheet } from './Sheet.jsx'
import { ErrorMessage } from './ui.jsx'

// One date format everywhere (ui-audit K-29): "18 Nov 2026, 19:12", in the reader's own time zone.
const when = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })
export const deletionDate = (iso) => when.format(new Date(iso))

export const DELETE_ACCOUNT = 'Delete my account'
export const DELETE_ACCOUNT_TITLE = 'Delete your account?'
export const DELETE_ACCOUNT_LEAD = 'Your account and everything in it is deleted after 14 days, and you can restore it until then.'
export const deletionWarning = (date) =>
  `Your account and everything in it will be deleted on ${date}: your profile, conversations, what the assistant remembers, your ` +
  'interest check and picture, your recommendations, your record and CV versions, your coaching and your interview practice. ' +
  'Until then you can sign in to restore it, and nothing will be lost. After that it cannot be undone.'
export const deletionNotice = (date) => `Your account will be deleted on ${date}. To keep it, sign in before then.`

/**
 * FR-14 (Decision 112(a); sprint-8b-specification.md): "Delete my account" in Profile's account section (T-28). The destructive button
 * asks the server for the date the deletion would happen, then opens the confirming sheet (design-system.md §17), which names what goes
 * and that date, starts on Cancel, and says a failure inside itself; the red button signs out everywhere and shows the date on the
 * sign-in page. Never a browser dialog.
 */
export function AccountDeletionPanel() {
  const { signOut } = useAuth()
  const [due, setDue] = useState(null)
  const [error, setError] = useState(null)
  const button = useRef(null)

  async function ask() {
    setError(null)
    try {
      setDue((await getDeletionDate()).deletionDueAt)
    } catch (failure) {
      setError(describe(failure))
    }
  }

  async function confirm() {
    const scheduled = await scheduleDeletion()
    signOut({ notice: deletionNotice(deletionDate(scheduled.deletionDueAt)) })
  }

  return (
    <section aria-labelledby="delete-account-title" className="flex flex-col gap-3 rounded-card bg-grouped p-6">
      <h2 id="delete-account-title" className="text-title-2">
        Delete your account
      </h2>
      <p className="text-text-secondary">{DELETE_ACCOUNT_LEAD}</p>
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
      <div>
        <Button ref={button} kind="destructive" onClick={ask} aria-haspopup="dialog">
          {DELETE_ACCOUNT}
        </Button>
      </div>
      {due !== null && (
        <ConfirmSheet
          title={DELETE_ACCOUNT_TITLE}
          confirm={DELETE_ACCOUNT}
          keep="Keep my account"
          onConfirm={confirm}
          onClose={() => setDue(null)}
          returnFocus={() => button.current}
        >
          <p>{deletionWarning(deletionDate(due))}</p>
        </ConfirmSheet>
      )}
    </section>
  )
}
