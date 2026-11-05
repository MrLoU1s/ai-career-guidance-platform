import { useState } from 'react'

import { requestPasswordReset } from '../api.js'
import {
  ErrorMessage,
  FieldError,
  PrimaryButton,
  PublicPage,
  TextLink,
  cardClass,
  inputClass,
} from '../components/ui.jsx'
import { ResendButton } from '../components/ResendButton.jsx'
import { describe } from '../errors.js'

/** FR-11 step 1's fixed confirmation, whatever the address (rule 1). The wording is the specification's. */
export const RESET_CONFIRMATION = 'If an account exists for that address, we have sent a link to reset your password.'

// FR-11 step 1 / UC-11, screen S3: the response never depends on the address, so this screen never says
// whether an account exists. Only a malformed address is refused, by field.
const ENTER_EMAIL = 'Enter your email address'

export function ForgotPassword() {
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})
  const [done, setDone] = useState(false)

  async function submit(event) {
    event.preventDefault()
    if (email.trim() === '') {
      setError(null)
      setFieldErrors({ email: ENTER_EMAIL })
      document.getElementById('email')?.focus()
      return
    }
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      await requestPasswordReset(email)
      setDone(true)
    } catch (failure) {
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
      setBusy(false)
    }
  }

  if (done) {
    return (
      <PublicPage>
        <section className={cardClass}>
          <h1 className="text-title-1">Check your email</h1>
          <p role="status">{RESET_CONFIRMATION}</p>
          <ResendButton onResend={() => requestPasswordReset(email)} />
          <TextLink to="/sign-in">Back to sign in</TextLink>
        </section>
      </PublicPage>
    )
  }

  return (
    <PublicPage>
      <form noValidate onSubmit={submit} className={cardClass}>
        <div className="flex flex-col gap-2">
          <h1 className="text-title-1">Reset your password</h1>
          <p className="text-text-secondary">Enter your account's email address and we will send you a link.</p>
        </div>
        <div aria-live="polite">
          <ErrorMessage>{error}</ErrorMessage>
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="email" className="font-semibold">
            Email
          </label>
          <input
            id="email"
            type="email"
            autoComplete="email"
            required
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            aria-invalid={Boolean(fieldErrors.email)}
            aria-describedby={fieldErrors.email ? 'email-error' : undefined}
            className={inputClass}
          />
          <FieldError id="email-error">{fieldErrors.email}</FieldError>
        </div>
        <PrimaryButton type="submit" busy={busy}>
          {busy ? 'Sending…' : 'Send reset link'}
        </PrimaryButton>
        <TextLink to="/sign-in">Back to sign in</TextLink>
      </form>
    </PublicPage>
  )
}
