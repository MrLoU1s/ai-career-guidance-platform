import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { GOOGLE_FAILED, GOOGLE_SCHEDULED, GoogleButton, readGoogleReturn, useGoogleOffered } from '../components/GoogleButton.jsx'

import { useAuth } from '../auth/AuthContext.jsx'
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
import { Button, Checkbox, choiceRowClass } from '../components/controls.jsx'

export const ENTER_EMAIL = 'Enter your email address'
export const ENTER_PASSWORD = 'Enter your password'
export const RESTORE_ACCOUNT = 'Restore my account'
export const restoreQuestion = (date) => `This account is due to be deleted on ${date}. Restore it to sign in.`

// FR-01 sign-in (Figure 4.9; screen S1). The error area shows the server's own message, which is the same
// for every failure (FR-01 rule 7), and field messages appear under the field they name. "Forgot password?"
// (FR-11) and "Create account" (FR-12) are the two links Figure 4.9 gains (Decision 53).
export function SignIn() {
  const { signIn, restore, adopt, notice, returnAfterSignIn } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const offered = useGoogleOffered()
  // what a return from Google left in the address (Decision 134): a session, or that it did not work; read once and removed
  const [google] = useState(readGoogleReturn)

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [keepSignedIn, setKeepSignedIn] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})
  // FR-14 rule 3: the right password for an account whose own deletion is waiting; the date, until Restore or Cancel
  const [dueAt, setDueAt] = useState(null)

  useEffect(() => {
    if (google?.google === 'ok' && google.token) {
      const session = adopt({ accessToken: google.token, expiresAt: google.expiresAt, role: google.role }, null)
      navigate(returnAfterSignIn(session.role, location.state?.from), { replace: true })
    } else if (google?.google === 'failed') {
      setError(GOOGLE_FAILED)
    } else if (google?.google === 'scheduled') {
      setError(GOOGLE_SCHEDULED)
    }
    // once, for the return this page opened with
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function submit(event) {
    event.preventDefault()
    // an empty field is said beside it, in plain words, before anything is sent (T-16, W-03: not the validator's "must not be blank")
    const missing = {}
    if (email.trim() === '') {
      missing.email = ENTER_EMAIL
    }
    if (password === '') {
      missing.password = ENTER_PASSWORD
    }
    if (Object.keys(missing).length > 0) {
      setError(null)
      setFieldErrors(missing)
      document.getElementById(missing.email ? 'email' : 'password')?.focus()
      return
    }
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      const session = await signIn(email, password, keepSignedIn)
      // back to the address the student was on when they were turned away or their session ended (T-21), or the assistant
      navigate(returnAfterSignIn(session.role, location.state?.from), { replace: true })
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
      navigate(returnAfterSignIn(session.role, location.state?.from), { replace: true })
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
        </div>
        {dueAt !== null && (
          // FR-14 rule 3 (T-28): the account's state, in the card where the student is: the date, and the one thing to do about it
          <div className="flex flex-col gap-3">
            <p role="status">{restoreQuestion(deletionDate(dueAt))}</p>
            <PrimaryButton type="button" busy={busy} onClick={restoreAndSignIn}>
              {RESTORE_ACCOUNT}
            </PrimaryButton>
            <Button onClick={() => setDueAt(null)} disabled={busy}>
              Cancel
            </Button>
          </div>
        )}
        <GoogleButton offered={offered} divider="or use your password" />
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
        <label htmlFor="keep-signed-in" className={choiceRowClass}>
          <Checkbox id="keep-signed-in" checked={keepSignedIn} onChange={(event) => setKeepSignedIn(event.target.checked)} />
          Keep me signed in
        </label>
        {dueAt === null && (
          <PrimaryButton type="submit" busy={busy}>
            {busy ? 'Signing in…' : 'Sign in'}
          </PrimaryButton>
        )}
        <div className="flex flex-wrap justify-between gap-4">
          <TextLink to="/forgot-password">Forgot password?</TextLink>
          <TextLink to="/create-account">Create account</TextLink>
        </div>
      </form>
    </PublicPage>
  )
}
