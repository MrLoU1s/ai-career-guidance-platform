import { Navigate, useLocation } from 'react-router'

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

/** "/" and any unknown path: each user's home, or sign-in. */
export function HomeRedirect() {
  const { session } = useAuth()
  return <Navigate to={session === null ? '/sign-in' : homeFor(session.role)} replace />
}
