import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { homeFor } from '../auth/session.js'
import { describe } from '../errors.js'
import { Brand, ErrorMessage, FieldError, Notice, PrimaryButton, inputClass } from '../components/ui.jsx'

// FR-01 sign-in (Figure 4.9; screen S1). The error area shows the server's own message, which is the same
// for every failure (FR-01 rule 7), and field messages appear under the field they name.
export function SignIn() {
  const { signIn, notice: sessionNotice } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const notice = location.state?.notice ?? sessionNotice

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [keepSignedIn, setKeepSignedIn] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      const session = await signIn(email, password, keepSignedIn)
      navigate(homeFor(session.role), { replace: true })
    } catch (failure) {
      setError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
      setBusy(false)
    }
  }

  return (
    <main className="flex min-h-screen flex-col items-center px-4 py-16">
      <div className="flex w-full max-w-md flex-col gap-8">
        <Brand />
        <form
          noValidate
          onSubmit={submit}
          className="flex flex-col gap-6 rounded-2xl border border-border-tint bg-surface p-8 shadow-soft"
        >
          <div className="flex flex-col gap-2">
            <h1 className="text-3xl">Sign in</h1>
            <p className="text-muted-ink">Career guidance for Kenyan undergraduates.</p>
          </div>
          <Notice>{notice}</Notice>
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
          <label htmlFor="keep-signed-in" className="flex items-center gap-2 text-muted-ink">
            <input
              id="keep-signed-in"
              type="checkbox"
              checked={keepSignedIn}
              onChange={(event) => setKeepSignedIn(event.target.checked)}
              className="size-4 accent-primary"
            />
            Keep me signed in
          </label>
          <PrimaryButton type="submit" disabled={busy}>
            {busy ? 'Signing in…' : 'Sign in'}
          </PrimaryButton>
        </form>
      </div>
    </main>
  )
}
