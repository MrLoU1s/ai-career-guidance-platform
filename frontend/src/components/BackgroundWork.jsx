import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router'

import { listCoachingRuns, listInterviews } from '../api.js'
import { notifyAttention } from '../attention.js'
import { clearDraft, readDraft, writeDraft } from '../drafts.js'
import { coachingRunPath, interviewPath } from '../routes.js'
import { buttonClass } from './controls.jsx'

// Work the student started and left (T-23, IX-07; design-system.md §21): a coaching run or a practice session being prepared keeps going
// when they go to another screen, and the shell tells them when it is done, on whichever screen they are on, with a link. Only what
// the student started is watched, from the moment they start it; the work itself is the server's, and nothing here starts, stops or
// changes any of it.

/** How often what is watched is looked at: while the tab is shown, and, more slowly, while it is hidden (the tab's title says so). */
export const WATCH_MS = 6000
export const WATCH_HIDDEN_MS = 30000
/** How long a notice stays. The status of every run and session is in its list as well, so a notice missed is not a thing lost. */
export const NOTICE_MS = 12000

export const COACHING_READY = 'Your coaching is ready.'
export const COACHING_STOPPED = 'Your coaching stopped before it was finished.'
export const PRACTICE_READY = 'Your practice session is ready.'
export const PRACTICE_FAILED = 'Your practice session could not be prepared.'
export const VIEW = 'View'

const KEPT = 'watching'

const KINDS = {
  coaching: {
    list: () => listCoachingRuns().then((items) => items.map((item) => ({ id: String(item.coachingRunId), status: item.status }))),
    done: (status) => status !== 'RUNNING',
    words: (status) => (status === 'DONE' ? COACHING_READY : COACHING_STOPPED),
    path: coachingRunPath,
  },
  interview: {
    list: () => listInterviews().then((found) => found.sessions.map((item) => ({ id: String(item.interviewSessionId), status: item.status }))),
    done: (status) => status !== 'PREPARING',
    words: (status) => (status === 'FAILED' ? PRACTICE_FAILED : PRACTICE_READY),
    path: interviewPath,
  },
}

const BackgroundContext = createContext({ watch: () => {} })

/** `watch(kind, id)`: the student has started a run (`'coaching'`) or a practice session (`'interview'`) and may leave it. */
export function useBackground() {
  return useContext(BackgroundContext)
}

function kept() {
  const held = readDraft(KEPT)
  return Array.isArray(held) ? held.filter((item) => item && Object.hasOwn(KINDS, item.kind) && typeof item.id === 'string') : []
}

const sameItem = (a, b) => a.kind === b.kind && a.id === b.id

/**
 * Watches what the student has started and tells them, on any screen, when it is done (T-23). It looks at the student's own list of runs
 * or sessions (one read for each kind) every few seconds, slowly while the tab is hidden, and never at the work whose own screen is
 * open and shown, which reads it itself. A finished one is a notice with "View", and, in a hidden tab, a mark on the tab's title.
 */
export function BackgroundWork({ children }) {
  const location = useLocation()
  const [watching, setWatching] = useState(kept)
  const [notices, setNotices] = useState([])
  const serial = useRef(0)

  const watch = useCallback((kind, id) => {
    const item = { kind, id: String(id) }
    setWatching((current) => (current.some((one) => sameItem(one, item)) ? current : [...current, item]))
  }, [])

  // what is watched survives a reload, and goes with the student who started it
  useEffect(() => {
    if (watching.length === 0) {
      clearDraft(KEPT)
    } else {
      writeDraft(KEPT, watching)
    }
  }, [watching])

  // the student is on the screen of one, and looking: it shows its own state, so it is not also announced
  useEffect(() => {
    const onScreen = (item) => location.pathname === KINDS[item.kind].path(item.id)
    const unwatch = () => {
      if (!document.hidden) {
        setWatching((current) => (current.some(onScreen) ? current.filter((item) => !onScreen(item)) : current))
      }
    }
    unwatch()
    document.addEventListener('visibilitychange', unwatch)
    return () => document.removeEventListener('visibilitychange', unwatch)
  }, [location.pathname])

  useEffect(() => {
    if (watching.length === 0) {
      return undefined
    }
    let alive = true
    let timer = null
    const look = async () => {
      const finished = []
      const gone = []
      for (const kind of Object.keys(KINDS)) {
        // the screen of a run or session reads it itself while it is open and shown
        const mine = watching.filter((item) => item.kind === kind && (location.pathname !== KINDS[kind].path(item.id) || document.hidden))
        if (mine.length === 0) {
          continue
        }
        try {
          const found = await KINDS[kind].list()
          for (const item of mine) {
            const now = found.find((one) => one.id === item.id)
            if (now === undefined) {
              gone.push(item)
            } else if (KINDS[kind].done(now.status)) {
              finished.push({ ...item, status: now.status })
            }
          }
        } catch {
          // the platform did not answer: it is looked at again in a moment, and the screens say so themselves
        }
      }
      if (!alive || (finished.length === 0 && gone.length === 0)) {
        return
      }
      const over = (item) => [...finished, ...gone].some((one) => sameItem(one, item))
      setWatching((current) => current.filter((item) => !over(item)))
      setNotices((current) => [
        ...current,
        ...finished.map((item) => {
          serial.current += 1
          notifyAttention()
          return { serial: serial.current, words: KINDS[item.kind].words(item.status), to: KINDS[item.kind].path(item.id) }
        }),
      ])
    }
    const schedule = () => {
      timer = setTimeout(
        async () => {
          await look()
          if (alive) {
            schedule()
          }
        },
        document.hidden ? WATCH_HIDDEN_MS : WATCH_MS,
      )
    }
    schedule()
    return () => {
      alive = false
      clearTimeout(timer)
    }
  }, [watching, location.pathname])

  const dismiss = useCallback((id) => setNotices((current) => current.filter((notice) => notice.serial !== id)), [])
  const value = useMemo(() => ({ watch }), [watch])

  return (
    <BackgroundContext.Provider value={value}>
      {children}
      <ReadyNotices notices={notices} onDismiss={dismiss} />
    </BackgroundContext.Provider>
  )
}

/** The notices, under the top bar: one line and one plain action each (design-system.md §7), read out politely; the region is always there. */
function ReadyNotices({ notices, onDismiss }) {
  return (
    <div aria-live="polite" className="pointer-events-none fixed inset-x-0 top-0 z-40 pt-[env(safe-area-inset-top)]">
      <div className="mt-12 flex flex-col items-center gap-2 px-4">
        {notices.map((notice) => (
          <ReadyNotice key={notice.serial} notice={notice} onDismiss={onDismiss} />
        ))}
      </div>
    </div>
  )
}

function ReadyNotice({ notice, onDismiss }) {
  useEffect(() => {
    const timer = setTimeout(() => onDismiss(notice.serial), NOTICE_MS)
    return () => clearTimeout(timer)
  }, [notice.serial, onDismiss])
  return (
    <div className="pointer-events-auto flex min-h-11 max-w-content items-center gap-4 rounded-card bg-page py-1 pr-2 pl-4 shadow-float transition-opacity duration-(--duration-fast) ease-standard starting:opacity-0">
      <span className="min-w-0 wrap-anywhere">{notice.words}</span>
      <Link to={notice.to} onClick={() => onDismiss(notice.serial)} className={`${buttonClass('plain')} shrink-0`}>
        {VIEW}
      </Link>
    </div>
  )
}
