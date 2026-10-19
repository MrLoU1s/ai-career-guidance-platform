// The buttons under an answer (item A2). The server chooses them and writes their words; the screen only knows where each
// kind of button may go. A destination is a name, never an address the server sent, so a message can take a student only
// to a module of this application. A button this list does not know is not shown.

const MODULES = {
  RECOMMENDATIONS: '/recommendations',
  CV_REVIEW: '/cv-review',
  INTERVIEW: '/interview',
  PROFILE: '/profile',
}

/** The modules that take a career with them, in router state. */
const TAKES_A_CAREER = new Set(['CV_REVIEW', 'INTERVIEW'])

/**
 * Where a next-step button goes, as the props of a router link, or null for a button this version cannot take. The career
 * travels in router state, not in the address, as the Recommendations screen carries it into the CV review and into interview
 * practice; each of those screens checks it against the active careers when it loads.
 */
export function destinationOf(action) {
  if (action?.kind !== 'OPEN' || !Object.hasOwn(MODULES, action.target) || typeof action.label !== 'string') {
    return null
  }
  const to = MODULES[action.target]
  return TAKES_A_CAREER.has(action.target) && action.careerId ? { to, state: { careerId: action.careerId } } : { to }
}
