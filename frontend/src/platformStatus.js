import { useSyncExternalStore } from 'react'

// Whether the platform is answering at all (T-32; design-system.md §20). When several calls fail because nothing answered (a lost
// connection, a call that ran out of time, the edge's own failures), the student is told once, in the shell, instead of by a red line
// in every list; the lists then show only their own "Try again". `api.js` is the one place that reports, since it is the one that calls
// the network (AGENTS.md section 8).

/** Calls that must fail, with no answer between them, before the student is told the platform is not answering. */
export const CALLS_NEEDED = 2

let failed = 0
let down = false
const listeners = new Set()

function set(next) {
  if (next !== down) {
    down = next
    listeners.forEach((listener) => listener())
  }
}

/** A call that nothing answered. */
export function platformFailed() {
  failed += 1
  set(failed >= CALLS_NEEDED)
}

/** A call the platform answered, with a result or with a refusal of its own: it is there. */
export function platformAnswered() {
  failed = 0
  set(false)
}

/** The student has moved to another screen: that screen's calls decide afresh. Also the tests' reset. */
export const resetPlatformStatus = platformAnswered

const subscribe = (listener) => {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** True while the platform is not answering; a component that reads it draws again when that changes. */
export function usePlatformDown() {
  return useSyncExternalStore(subscribe, () => down)
}
