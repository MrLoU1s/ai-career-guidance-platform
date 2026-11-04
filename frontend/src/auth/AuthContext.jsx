import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router'

import * as api from '../api.js'
import { clearSession, loadSession, saveSession } from './session.js'

const AuthContext = createContext(null)

/** Shown on the sign-in page after a protected call is refused with 401 (derived copy, R4). */
export const SESSION_ENDED_NOTICE = 'Your session has ended. Sign in again.'

export function AuthProvider({ children }) {
  const [session, setSession] = useState(() => loadSession())
  // Held here, not in navigation state: clearing the session makes the route guards redirect to sign-in
  // on their own, and that redirect must not lose the notice.
  const [notice, setNotice] = useState(null)
  const navigate = useNavigate()

  // The api module reports a 401 here; it has already cleared the stored token.
  useEffect(() => {
    api.setUnauthorizedHandler(() => {
      setNotice(SESSION_ENDED_NOTICE)
      setSession(null)
    })
    return () => api.setUnauthorizedHandler(() => {})
  }, [])

  const signIn = useCallback(async (email, password, keepSignedIn) => {
    const response = await api.signIn(email, password, keepSignedIn)
    const next = { accessToken: response.accessToken, expiresAt: response.expiresAt, role: response.role }
    saveSession(next, keepSignedIn)
    setNotice(null)
    setSession(next)
    return next
  }, [])

  // FR-14 rule 4: "Restore my account" signs in as sign-in does, and the account's own deletion is called off.
  const restore = useCallback(async (email, password, keepSignedIn) => {
    const response = await api.restoreAccount(email, password, keepSignedIn)
    const next = { accessToken: response.accessToken, expiresAt: response.expiresAt, role: response.role }
    saveSession(next, keepSignedIn)
    setNotice(null)
    setSession(next)
    return next
  }, [])

  // FR-01 rule 8: signing out is the client discarding its token; there is no server call. An optional
  // { notice } is shown on the sign-in page (for example after a password is set, FR-11 rule 11). It is read
  // defensively because a button's onClick hands its event object as the first argument.
  const signOut = useCallback((options) => {
    clearSession()
    setNotice(typeof options?.notice === 'string' ? options.notice : null)
    setSession(null)
    navigate('/sign-in', { replace: true })
  }, [navigate])

  const value = useMemo(
    () => ({ session, notice, signIn, restore, signOut }),
    [session, notice, signIn, restore, signOut],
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
