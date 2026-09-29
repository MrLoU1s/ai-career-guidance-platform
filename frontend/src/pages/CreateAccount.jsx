import { useState } from 'react'

import { register } from '../api.js'
import {
  ErrorMessage,
  FieldError,
  PrimaryButton,
  PublicPage,
  TextLink,
  cardClass,
  inputClass,
} from '../components/ui.jsx'
import {
  CONSENT_CHECKBOX_LABEL,
  CONSENT_INTRO,
  CONSENT_SECTIONS,
  CONSENT_TITLE,
} from '../consent.js'
import { describe } from '../errors.js'

/** FR-12's fixed confirmation, whatever the address (rule 1). The wording is the specification's. */
export const REGISTER_CONFIRMATION = 'If that address can be used, we have sent it a link to set your password.'

// FR-12 / UC-12, screen S2: an email address and the consent statement; no password is taken here, it is set
// through the emailed link (screen S4). The server names a refused field (an address outside the permitted
// domains, consent not given) and those messages are shown as sent.
export function CreateAccount() {
  const [email, setEmail] = useState('')
  const [consent, setConsent] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})
  const [done, setDone] = useState(false)

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      await register(email, consent)
      setDone(true)
    } catch (failure) {
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
      setBusy(false)
    }
  }

  if (done) {
    return (
      <PublicPage wide>
        <section className={cardClass}>
          <h1 className="text-3xl">Check your email</h1>
          <p role="status">{REGISTER_CONFIRMATION}</p>
          <TextLink to="/sign-in">Back to sign in</TextLink>
        </section>
      </PublicPage>
    )
  }

  return (
    <PublicPage wide>
      <form noValidate onSubmit={submit} className={cardClass}>
        <h1 className="text-3xl">Create an account</h1>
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
        <section
          id="consent-statement"
          aria-labelledby="consent-title"
          className="flex flex-col gap-2 rounded-lg border border-border-tint bg-tint p-4"
        >
          <h2 id="consent-title" className="text-xl">
            {CONSENT_TITLE}
          </h2>
          <p>{CONSENT_INTRO}</p>
          {CONSENT_SECTIONS.map((section) => (
            <p key={section.heading}>
              <strong className="font-semibold">{section.heading}</strong> {section.text}
            </p>
          ))}
        </section>
        <div className="flex flex-col gap-2">
          <label htmlFor="consent" className="flex items-start gap-2">
            <input
              id="consent"
              type="checkbox"
              checked={consent}
              onChange={(event) => setConsent(event.target.checked)}
              aria-invalid={Boolean(fieldErrors.consentAccepted)}
              aria-describedby={
                fieldErrors.consentAccepted ? 'consent-statement consent-error' : 'consent-statement'
              }
              className="mt-1 size-4 shrink-0 accent-primary"
            />
            {CONSENT_CHECKBOX_LABEL}
          </label>
          <FieldError id="consent-error">{fieldErrors.consentAccepted}</FieldError>
        </div>
        <PrimaryButton type="submit" disabled={busy}>
          {busy ? 'Creating…' : 'Create account'}
        </PrimaryButton>
        <TextLink to="/sign-in">Back to sign in</TextLink>
      </form>
    </PublicPage>
  )
}
