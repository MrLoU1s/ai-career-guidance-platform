import { Check, Circle, Eye, EyeOff } from 'lucide-react'
import { useLayoutEffect, useState } from 'react'

import { setPassword } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import {
  RULES,
  SERVER_ALSO_REFUSES,
  STRENGTH_LABEL,
  TOO_LONG_MESSAGE,
  fitsBytes,
  meetsRules,
  strength,
} from '../auth/passwordRules.js'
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

export const MISMATCH_MESSAGE = 'The two passwords do not match.'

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
  const [confirmation, setConfirmation] = useState('')
  const [confirmationLeft, setConfirmationLeft] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})

  const mismatch =
    confirmation.length > 0 &&
    confirmation !== newPassword &&
    (confirmationLeft || confirmation.length >= newPassword.length)
  const ready = meetsRules(newPassword) && confirmation === newPassword

  // Before the browser paints, so the token is never on screen in the address bar longer than it has to be.
  useLayoutEffect(() => {
    removeFragment()
  }, [])

  async function submit(event) {
    event.preventDefault()
    if (!ready || busy) {
      return
    }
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
          <h1 className="text-title-1">Set your password</h1>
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
        <h1 className="text-title-1">Set your password</h1>
        <div aria-live="polite">
          <ErrorMessage>{error}</ErrorMessage>
        </div>
        <PasswordField
          id="new-password"
          label="New password"
          toggleName="new password"
          autoComplete="new-password"
          value={newPassword}
          onChange={(value) => {
            setNewPassword(value)
            setFieldErrors({})
          }}
          invalid={Boolean(fieldErrors.newPassword)}
          describedBy={fieldErrors.newPassword ? 'password-rules password-error' : 'password-rules'}
        >
          <Checklist password={newPassword} />
          <FieldError id="password-error">{fieldErrors.newPassword}</FieldError>
        </PasswordField>
        <PasswordField
          id="confirm-password"
          label="Confirm new password"
          toggleName="confirmation"
          autoComplete="new-password"
          value={confirmation}
          onChange={setConfirmation}
          onBlur={() => setConfirmationLeft(true)}
          invalid={mismatch}
          describedBy={mismatch ? 'confirm-error' : undefined}
        >
          <FieldError id="confirm-error">{mismatch ? MISMATCH_MESSAGE : null}</FieldError>
        </PasswordField>
        <PrimaryButton type="submit" disabled={busy || !ready}>
          {busy ? 'Saving…' : 'Set password'}
        </PrimaryButton>
      </form>
    </PublicPage>
  )
}

/** A password input with its own show-password toggle (Decision 100(a)); the toggle only changes what is drawn. */
function PasswordField({ id, label, toggleName, autoComplete, value, onChange, onBlur, invalid, describedBy, children }) {
  const [shown, setShown] = useState(false)
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={id} className="font-semibold">
        {label}
      </label>
      <div className="relative">
        <input
          id={id}
          type={shown ? 'text' : 'password'}
          autoComplete={autoComplete}
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          required
          value={value}
          onChange={(event) => onChange(event.target.value)}
          onBlur={onBlur}
          aria-invalid={invalid}
          aria-describedby={describedBy}
          className={`${inputClass} pr-12`}
        />
        <button
          type="button"
          onClick={() => setShown((now) => !now)}
          aria-label={shown ? `Hide ${toggleName}` : `Show ${toggleName}`}
          aria-pressed={shown}
          aria-controls={id}
          className="absolute inset-y-0 right-0 flex min-h-11 min-w-11 items-center justify-center rounded-r-control text-text-secondary hover:text-text"
        >
          {shown ? <EyeOff aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" /> : <Eye aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />}
        </button>
      </div>
      {children}
    </div>
  )
}

const METER_STYLE = {
  weak: { filled: 1 },
  medium: { filled: 2 },
  strong: { filled: 3 },
}

/** The rule as a checklist that ticks as each part is met, and the meter; both worked out here, nothing sent. */
function Checklist({ password }) {
  const level = strength(password)
  const style = METER_STYLE[level]
  return (
    <div id="password-rules" className="flex flex-col gap-3">
      {password.length > 0 && (
        <div className="flex items-center gap-3">
          <div className="flex flex-1 gap-1" aria-hidden="true">
            {[1, 2, 3].map((segment) => (
              <span
                key={segment}
                className={`h-1.5 flex-1 rounded-full ${segment <= style.filled ? 'bg-text-secondary' : 'bg-fill'}`}
              />
            ))}
          </div>
          <p className="text-text-secondary" aria-live="polite">
            Strength: <span className="font-semibold text-text">{STRENGTH_LABEL[level]}</span>
          </p>
        </div>
      )}
      <ul className="flex flex-col gap-1" aria-label="Your password needs">
        {RULES.map((rule) => {
          const met = rule.met(password)
          return (
            <li key={rule.id} className={`flex items-center gap-2 ${met ? 'text-text' : 'text-text-secondary'}`}>
              {met ? (
                <Check aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
              ) : (
                <Circle aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
              )}
              <span>
                {rule.label}
                <span className="sr-only">{met ? ' (done)' : ' (not yet)'}</span>
              </span>
            </li>
          )
        })}
      </ul>
      {!fitsBytes(password) && <p className="text-danger">{TOO_LONG_MESSAGE}</p>}
      <p className="text-text-secondary">{SERVER_ALSO_REFUSES}</p>
    </div>
  )
}
