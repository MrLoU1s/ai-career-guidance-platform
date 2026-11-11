import { useState } from 'react'
import { useNavigate } from 'react-router'

import { completeGoogleSignUp, register } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { CodeStep } from '../components/CodeStep.jsx'
import { ConsentStatement } from '../components/ConsentStatement.jsx'
import { GoogleButton, readGoogleReturn, useGoogleOffered } from '../components/GoogleButton.jsx'
import { Checkbox, choiceRowClass } from '../components/controls.jsx'
import { ErrorMessage, FieldError, PrimaryButton, PublicPage, TextLink, cardClass, inputClass } from '../components/ui.jsx'
import { CONSENT_LINK, CONSENT_NEEDED, CONSENT_SENTENCE_AFTER, CONSENT_SENTENCE_BEFORE } from '../consent.js'
import { describe } from '../errors.js'

export const ENTER_NAME = 'Enter your name'
export const ENTER_EMAIL = 'Enter your email address'

/** Moves to the statement lower on the page, and puts focus on its heading so a keyboard or a screen reader lands there too. */
function readStatement(event) {
  event.preventDefault()
  const statement = document.getElementById('consent-statement')
  statement?.scrollIntoView?.({ block: 'start' })
  const title = document.getElementById('consent-title')
  title?.setAttribute('tabindex', '-1')
  title?.focus()
}

/** The one sentence of consent, with a link to the full statement lower on the same page, and its box. */
function ConsentBox({ checked, onChange, error }) {
  return (
    <div className="flex flex-col gap-2">
      <div className="flex items-start gap-3">
        <Checkbox
          id="consent"
          checked={checked}
          onChange={(event) => onChange(event.target.checked)}
          aria-invalid={Boolean(error)}
          aria-describedby={error ? 'consent-words consent-error' : 'consent-words'}
          aria-label="I have read the consent statement and agree"
          className="mt-3"
        />
        <p id="consent-words" className="min-w-0 py-2">
          <label htmlFor="consent" className="cursor-pointer">
            {CONSENT_SENTENCE_BEFORE}
          </label>
          <a href="#consent-statement" onClick={readStatement} className="font-semibold text-action underline">
            {CONSENT_LINK}
          </a>
          <label htmlFor="consent" className="cursor-pointer">
            {CONSENT_SENTENCE_AFTER}
          </label>
        </p>
      </div>
      <FieldError id="consent-error">{error}</FieldError>
    </div>
  )
}

// FR-12 / UC-12 as Decision 134 changed it (sprint-8e-specification.md): Google, or a name and an email address; consent as one sentence
// with a link to the full statement and a box; then a six-digit code sent to the address, and after it the password. The form is short
// enough for its button to be seen on a phone, and the full statement stands on the same page below it, without signing in and without
// a press: this page is the privacy and terms address the Google client holds, so what it promises must be readable here by anyone. The
// screen never says whether an address has an account.
export function CreateAccount() {
  const offered = useGoogleOffered()
  const navigate = useNavigate()
  const { adopt, returnAfterSignIn } = useAuth()
  // a first Google sign-in returns here with the address and name Google proved; the account is made only on "Create my account"
  const [google] = useState(() => {
    const returned = readGoogleReturn()
    return returned?.google === 'new' && returned.pending ? returned : null
  })
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [consent, setConsent] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})
  const [sent, setSent] = useState(false)

  async function submit(event) {
    event.preventDefault()
    // said beside the field, before anything is sent (T-03)
    const missing = {}
    if (name.trim() === '') {
      missing.name = ENTER_NAME
    }
    if (email.trim() === '') {
      missing.email = ENTER_EMAIL
    }
    if (!consent) {
      missing.consentAccepted = CONSENT_NEEDED
    }
    if (Object.keys(missing).length > 0) {
      setError(null)
      setFieldErrors(missing)
      document.getElementById(missing.name ? 'name' : missing.email ? 'email' : 'consent')?.focus()
      return
    }
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      await register(name.trim(), email.trim(), true)
      setSent(true)
    } catch (failure) {
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
    } finally {
      setBusy(false)
    }
  }

  async function createWithGoogle(event) {
    event.preventDefault()
    if (!consent) {
      setFieldErrors({ consentAccepted: CONSENT_NEEDED })
      document.getElementById('consent')?.focus()
      return
    }
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      const session = adopt(await completeGoogleSignUp(google.pending, true), google.email)
      navigate(returnAfterSignIn(session.role), { replace: true })
    } catch (failure) {
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
      setBusy(false)
    }
  }

  if (sent) {
    return (
      <PublicPage>
        <CodeStep
          email={email.trim()}
          purpose="register"
          name={name.trim()}
          consent
          onResend={() => register(name.trim(), email.trim(), true)}
          onBack={() => setSent(false)}
        />
      </PublicPage>
    )
  }

  if (google) {
    return (
      <PublicPage>
        <form noValidate onSubmit={createWithGoogle} className={cardClass}>
          <div className="flex flex-col gap-2">
            <h1 className="text-title-1">Create your account</h1>
            <p className="text-text-secondary">Google confirmed this address. Agree to the consent statement to finish.</p>
          </div>
          <div aria-live="polite">
            <ErrorMessage>{error}</ErrorMessage>
          </div>
          <dl className="flex flex-col gap-1">
            {google.name && (
              <div>
                <dt className="sr-only">Name</dt>
                <dd className="font-semibold wrap-anywhere">{google.name}</dd>
              </div>
            )}
            <div>
              <dt className="sr-only">Email</dt>
              <dd className="text-text-secondary wrap-anywhere">{google.email}</dd>
            </div>
          </dl>
          <ConsentBox checked={consent} onChange={setConsent} error={fieldErrors.consentAccepted} />
          <PrimaryButton type="submit" busy={busy}>
            {busy ? 'Creating…' : 'Create my account'}
          </PrimaryButton>
          <TextLink to="/sign-in">Back to sign in</TextLink>
        </form>
        <section className={cardClass}>
          <ConsentStatement />
        </section>
      </PublicPage>
    )
  }

  return (
    <PublicPage>
      <form noValidate onSubmit={submit} className={cardClass}>
        <div className="flex flex-col gap-2">
          <h1 className="text-title-1">Create your account</h1>
          <p className="text-text-secondary">Career guidance for Kenyan undergraduates.</p>
        </div>
        <div aria-live="polite">
          <ErrorMessage>{error}</ErrorMessage>
        </div>
        <GoogleButton offered={offered} />
        <div className="flex flex-col gap-2">
          <label htmlFor="name" className="font-semibold">
            Name
          </label>
          <input
            id="name"
            type="text"
            autoComplete="name"
            maxLength={80}
            required
            value={name}
            onChange={(event) => setName(event.target.value)}
            aria-invalid={Boolean(fieldErrors.name)}
            aria-describedby={fieldErrors.name ? 'name-error' : undefined}
            className={inputClass}
          />
          <FieldError id="name-error">{fieldErrors.name}</FieldError>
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
        <ConsentBox checked={consent} onChange={setConsent} error={fieldErrors.consentAccepted} />
        <PrimaryButton type="submit" busy={busy}>
          {busy ? 'Sending…' : 'Send me a code'}
        </PrimaryButton>
        <p className="text-text-secondary">
          Have an account? <TextLink to="/sign-in" inline>Sign in</TextLink>
        </p>
      </form>
      <section className={cardClass}>
        <ConsentStatement />
      </section>
    </PublicPage>
  )
}
