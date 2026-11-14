import { useId, useRef } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'

import { IconButton } from './controls.jsx'
import { useModal } from './modal.js'

/**
 * A drawer (design-system.md §5, §7 and §17; T-02, T-29): a panel that slides over the screen from the leading edge, for what sits beside
 * the content on a wide screen and has no room on a phone (the conversations' history). It is modal, as the sheet is (`useModal`): focus
 * moves in, stays in, Escape and the Close button and the scrim close it, and focus returns to what opened it. 280 px wide (the history
 * column's width, §5), never more than 85 % of the screen, the full height with the top and bottom safe areas inside it; `page`, with
 * the float shadow; it slides in over `duration-standard` and does not move under reduced motion. From 1024 px the shell shows the same
 * content as a column instead, so a drawer opens only on a compact screen (the shell layer decides).
 */
export function Drawer({ title, headingId = null, onClose, initialFocus = null, returnFocus = null, children }) {
  const panel = useRef(null)
  const heading = useRef(null)
  const ownId = useId()
  // a screen may name the heading, so that focus can return to it when what opened the drawer's sheet is gone (design-system.md §18)
  const titleId = headingId ?? ownId
  const onKeyDown = useModal({ panel, fallback: heading, initialFocus, returnFocus, onClose })

  return createPortal(
    <div className="fixed inset-0 z-50 flex" onKeyDown={onKeyDown}>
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
          'relative flex h-full w-[17.5rem] max-w-[85vw] flex-col bg-page pt-[env(safe-area-inset-top)] ' +
          'pb-[env(safe-area-inset-bottom)] pl-[env(safe-area-inset-left)] shadow-float transition-[translate] ' +
          'duration-(--duration-standard) ease-standard starting:-translate-x-full'
        }
      >
        <header className="glass flex min-h-11 items-center gap-2 border-b border-separator py-1 pr-2 pl-4">
          <h2 ref={heading} id={titleId} tabIndex={-1} className="grow text-headline font-semibold">
            {title}
          </h2>
          <IconButton label="Close" icon={X} onClick={onClose} />
        </header>
        <div className="grow overflow-y-auto overscroll-contain">{children}</div>
      </section>
    </div>,
    document.body,
  )
}
