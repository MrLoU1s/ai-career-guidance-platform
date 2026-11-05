import { useSyncExternalStore } from 'react'

// What happens while the student is not looking (T-23, IX-07, IX-08, IX-31; design-system.md §21). A tab that is hidden has finished
// something (an answer, a coaching run, a practice session): its title says so until the student comes back. And what a screen reads
// again every few seconds while it waits is not read while the tab is hidden, and is read at once when the student returns.

let waiting = 0
const listeners = new Set()

function emit() {
  listeners.forEach((listener) => listener())
}

/** Something new is waiting for a student whose tab is hidden; a visible tab is told by the screen itself and is not marked. */
export function notifyAttention() {
  if (typeof document !== 'undefined' && document.hidden) {
    waiting += 1
    emit()
  }
}

/** The student is back, or the tests start again. */
export function resetAttention() {
  if (waiting !== 0) {
    waiting = 0
    emit()
  }
}

if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) {
      resetAttention()
    }
  })
}

const subscribe = (listener) => {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** How many things are waiting for the student, for the tab's title. */
export function useAttention() {
  return useSyncExternalStore(subscribe, () => waiting)
}

/**
 * Calls `read` after `ms`, as `setTimeout` would, except that a hidden tab does not read: it reads once, at once, when the tab is shown
 * again (T-23: "polling paused while the tab is hidden").
 * @returns what stops it, for the effect's cleanup
 */
export function pollAfter(ms, read) {
  let stopWaiting = null
  const timer = setTimeout(() => {
    if (!document.hidden) {
      read()
      return
    }
    const shown = () => {
      if (!document.hidden) {
        document.removeEventListener('visibilitychange', shown)
        stopWaiting = null
        read()
      }
    }
    document.addEventListener('visibilitychange', shown)
    stopWaiting = () => document.removeEventListener('visibilitychange', shown)
  }, ms)
  return () => {
    clearTimeout(timer)
    stopWaiting?.()
  }
}
