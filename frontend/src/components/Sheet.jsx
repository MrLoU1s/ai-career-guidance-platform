import { useEffect, useId, useRef } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'

import { IconButton } from './controls.jsx'

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), textarea:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])'

/**
 * A sheet (design-system.md §7; `sheets.md › Best practices`): supplementary content over the screen, one at a time. On a phone it rises
 * from the bottom and stops at about six tenths of the screen, its content scrolling inside; from 1024 px it is a centred panel. It is
 * modal: focus moves in (to `initialFocus` when given, else the sheet's heading), stays in while it is open, Escape and the Close button
 * and the scrim close it, and focus returns to what opened it. The page behind does not scroll while it is open.
 */
export function Sheet({ title, onClose, initialFocus = null, children }) {
  const panel = useRef(null)
  const heading = useRef(null)
  const titleId = useId()
  const opener = useRef(typeof document === 'undefined' ? null : document.activeElement)

  useEffect(() => {
    const target = initialFocus?.() ?? heading.current
    target?.focus()
    target?.scrollIntoView?.({ block: 'nearest' })
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const returnTo = opener.current
    return () => {
      document.body.style.overflow = overflow
      returnTo?.focus?.()
    }
  }, [initialFocus])

  function onKeyDown(event) {
    if (event.key === 'Escape') {
      event.stopPropagation()
      onClose()
      return
    }
    if (event.key !== 'Tab') {
      return
    }
    const items = [...panel.current.querySelectorAll(FOCUSABLE)]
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

  return createPortal(
    <div data-design="v2" className="fixed inset-0 z-50 flex items-end justify-center lg:items-center" onKeyDown={onKeyDown}>
      <div
        aria-hidden="true"
        onClick={onClose}
        className="absolute inset-0 bg-scrim transition-opacity duration-(--duration-standard) ease-standard starting:opacity-0"
      />
      <section
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className={
          'relative flex max-h-[60dvh] w-full flex-col rounded-t-card bg-page pb-[env(safe-area-inset-bottom)] shadow-float ' +
          'transition-[translate,opacity] duration-(--duration-standard) ease-standard starting:translate-y-full ' +
          'lg:max-h-[80dvh] lg:max-w-content lg:rounded-card lg:starting:translate-y-0 lg:starting:opacity-0'
        }
      >
        <header className="flex items-center gap-2 border-b border-separator py-1 pr-2 pl-4">
          <h2 ref={heading} id={titleId} tabIndex={-1} className="grow text-headline font-semibold">
            {title}
          </h2>
          <IconButton label="Close" icon={X} onClick={onClose} />
        </header>
        <div className="overflow-y-auto overscroll-contain px-4 py-4">{children}</div>
      </section>
    </div>,
    document.body,
  )
}
