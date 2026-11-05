import { useState } from 'react'
import { useNavigate } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { homeFor } from '../auth/session.js'
import {
  ErrorMessage,
  FieldError,
  Notice,
  PrimaryButton,
  PublicPage,
  TextLink,
  cardClass,
  inputClass,
} from '../components/ui.jsx'
import { describe } from '../errors.js'
import { deletionDate } from '../components/AccountDeletionPanel.jsx'
import { buttonClass } from '../components/controls.jsx'

export const RESTORE_ACCOUNT = 'Restore my account'
export const restoreQuestion = (date) => `This account is due to be deleted on ${date}. Restore it to sign in.`

// FR-01 sign-in (Figure 4.9; screen S1). The error area shows the server's own message, which is the same
// for every failure (FR-01 rule 7), and field messages appear under the field they name. "Forgot password?"
// (FR-11) and "Create account" (FR-12) are the two links Figure 4.9 gains (Decision 53).
export function SignIn() {
  const { signIn, restore, notice } = useAuth()
  const navigate = useNavigate()

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [keepSignedIn, setKeepSignedIn] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})
  // FR-14 rule 3: the right password for an account whose own deletion is waiting; the date, until Restore or Cancel
  const [dueAt, setDueAt] = useState(null)

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      const session = await signIn(email, password, keepSignedIn)
      navigate(homeFor(session.role), { replace: true })
    } catch (failure) {
      if (failure?.code === 'deletion-scheduled' && failure.deletionDueAt) {
        setDueAt(failure.deletionDueAt)
        setBusy(false)
        return
      }
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
      setBusy(false)
    }
  }

  // FR-14 rule 4: the account is given back as it was, and signed in.
  async function restoreAndSignIn() {
    setBusy(true)
    setError(null)
    try {
      const session = await restore(email, password, keepSignedIn)
      navigate(homeFor(session.role), { replace: true })
    } catch (failure) {
      setDueAt(null)
      setError(describe(failure))
      setBusy(false)
    }
  }

  return (
    <PublicPage>
      <form noValidate onSubmit={submit} className={cardClass}>
        <div className="flex flex-col gap-2">
          <h1 className="text-title-1">Sign in</h1>
          <p className="text-text-secondary">Career guidance for Kenyan undergraduates.</p>
        </div>
        <Notice>{notice}</Notice>
        <div aria-live="polite">
          <ErrorMessage>{error}</ErrorMessage>
          {dueAt !== null && (
            <div className="flex flex-col gap-3">
              <p>{restoreQuestion(deletionDate(dueAt))}</p>
              <div className="flex flex-wrap gap-3">
                <button type="button" onClick={restoreAndSignIn} disabled={busy} className={buttonClass('secondary')}>
                  {RESTORE_ACCOUNT}
                </button>
                <button type="button" onClick={() => setDueAt(null)} disabled={busy} className={buttonClass('secondary')}>
                  Cancel
                </button>
              </div>
            </div>
          )}
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="email" className="font-semibold">
            Email
          </label>
          <input
            id="email"
            type="email"
            autoComplete="username"
            required
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            aria-invalid={Boolean(fieldErrors.email)}
            aria-describedby={fieldErrors.email ? 'email-error' : undefined}
            className={inputClass}
          />
          <FieldError id="email-error">{fieldErrors.email}</FieldError>
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="password" className="font-semibold">
            Password
          </label>
          <input
            id="password"
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            aria-invalid={Boolean(fieldErrors.password)}
            aria-describedby={fieldErrors.password ? 'password-error' : undefined}
            className={inputClass}
          />
          <FieldError id="password-error">{fieldErrors.password}</FieldError>
        </div>
        <label htmlFor="keep-signed-in" className="flex items-center gap-2 text-text-secondary">
          <input
            id="keep-signed-in"
            type="checkbox"
            checked={keepSignedIn}
            onChange={(event) => setKeepSignedIn(event.target.checked)}
            className="size-4 accent-action"
          />
          Keep me signed in
        </label>
        <PrimaryButton type="submit" disabled={busy}>
          {busy ? 'Signing in…' : 'Sign in'}
        </PrimaryButton>
        <div className="flex flex-wrap justify-between gap-4">
          <TextLink to="/forgot-password">Forgot password?</TextLink>
          <TextLink to="/create-account">Create account</TextLink>
        </div>
      </form>
    </PublicPage>
  )
}
