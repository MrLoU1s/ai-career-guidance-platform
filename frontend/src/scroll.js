import { useEffect, useLayoutEffect, useRef } from 'react'
import { useLocation, useNavigationType } from 'react-router'

// Scroll that follows the history (T-22, IX-01, IX-02; design-system.md §21). The router is the plain one (Decision 114), which restores
// nothing, so this is a small hook keyed by the history entry's own key: a new screen opens at its top, and Back and Forward (and a reload,
// which returns to its own entry) return to where the student was, once the screen has the height to be scrolled to.

const STORE = 'careerguidance.scroll'
const MOST = 60
const positions = new Map()

function load() {
  if (positions.size > 0) {
    return
  }
  try {
    const held = JSON.parse(window.sessionStorage.getItem(STORE) ?? '[]')
    if (Array.isArray(held)) {
      held.forEach(([key, y]) => typeof key === 'string' && Number.isFinite(y) && positions.set(key, y))
    }
  } catch {
    // no storage: positions last for this visit
  }
}

function persist() {
  try {
    const kept = [...positions].slice(-MOST)
    window.sessionStorage.setItem(STORE, JSON.stringify(kept))
  } catch {
    // nothing to keep it in
  }
}

/** How long a screen that loads its content is given to grow tall enough for the position it is being returned to. */
export const RESTORE_WAIT_MS = 2000

/**
 * Restores scroll as the history does. `enabled` is false for a screen that places the view itself (the assistant: a reopened
 * conversation opens at the start of its last answer, and the view follows the words, design-system.md §8.4), which this leaves alone.
 */
export function useScrollRestoration(enabled, screen = null) {
  const location = useLocation()
  const type = useNavigationType()
  const key = useRef(location.key)
  // the screen the last entry was (Decision 148): moving between entries of one screen (Careers' list and a career's detail over it)
  // leaves the scroll where the student has it
  const lastScreen = useRef(null)
  const on = useRef(enabled)
  on.current = enabled

  // the browser's own restoration would run before the screen has its content, and then fight this
  useLayoutEffect(() => {
    const previous = window.history.scrollRestoration
    try {
      window.history.scrollRestoration = 'manual'
    } catch {
      // a browser without the setting restores as it does
    }
    return () => {
      try {
        window.history.scrollRestoration = previous
      } catch {
        // nothing to put back
      }
    }
  }, [])

  // where the student is, for the entry they are on; written out when they stop, and when the page is hidden or closed
  useEffect(() => {
    load()
    let timer = null
    const note = () => {
      if (on.current) {
        positions.set(key.current, window.scrollY)
        clearTimeout(timer)
        timer = setTimeout(persist, 250)
      }
    }
    const flush = () => {
      clearTimeout(timer)
      persist()
    }
    window.addEventListener('scroll', note, { passive: true })
    window.addEventListener('pagehide', flush)
    return () => {
      window.removeEventListener('scroll', note)
      window.removeEventListener('pagehide', flush)
      clearTimeout(timer)
    }
  }, [])

  // a new entry: its top, or, on Back, Forward and reload, the place it was left
  useLayoutEffect(() => {
    key.current = location.key
    const same = screen !== null && lastScreen.current === screen
    lastScreen.current = screen
    if (!enabled || same) {
      return undefined
    }
    load()
    const target = type === 'POP' ? (positions.get(location.key) ?? 0) : 0
    if (location.hash !== '' && type !== 'POP') {
      return undefined
    }
    window.scrollTo(0, 0)
    if (target <= 0) {
      return undefined
    }
    // the content may arrive after the screen does: keep trying until the page is tall enough, until the student takes the scroll
    // themselves, or until the wait is over
    let frame = 0
    const until = performance.now() + RESTORE_WAIT_MS
    const stop = () => {
      cancelAnimationFrame(frame)
      window.removeEventListener('wheel', stop)
      window.removeEventListener('touchstart', stop)
      window.removeEventListener('keydown', stop)
    }
    const place = () => {
      const room = document.documentElement.scrollHeight - window.innerHeight
      window.scrollTo(0, Math.min(target, Math.max(room, 0)))
      if (room >= target || performance.now() > until) {
        stop()
        return
      }
      frame = requestAnimationFrame(place)
    }
    window.addEventListener('wheel', stop, { passive: true })
    window.addEventListener('touchstart', stop, { passive: true })
    window.addEventListener('keydown', stop)
    place()
    return stop
  }, [location.key, location.hash, type, enabled, screen])
}
