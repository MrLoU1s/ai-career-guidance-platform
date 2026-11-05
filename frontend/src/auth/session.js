// Where the sign-in token lives in the browser (FR-01 rule 3; Decision 53, D6).
//
// sessionStorage by default, so the token goes when the tab closes; localStorage only when
// "Keep me signed in" was ticked, so it survives closing the browser. Signing in, signing out and any
// 401 clear both stores, so a token never lingers in the one that was not chosen.
//
// What is stored is exactly the sign-in response minus its tokenType: the token, when it expires, and
// the role, which chooses routes only. The server checks the role on every request (NFR-05); the
// token itself is never decoded here.

const KEY = 'careerguidance.session'
const ROLES = ['STUDENT', 'ADMINISTRATOR']

function stores() {
  return [window.sessionStorage, window.localStorage]
}

export function clearSession() {
  for (const store of stores()) {
    try {
      store.removeItem(KEY)
    } catch {
      // Storage can be unavailable (private mode, blocked site data); nothing to clear then.
    }
  }
}

export function saveSession({ accessToken, expiresAt, role }, keepSignedIn) {
  clearSession()
  const store = keepSignedIn ? window.localStorage : window.sessionStorage
  store.setItem(KEY, JSON.stringify({ accessToken, expiresAt, role }))
}

/** The current session, or null. An expired or malformed one is cleared and treated as absent. */
export function loadSession(now = Date.now()) {
  for (const store of stores()) {
    let raw
    try {
      raw = store.getItem(KEY)
    } catch {
      continue
    }
    if (raw === null) {
      continue
    }
    const session = parse(raw)
    if (session === null || Date.parse(session.expiresAt) <= now) {
      clearSession()
      return null
    }
    return session
  }
  return null
}

function parse(raw) {
  try {
    const value = JSON.parse(raw)
    const valid =
      typeof value?.accessToken === 'string' &&
      value.accessToken.length > 0 &&
      typeof value.expiresAt === 'string' &&
      !Number.isNaN(Date.parse(value.expiresAt)) &&
      ROLES.includes(value.role)
    return valid ? { accessToken: value.accessToken, expiresAt: value.expiresAt, role: value.role } : null
  } catch {
    return null
  }
}

/** Where each role lands after signing in (FR-01; Figure 4.9 interpretation). */
export function homeFor(role) {
  return role === 'ADMINISTRATOR' ? '/admin' : '/assistant'
}

const NOT_RETURNED_TO = ['/', '/sign-in', '/create-account', '/forgot-password', '/set-password']

/**
 * Where a student goes after signing in again (T-21, IX-10): the address they were on, when it is a real address of their own area.
 * Anything else (another role's address, the sign-in screens, a preview page, a value that is not an address of this site) is the
 * role's home. The application builds the address itself, but it is checked all the same.
 */
export function returnPath(role, address) {
  if (typeof address !== 'string' || !address.startsWith('/') || address.startsWith('//') || address.includes('\\')) {
    return homeFor(role)
  }
  const path = address.split(/[?#]/)[0]
  const own = role === 'ADMINISTRATOR' ? path === '/admin' || path.startsWith('/admin/') : !path.startsWith('/admin')
  return own && !NOT_RETURNED_TO.includes(path) && !path.startsWith('/_preview') ? address : homeFor(role)
}
