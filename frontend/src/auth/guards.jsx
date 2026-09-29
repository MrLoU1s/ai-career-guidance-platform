import { Navigate } from 'react-router'

import { useAuth } from './AuthContext.jsx'
import { homeFor } from './session.js'

// The client half of NFR-05 (the specification's rule R5). These guards only choose which screen to
// show; the server refuses the wrong role (403) or no session (401) on every call regardless.

/** A screen for one role. Nobody signed in goes to sign-in; the other role goes to its own home. */
export function RequireRole({ role, children }) {
  const { session } = useAuth()
  if (session === null) {
    return <Navigate to="/sign-in" replace />
  }
  if (session.role !== role) {
    return <Navigate to={homeFor(session.role)} replace />
  }
  return children
}

/** Sign-in, create account, forgot password: a signed-in user is sent to their home instead. */
export function SignedOutOnly({ children }) {
  const { session } = useAuth()
  return session === null ? children : <Navigate to={homeFor(session.role)} replace />
}

/** "/" and any unknown path: each user's home, or sign-in. */
export function HomeRedirect() {
  const { session } = useAuth()
  return <Navigate to={session === null ? '/sign-in' : homeFor(session.role)} replace />
}
