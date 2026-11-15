// The buttons under an answer (item A2). The server chooses them and writes their words; the screen only knows where each
// kind of button may go. A destination is a name, never an address the server sent, so a message can take a student only
// to a module of this application. A button this list does not know is not shown.

const MODULES = {
  RECOMMENDATIONS: '/careers',
  CV_REVIEW: '/cv',
  INTERVIEW: '/interview',
  PROFILE: '/you',
  // The interest check (Decision 83): a screen of its own, opened from the exploration conversation.
  INTERESTS: '/careers/interests',
}

/** The modules that take a career, or a direction beyond the catalogue, with them, in router state. */
const TAKES_A_CAREER = new Set(['CV_REVIEW', 'INTERVIEW'])

/**
 * Where a next-step button goes, as the props of a router link, or null for a button this version cannot take. The career
 * travels in router state, not in the address, as the Recommendations screen carries it into CV coaching and into interview
 * practice; each of those screens checks it against the active careers when it loads. The interest check takes the conversation
 * it was opened from, so that finishing it (or pressing Not now) returns there and the exploration goes on
 * (Decision 83(d)); opened from anywhere that has no conversation it takes none.
 *
 * @param {{conversationId?: string|number|null}} [where] the conversation the button is shown in, if any
 */
export function destinationOf(action, where = {}) {
  if (action?.kind !== 'OPEN' || !Object.hasOwn(MODULES, action.target) || typeof action.label !== 'string') {
    return null
  }
  const to = MODULES[action.target]
  if (action.target === 'INTERESTS') {
    const conversationId = where.conversationId ?? null
    return conversationId === null
      ? { to, state: { back: '/assistant', done: '/careers' } }
      : { to, state: { conversationId, back: `/assistant/${conversationId}`, done: `/assistant/${conversationId}` } }
  }
  if (TAKES_A_CAREER.has(action.target)) {
    // Decision 150: a direction beyond the catalogue travels as its title, as a direction's tiles on Careers send it; the flow turns it
    // into a target by its profile (Decision 149)
    if (typeof action.direction === 'string' && action.direction) {
      return { to, state: { direction: action.direction } }
    }
    if (action.careerId) {
      return { to, state: { careerId: action.careerId } }
    }
  }
  return { to }
}
