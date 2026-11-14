import { useCallback, useEffect, useRef, useState } from 'react'

import { Trash2, Undo2 } from 'lucide-react'

/** How long a small deletion can be undone (T-11, Decision 111(a)(6)): five seconds. */
export const UNDO_MS = 5000

/** The notice's one action (design-system.md §7: one line and at most one plain action). */
export const UNDO = 'Undo'

// Every notice on the page: a deletion anywhere replaces any notice showing, so two never stand on top of each other (the Profile
// screen has three lists that delete with undo).
const showing = new Set()

/**
 * A small deletion with undo (T-11; Decision 111(a)(6); design-system.md §7 and §17): an entry, a note or a job description goes from the
 * screen at once, with a notice that can bring it back for five seconds. The delete request is held on the device for those five
 * seconds, and sent when they run out, when another deletion replaces the notice, when the student leaves the screen, or when the page
 * is hidden (a tab closed or switched away on a phone); Undo sends nothing, so the server never changes and there is nothing to restore
 * there. If the request then fails, the item comes back and `onFailed` says why.
 *
 * The screen keeps its own list and asks `hides(key)` while drawing it, so a list read again during the five seconds does not bring the
 * item back. A removal that succeeds stays hidden: the server no longer has it.
 *
 * @param returnFocus where focus goes when the notice closes with focus inside it (the list's heading), never the page's start
 * @returns `remove({ key, words, commit, onFailed })`; `hides(key)`; `flush()`, which sends what is held now (before a step that
 *   deletes everything, so the two requests go in order); and `notice`, to hand to `<UndoNotice>`
 */
export function useUndo({ returnFocus = null } = {}) {
  const [hidden, setHidden] = useState(() => new Set())
  const [shown, setShown] = useState(null)
  const pending = useRef(null)
  const box = useRef(null)
  const back = useRef(returnFocus)
  back.current = returnFocus

  // the notice closes: focus inside it moves on first, while the notice is still on the page to tell
  const close = useCallback(() => {
    if (box.current?.contains(document.activeElement)) {
      back.current?.()?.focus()
    }
    setShown(null)
  }, [])

  const unhide = useCallback((key) => {
    setHidden((current) => {
      const next = new Set(current)
      next.delete(key)
      return next
    })
  }, [])

  // send the held request now, and close the notice; settles when the request has (a failure is `onFailed`'s, never thrown)
  const flush = useCallback(() => {
    const held = pending.current
    if (held === null) {
      return Promise.resolve()
    }
    pending.current = null
    clearTimeout(held.timer)
    close()
    return Promise.resolve()
      .then(held.commit)
      .catch((error) => {
        unhide(held.key)
        held.onFailed?.(error)
      })
  }, [unhide, close])

  const start = useCallback(
    (ms) => {
      const held = pending.current
      if (held !== null) {
        clearTimeout(held.timer)
        held.endsAt = Date.now() + ms
        held.timer = setTimeout(flush, ms)
      }
    },
    [flush],
  )

  useEffect(() => {
    showing.add(flush)
    return () => showing.delete(flush)
  }, [flush])

  const remove = useCallback(
    ({ key, words, commit, onFailed }) => {
      for (const other of showing) {
        other()
      }
      // where focus was: the pressed control goes with its row, and a keyboard's focus should not fall to the page's start
      const hadFocus = typeof document !== 'undefined' ? document.activeElement : null
      pending.current = { key, commit, onFailed, timer: null, endsAt: 0, remaining: UNDO_MS, hadFocus }
      setHidden((current) => new Set(current).add(key))
      setShown({ key, words, serial: Date.now() })
      start(UNDO_MS)
    },
    [flush, start],
  )

  const undo = useCallback(() => {
    const held = pending.current
    if (held === null) {
      return
    }
    pending.current = null
    clearTimeout(held.timer)
    close()
    unhide(held.key)
  }, [unhide, close])

  // the time stops while a pointer rests on the notice, so a slow reader is not raced; it runs on when the pointer leaves
  const pause = useCallback(() => {
    const held = pending.current
    if (held !== null && held.timer !== null) {
      clearTimeout(held.timer)
      held.timer = null
      held.remaining = Math.max(0, held.endsAt - Date.now())
    }
  }, [])
  const resume = useCallback(() => {
    const held = pending.current
    if (held !== null && held.timer === null) {
      start(Math.max(held.remaining, 1000))
    }
  }, [start])

  // leaving the screen sends what is held; so does the page being hidden (closing the tab or the browser on a phone)
  useEffect(() => {
    const hide = () => flush()
    window.addEventListener('pagehide', hide)
    return () => {
      window.removeEventListener('pagehide', hide)
      flush()
    }
  }, [flush])

  const hides = useCallback((key) => hidden.has(key), [hidden])

  return { remove, hides, flush, notice: { shown, undo, pause, resume, pending, box } }
}

