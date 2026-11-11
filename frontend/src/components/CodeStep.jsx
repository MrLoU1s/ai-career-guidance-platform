import { useEffect, useRef, useState } from 'react'
import { ChevronLeft } from 'lucide-react'
import { useNavigate } from 'react-router'

import { verifyCode } from '../api.js'
import { describe } from '../errors.js'
import { ResendButton } from './ResendButton.jsx'
import { ErrorMessage, FieldError, PrimaryButton, cardClass, inputClass } from './ui.jsx'

export const CODE_LENGTH = 6
export const ENTER_CODE = 'Enter the 6-digit code from the email.'
/** The same sentence whatever the address (FR-12 rule 1): it never says whether the address has an account. */
export const codeSent = (email) => `If ${email} can be used, we have sent it a 6-digit code. It works once and expires in 10 minutes.`

/**
 * The code typed back (Decision 134; sprint-8e-specification.md, FR-12 rules 5 and 8): one field for the six digits, so a paste and the
 * phone's own suggestion above the keyboard both work (`autocomplete="one-time-code"`, a number pad), "Verify", and "Send a new code",
 * which waits a minute. A proved code leads to the set-password step with the short-lived token it was given, carried in the address's
 * fragment exactly as before, which that screen takes out of the address at once.
 *
 * @param purpose `register` or `reset`
 * @param name the name typed at sign-up and @param consent the consent ticked there (sent again: the account is made only now)
 * @param onResend asks for another code, the same request as before
 * @param onBack returns to the form
 */
export function CodeStep({ email, purpose, name = null, consent = false, onResend, onBack }) {
  const navigate = useNavigate()
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldError, setFieldError] = useState(null)
  const field = useRef(null)

  useEffect(() => {
    field.current?.focus()
  }, [])

  async function submit(event) {
    event.preventDefault()
    const digits = code.replace(/\D/g, '')
    if (digits.length !== CODE_LENGTH) {
      setError(null)
      setFieldError(ENTER_CODE)
      field.current?.focus()
      return
    }
    setBusy(true)
    setError(null)
    setFieldError(null)
    try {
      const proved = await verifyCode(email, purpose, digits, name, consent)
      navigate(`/set-password#token=${encodeURIComponent(proved.token)}`, { replace: true })
    } catch (failure) {
      setError(describe(failure))
      setBusy(false)
      setCode('')
      field.current?.focus()
    }
  }

  return (
    <form noValidate onSubmit={submit} className={cardClass}>
      <button type="button" onClick={onBack} className="inline-flex min-h-11 items-center gap-1 self-start font-semibold text-action">
        <ChevronLeft aria-hidden="true" strokeWidth={2} className="size-[1.125em]" />
        Back
      </button>
      <div className="flex flex-col gap-2">
        <h1 className="text-title-1">Enter your code</h1>
        <p role="status" className="text-text-secondary wrap-anywhere">
          {codeSent(email)}
        </p>
      </div>
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
      <div className="flex flex-col gap-2">
        <label htmlFor="code" className="font-semibold">
          Code
        </label>
        <input
          id="code"
          ref={field}
          type="text"
          inputMode="numeric"
          autoComplete="one-time-code"
          pattern="[0-9]*"
          maxLength={CODE_LENGTH + 2}
          value={code}
          onChange={(event) => setCode(event.target.value.replace(/[^\d\s]/g, ''))}
          aria-invalid={Boolean(fieldError)}
          aria-describedby={fieldError ? 'code-error' : undefined}
          className={`${inputClass} text-center text-title-2 tabular-nums`}
        />
        <FieldError id="code-error">{fieldError}</FieldError>
      </div>
      <PrimaryButton type="submit" busy={busy}>
        {busy ? 'Checking…' : 'Verify'}
      </PrimaryButton>
      <ResendButton onResend={onResend} label="Send a new code" waiting={(seconds) => `Send a new code in ${seconds} ${seconds === 1 ? 'second' : 'seconds'}.`} />
    </form>
  )
}
