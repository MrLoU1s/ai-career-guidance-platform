import { useEffect, useState } from 'react'

import { describe } from '../errors.js'
import { ErrorMessage, secondaryButtonClass } from './ui.jsx'

/** How long "Send again" stays unavailable after a send (v2 plan 6.4). */
export const RESEND_WAIT_SECONDS = 60

/**
 * "Send again" after an emailed code was sent (a link, before Decision 134). It waits {@link RESEND_WAIT_SECONDS} first, counted here in the browser from the
 * moment of the send. The wait is the same whatever the address, so it reveals nothing about whether the address has an account
 * (FR-11 rule 1, FR-12 rule 1); the server's own limit of five an hour per account still stands behind it.
 *
 * @param onResend sends the same request again; its failure is shown as the server sent it
 */
export function ResendButton({
  onResend,
  waitSeconds = RESEND_WAIT_SECONDS,
  label = 'Send again',
  waiting = (seconds) => `You can send it again in ${seconds} ${seconds === 1 ? 'second' : 'seconds'}.`,
}) {
  const [remaining, setRemaining] = useState(waitSeconds)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    if (remaining <= 0) {
      return undefined
    }
    const timer = setTimeout(() => setRemaining((seconds) => seconds - 1), 1000)
    return () => clearTimeout(timer)
  }, [remaining])

  async function resend() {
    setBusy(true)
    setError(null)
    try {
      await onResend()
      setRemaining(waitSeconds)
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex flex-col gap-2">
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
      <button type="button" className={secondaryButtonClass} disabled={busy || remaining > 0} onClick={resend}>
        {busy ? 'Sending…' : label}
      </button>
      {remaining > 0 ? (
        <p className="text-text-secondary" role="timer">
          {waiting(remaining)}
        </p>
      ) : null}
    </div>
  )
}
