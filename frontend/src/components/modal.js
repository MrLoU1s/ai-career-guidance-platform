import { useEffect, useRef } from 'react'

import { openModalEntry } from '../historyState.js'

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), textarea:not([disabled]), select:not([disabled]), ' +
  '[tabindex]:not([tabindex="-1"])'

/** What can take focus inside `root`, in order. */
export function focusables(root) {
  return root ? [...root.querySelectorAll(FOCUSABLE)] : []
}

/**
 * What every modal composite shares, the sheet and the drawer (design-system.md §7 and §17): focus moves in when it opens (to
 * `initialFocus()` when given, else to `fallback`), stays in while it is open (Tab and Shift+Tab wrap), Escape closes it, the page behind
 * does not scroll, and focus returns to what opened it when it closes (or to `returnFocus()`, when that is gone: a menu's item). Back
 * closes it before it leaves the screen (T-22): it has an entry of its own in the history (`openModalEntry`).
 *
 * @param entry false for a modal that is an address of its own, whose entry in the history is already there
 * @param returnFirst the screen's `returnFocus()` is asked first, and its answer, when it gives one, wins over the opener
 * @returns `onKeyDown`, for the modal's outermost element
 */
export function useModal({ panel, fallback, initialFocus = null, returnFocus = null, returnFirst = false, onClose, entry = true }) {
  const opener = useRef(typeof document === 'undefined' ? null : document.activeElement)
  const close = useRef(onClose)
  close.current = onClose
  const first = useRef(initialFocus)
  const back = useRef(returnFocus)
  back.current = returnFocus

  // Back closes the modal first; one closed on the page takes its history entry off again (T-22)
  // `entry` false: the modal is an address of its own (a career's detail, Decision 148), whose history entry Back already leaves
  const withEntry = useRef(entry)
  useEffect(() => (withEntry.current ? openModalEntry(() => close.current()) : undefined), [])

  // once, when the modal opens: a caller's inline `initialFocus` is a new function on every render and must not pull focus back
  useEffect(() => {
    const target = first.current?.() ?? fallback.current
    target?.focus()
    target?.scrollIntoView?.({ block: 'nearest' })
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const opened = opener.current
    return () => {
      document.body.style.overflow = overflow
      // to `returnFocus()` when the control that opened the modal is gone (a menu's item, a button whose list the sheet emptied); with
      // neither, the page keeps focus where it is
      // `returnFirst`: the screen knows the opener is about to go (a row that was just deleted, whose list the screen's owner updates a
      // render later) and names where focus goes, when it names one
      const named = returnFirst ? back.current?.() : null
      const returnTo = named?.isConnected ? named : opened?.isConnected ? opened : back.current?.()
      if (returnTo?.isConnected) {
        returnTo.focus?.()
      }
    }
  }, [fallback])

  return function onKeyDown(event) {
    if (event.key === 'Escape') {
      event.stopPropagation()
      close.current()
      return
    }
    if (event.key !== 'Tab') {
      return
    }
    const items = focusables(panel.current)
    if (items.length === 0) {
      event.preventDefault()
      return
    }
    const first = items[0]
    const last = items[items.length - 1]
    if (event.shiftKey && (document.activeElement === first || !panel.current.contains(document.activeElement))) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault()
      first.focus()
    }
  }
}
