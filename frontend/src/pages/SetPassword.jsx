import { useLayoutEffect, useState } from 'react'

import { setPassword } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import {
  ErrorMessage,
  FieldError,
  PrimaryButton,
  PublicPage,
  TextLink,
  cardClass,
  inputClass,
} from '../components/ui.jsx'
import { describe } from '../errors.js'

/** Shown on the sign-in page once a password is set: setting it does not sign the student in (FR-11 rule 11). */
export const PASSWORD_SET_NOTICE = 'Your password is set. Sign in with your new password.'

/**
 * The one message for every unusable link (FR-11 exceptions). The server sends it for a used, expired,
 * altered or superseded link; the app shows it without a request only when the address carries no token
 * at all. A test pins this to InvalidLinkException.MESSAGE in the backend.
 */
export const INVALID_LINK_MESSAGE = 'This link is invalid or has expired. Request a new one.'

/**
 * The token sits in the URL fragment (FR-11 rule 6), which the browser never sends to a server or puts in a
 * Referer header. This only reads it; removing it from the address bar is removeFragment below. It is pure so
 * that React's StrictMode, which runs state initialisers twice, sees the same token both times.
 */
function readToken() {
  const hash = window.location.hash
  if (!hash.startsWith('#')) {
    return null
  }
  const token = new URLSearchParams(hash.slice(1)).get('token')
  return token ? token : null
}

/** Takes the fragment out of the address bar and the current history entry (history.replaceState). */
function removeFragment() {
  if (window.location.hash) {
    window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
  }
}

// FR-11 step 2, shared with FR-12 (screen S4). The token is kept in this component's memory only: never in
// storage, a query string, the console or any request but the one POST body. Reloading the page therefore
// loses it, and the student sees the invalid-link message and requests a new link.
export function SetPassword() {
  const { signOut } = useAuth()
  const [token] = useState(readToken)
  const [invalidMessage, setInvalidMessage] = useState(token ? null : INVALID_LINK_MESSAGE)
  const [newPassword, setNewPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})

  // Before the browser paints, so the token is never on screen in the address bar longer than it has to be.
  useLayoutEffect(() => {
    removeFragment()
  }, [])

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      await setPassword(token, newPassword)
      signOut({ notice: PASSWORD_SET_NOTICE })
    } catch (failure) {
      const fields = failure.fieldErrors ?? {}
      if (fields.token || (failure.status === 400 && Object.keys(fields).length === 0 && failure.detail)) {
        // An unusable link: the link is dead, so the form goes too. A field error on the token itself
        // (a link cut or padded in transit) is the same thing to the student.
        setInvalidMessage(failure.detail && !fields.token ? failure.detail : INVALID_LINK_MESSAGE)
      } else {
        // A weak password names its field and leaves the link usable (FR-11 exceptions).
        setError(describe(failure))
        setFieldErrors(fields)
      }
      setBusy(false)
    }
  }

  if (invalidMessage) {
    return (
      <PublicPage>
        <section className={cardClass}>
          <h1 className="text-3xl">Set your password</h1>
          <ErrorMessage>{invalidMessage}</ErrorMessage>
          <TextLink to="/forgot-password">Forgot password?</TextLink>
          <TextLink to="/sign-in">Back to sign in</TextLink>
        </section>
      </PublicPage>
    )
  }

  return (
    <PublicPage>
      <form noValidate onSubmit={submit} className={cardClass}>
        <h1 className="text-3xl">Set your password</h1>
        <div aria-live="polite">
          <ErrorMessage>{error}</ErrorMessage>
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="new-password" className="font-semibold">
            New password
          </label>
          <input
            id="new-password"
            type="password"
            autoComplete="new-password"
            required
            value={newPassword}
            onChange={(event) => setNewPassword(event.target.value)}
            aria-invalid={Boolean(fieldErrors.newPassword)}
            aria-describedby={fieldErrors.newPassword ? 'password-hint password-error' : 'password-hint'}
            className={inputClass}
          />
          <p id="password-hint" className="text-muted-ink">
            8 to 64 characters.
          </p>
          <FieldError id="password-error">{fieldErrors.newPassword}</FieldError>
        </div>
        <PrimaryButton type="submit" disabled={busy}>
          {busy ? 'Saving…' : 'Set password'}
        </PrimaryButton>
      </form>
    </PublicPage>
  )
}
