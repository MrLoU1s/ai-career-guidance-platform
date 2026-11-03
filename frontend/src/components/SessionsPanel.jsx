import { useState } from 'react'

import { signOutEverywhere } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { describe } from '../errors.js'
import { ErrorMessage, destructiveButtonClass, secondaryButtonClass } from './ui.jsx'

export const SIGNED_OUT_EVERYWHERE_NOTICE = 'You are signed out on every device. Sign in again to carry on.'

/**
 * "Sign out of all devices" (Decision 100(b); v2 plan 6.16). Signing in on a phone and a laptop at once is normal; this ends
 * every sign-in, this one too, and asks once before it does (in the page, never a browser dialog).
 */
export function SessionsPanel() {
  const { signOut } = useAuth()
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  async function confirm() {
    setBusy(true)
    setError(null)
    try {
      await signOutEverywhere()
      signOut({ notice: SIGNED_OUT_EVERYWHERE_NOTICE })
    } catch (failure) {
      setError(describe(failure))
      setBusy(false)
    }
  }

  return (
    <section
      aria-labelledby="sessions-title"
      className="flex flex-col gap-3 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
    >
      <h2 id="sessions-title" className="text-xl">
        Signed-in devices
      </h2>
      <p className="text-muted-ink">
        You can be signed in on more than one device at once, such as your phone and a laptop. If you signed in on a
        device that is not yours, or lost one, sign out everywhere.
      </p>
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
      {asking ? (
        <div className="flex flex-col gap-3">
          <p>This ends every sign-in, on this device too. Your data stays as it is.</p>
          <div className="flex flex-wrap gap-3">
            <button type="button" className={`${destructiveButtonClass} min-h-11`} onClick={confirm} disabled={busy}>
              {busy ? 'Signing out…' : 'Sign out everywhere'}
            </button>
            <button
              type="button"
              className={`${secondaryButtonClass} min-h-11`}
              onClick={() => setAsking(false)}
              disabled={busy}
            >
              Cancel
            </button>
          </div>
        </div>
      ) : (
        <div>
          <button type="button" className={`${secondaryButtonClass} min-h-11`} onClick={() => setAsking(true)}>
            Sign out of all devices
          </button>
        </div>
      )}
    </section>
  )
}
