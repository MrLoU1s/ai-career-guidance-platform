import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import * as api from '../api.js'
import { claimDrafts, clearAllDrafts } from '../drafts.js'
import { resetIdentity } from '../identity.js'
import { clearSession, loadSession, returnPath, saveSession } from './session.js'

const AuthContext = createContext(null)

/** Shown on the sign-in page after a protected call is refused with 401 (derived copy, R4). */
export const SESSION_ENDED_NOTICE = 'Your session has ended. Sign in again.'

export function AuthProvider({ children }) {
  const [session, setSession] = useState(() => loadSession())
  // Held here, not in navigation state: clearing the session makes the route guards redirect to sign-in
  // on their own, and that redirect must not lose the notice.
  const [notice, setNotice] = useState(null)
  // Where the student was when their session ended, so that signing in again returns them there (T-21, IX-10). Held here, like the notice,
  // because clearing the session makes the guards redirect on their own. Signing out on purpose forgets it: the next person to sign in
  // on this tab starts at the assistant.
  const [returnTo, setReturnTo] = useState(null)
  // set by signing out on purpose: an address a guard noted on the way out is then not returned to either
  const deliberate = useRef(false)
  const navigate = useNavigate()
  const location = useLocation()
  const here = useRef(location)
  here.current = location

  // The api module reports a 401 here; it has already cleared the stored token.
  useEffect(() => {
    api.setUnauthorizedHandler(() => {
      const { pathname, search, hash } = here.current
      setReturnTo(`${pathname}${search}${hash}`)
      setNotice(SESSION_ENDED_NOTICE)
      setSession(null)
    })
    return () => api.setUnauthorizedHandler(() => {})
  }, [])

  const signIn = useCallback(async (email, password, keepSignedIn) => {
    const response = await api.signIn(email, password, keepSignedIn)
    const next = { accessToken: response.accessToken, expiresAt: response.expiresAt, role: response.role }
    claimDrafts(email)
    saveSession(next, keepSignedIn)
    setNotice(null)
    setSession(next)
    return next
  }, [])

  // FR-14 rule 4: "Restore my account" signs in as sign-in does, and the account's own deletion is called off.
  const restore = useCallback(async (email, password, keepSignedIn) => {
    const response = await api.restoreAccount(email, password, keepSignedIn)
    const next = { accessToken: response.accessToken, expiresAt: response.expiresAt, role: response.role }
    claimDrafts(email)
    saveSession(next, keepSignedIn)
    setNotice(null)
    setSession(next)
    return next
  }, [])

  // FR-01 rule 8: signing out is the client discarding its token; there is no server call. An optional
  // { notice } is shown on the sign-in page (for example after a password is set, FR-11 rule 11). It is read
  // defensively because a button's onClick hands its event object as the first argument.
  /** A session the server has already given (a Google sign-in, Decision 134): kept for this visit, not beyond it. */
  const adopt = useCallback((response, email) => {
    const next = { accessToken: response.accessToken, expiresAt: response.expiresAt, role: response.role }
    if (email) {
      claimDrafts(email)
    }
    saveSession(next, false)
    setNotice(null)
    setSession(next)
    return next
  }, [])

  const signOut = useCallback((options) => {
    clearSession()
    // what was typed and not sent goes with the student who typed it (T-21), and so does the address they were on
    clearAllDrafts()
    // the name and photo shown in the app are the signed-in student's; the next person on this device starts without them
    resetIdentity()
    deliberate.current = true
    setReturnTo(null)
    setNotice(typeof options?.notice === 'string' ? options.notice : null)
    setSession(null)
    navigate('/sign-in', { replace: true })
  }, [navigate])

  // The address a student returns to after signing in again: the one a session ended on, or the one a guard turned them away from, and
  // only an address of their own area (never another role's, never the sign-in screens themselves).
  const returnAfterSignIn = useCallback((role, from = null) => returnPath(role, deliberate.current ? null : (returnTo ?? from)), [returnTo])

  // Once signed in the address has been used: a later session that ends sets its own
  useEffect(() => {
    if (session !== null) {
      deliberate.current = false
      setReturnTo(null)
    }
  }, [session])

  const value = useMemo(
    () => ({ session, notice, signIn, restore, adopt, signOut, returnAfterSignIn }),
    [session, notice, signIn, restore, adopt, signOut, returnAfterSignIn],
  )
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const value = useContext(AuthContext)
  if (value === null) {
    throw new Error('useAuth must be used inside <AuthProvider>')
  }
  return value
}