/**
 * The notice itself (design-system.md §7 and §26; Decision 131): a compact toast pill, dark in every look, at the foot of the screen above the
 * safe area: the trash, one line of words, and Undo as a round icon button (`Undo2`, named "Undo" for assistive technology) with a ring
 * around it that empties over the five seconds, so the time left is seen without a number. The time stops while a pointer rests on the
 * notice, and so does the ring. Its words are announced politely; the live region is always there, so the first deletion is read out too.
 * When the pressed control went with its row, focus moves to Undo, so a keyboard user is one key from bringing it back; when the notice
 * closes with focus inside it, focus moves to `useUndo`'s `returnFocus()`.
 */
export function UndoNotice({ undo }) {
  const { shown, undo: restore, pause, resume, pending, box } = undo.notice
  const button = useRef(null)
  const [paused, setPaused] = useState(false)

  useEffect(() => {
    if (shown === null) {
      return undefined
    }
    setPaused(false)
    const hadFocus = pending.current?.hadFocus
    // after the row has gone from the page: focus that went with it is on the body now
    const frame = requestAnimationFrame(() => {
      const lost = document.activeElement === null || document.activeElement === document.body
      if (lost && hadFocus && !hadFocus.isConnected) {
        button.current?.focus()
      }
    })
    return () => cancelAnimationFrame(frame)
  }, [shown, pending])

  return (
    <div
      role="status"
      aria-live="polite"
      className="pointer-events-none fixed inset-x-0 bottom-(--shell-bottom) z-40 mb-4 flex justify-center px-4 lg:pb-[env(safe-area-inset-bottom)]"
    >
      {shown !== null && (
        <div
          key={shown.serial}
          ref={box}
          onPointerEnter={() => {
            setPaused(true)
            pause()
          }}
          onPointerLeave={() => {
            setPaused(false)
            resume()
          }}
          className={
            `${paused ? 'undo-paused ' : ''}pointer-events-auto flex min-h-14 max-w-content items-center gap-3 glass glass-toast rounded-bubble bg-toast py-1 pr-1 pl-4 text-on-toast shadow-float ` +
            'transition-opacity duration-(--duration-fast) ease-standard starting:opacity-0'
          }
        >
          <Trash2 aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-toast-action" />
          <span className="min-w-0 font-semibold wrap-anywhere">{shown.words}</span>
          <button
            ref={button}
            type="button"
            aria-label={UNDO}
            title={UNDO}
            onClick={restore}
            className="relative flex size-11 shrink-0 items-center justify-center rounded-full text-toast-action transition-colors duration-(--duration-fast) ease-standard active:duration-0"
          >
            <svg aria-hidden="true" viewBox="0 0 44 44" className="absolute inset-0 size-11 -rotate-90">
              <circle cx="22" cy="22" r="18" fill="none" strokeWidth="2.5" className="stroke-toast-ring" />
              <circle cx="22" cy="22" r="18" fill="none" strokeWidth="2.5" strokeLinecap="round" className="undo-time stroke-toast-action" />
            </svg>
            <Undo2 aria-hidden="true" strokeWidth={1.9} className="relative size-5" />
          </button>
        </div>
      )}
    </div>
  )
}
