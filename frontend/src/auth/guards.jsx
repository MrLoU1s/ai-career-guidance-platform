import { Navigate, useLocation } from 'react-router'

import { Landing } from '../pages/landing/Landing.jsx'
import { useAuth } from './AuthContext.jsx'
import { homeFor } from './session.js'

// The client half of NFR-05 (the specification's rule R5). These guards only choose which screen to
// show; the server refuses the wrong role (403) or no session (401) on every call regardless.

/** A screen for one role. Nobody signed in goes to sign-in; the other role goes to its own home. */
export function RequireRole({ role, children }) {
  const { session } = useAuth()
  const location = useLocation()
  if (session === null) {
    // the address asked for is carried to sign-in, which returns the student to it (T-21, IX-10)
    return <Navigate to="/sign-in" replace state={{ from: `${location.pathname}${location.search}${location.hash}` }} />
  }
  if (session.role !== role) {
    return <Navigate to={homeFor(session.role)} replace />
  }
  return children
}

/** Sign-in, create account, forgot password: a signed-in user is sent to their home instead. */
export function SignedOutOnly({ children }) {
  const { session, returnAfterSignIn } = useAuth()
  const location = useLocation()
  return session === null ? children : <Navigate to={returnAfterSignIn(session.role, location.state?.from)} replace />
}

/**
 * "/": a signed-in student or administrator goes to their home, as before; a visitor who is not signed in sees the landing page
 * (Decision 159; v2 plan §6.24), which was a redirect to sign-in until then. `/` stays public and is never put behind sign-in: Google's
 * Branding holds it as the app's home page. The page is in the first download, not fetched on arrival, because a first visit to `/` is
 * exactly who it is for (design-system.md §25's rule for a new screen), and a returning student never draws it.
 */
export function HomeRedirect() {
  const { session } = useAuth()
  return session === null ? <Landing /> : <Navigate to={homeFor(session.role)} replace />
}
