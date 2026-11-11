import { useEffect, useState } from 'react'

import { getSignInProviders } from '../api.js'
import { buttonClass } from './controls.jsx'

export const CONTINUE_WITH_GOOGLE = 'Continue with Google'
export const GOOGLE_FAILED = 'Google sign-in did not work. Try again, or use your email address.'
export const GOOGLE_SCHEDULED = 'This account is due to be deleted. Sign in with your password to restore it.'

/** Where the server starts a Google sign-in (same origin; it redirects to Google and Google returns to the server). */
export const GOOGLE_START = '/api/auth/google/start'

/** Whether Google sign-in is offered: the server says so only when its Google client is configured. False until it answers. */
export function useGoogleOffered() {
  const [offered, setOffered] = useState(false)
  useEffect(() => {
    let current = true
    getSignInProviders()
      .then((providers) => current && setOffered(providers?.google === true))
      .catch(() => current && setOffered(false))
    return () => {
      current = false
    }
  }, [])
  return offered
}

/**
 * What a return from Google left in the address's fragment (`#google=ok&token=…`), read once and taken out of the address before the
 * page paints, as the set-password token is: a fragment is never sent to a server, and it must not stay in the history.
 */
export function readGoogleReturn() {
  const hash = window.location.hash
  if (!hash.startsWith('#') || !hash.includes('google=')) {
    return null
  }
  const parts = Object.fromEntries(new URLSearchParams(hash.slice(1)))
  window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
  return parts
}

/** Google's "G", drawn here in the text's own colour: a mark that says which service, not Google's coloured artwork. */
function GoogleMark() {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" className="size-[1.25em]" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round">
      <path d="M20.5 12.2H12.4" />
      <path d="M20.5 12.2a8.4 8.4 0 1 1-2.5-6.1" />
    </svg>
  )
}

/**
 * "Continue with Google" (Decision 134): a link the browser follows to the server, which starts the sign-in. It names the method
 * (`managing-accounts.md`: "Always identify the authentication method you offer"). Drawn only when Google is offered, with the divider
 * that separates it from the email form.
 */
export function GoogleButton({ offered, divider = 'or use your email' }) {
  if (!offered) {
    return null
  }
  return (
    <>
      <a href={GOOGLE_START} className={buttonClass('secondary', 'w-full justify-center')}>
        <GoogleMark />
        {CONTINUE_WITH_GOOGLE}
      </a>
      <div className="flex items-center gap-3 text-subhead text-text-secondary" role="separator">
        <span className="h-px grow bg-separator" />
        {divider}
        <span className="h-px grow bg-separator" />
      </div>
    </>
  )
}
