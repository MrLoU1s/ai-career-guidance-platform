// The buttons under an answer (item A2). The server chooses them and writes their words; the screen only knows where each
// kind of button may go. A destination is a name, never an address the server sent, so a message can take a student only
// to a module of this application. A button this list does not know is not shown.

const MODULES = {
  RECOMMENDATIONS: '/recommendations',
  CV_REVIEW: '/cv-review',
  PROFILE: '/profile',
}

/**
 * Where a next-step button goes, as the props of a router link, or null for a button this version cannot take. The career
 * travels in router state, not in the address, as the Recommendations screen carries it into the CV review; the CV Review
 * screen checks it against the active careers when it loads.
 */
export function destinationOf(action) {
  if (action?.kind !== 'OPEN' || !Object.hasOwn(MODULES, action.target) || typeof action.label !== 'string') {
    return null
  }
  const to = MODULES[action.target]
  return action.target === 'CV_REVIEW' && action.careerId ? { to, state: { careerId: action.careerId } } : { to }
}
