import { useCallback, useId, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'

import { FALLBACK_MESSAGE, describe } from '../errors.js'
import { TrashIcon } from './AnimatedIcons.jsx'
import { Button, IconButton } from './controls.jsx'
import { useModal } from './modal.js'
import { ErrorMessage } from './ui.jsx'

/** The words of a confirming sheet's safe button (design-system.md §6.1: a confirmation is always words). Muiyuro chose "Keep it" over "Cancel" (Decision 131); a sheet whose thing is not an item says its own (`keep`). */
export const KEEP = 'Keep it'

/**
 * A sheet (design-system.md §7; `sheets.md › Best practices`): supplementary content over the screen, one at a time. On a phone it rises
 * from the bottom and stops at about six tenths of the screen, its content scrolling inside; from 1024 px it is a centred panel. It is
 * modal (`useModal`): focus moves in (to `initialFocus` when given, else the sheet's heading), stays in while it is open, Escape and the
 * Close button and the scrim close it, and focus returns to what opened it (or to `returnFocus()`). The page behind does not scroll.
 * `footer` is a row pinned under the scrolling content (a confirmation's buttons), so the actions never scroll out of reach. `tall` lets a
 * sheet that holds a form rise to about nine tenths of a phone's screen (the record's entry form, §26) instead of six.
 */
export function Sheet({ title, onClose, initialFocus = null, returnFocus = null, returnFirst = false, footer = null, tall = false, children }) {
  const panel = useRef(null)
  const heading = useRef(null)
  const titleId = useId()
  const onKeyDown = useModal({ panel, fallback: heading, initialFocus, returnFocus, returnFirst, onClose })

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-end justify-center lg:items-center" onKeyDown={onKeyDown}>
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
          `relative flex ${tall ? 'max-h-[90dvh]' : 'max-h-[60dvh]'} w-full flex-col rounded-t-card bg-page pb-[env(safe-area-inset-bottom)] shadow-float ` +
          'transition-[translate,opacity] duration-(--duration-standard) ease-standard starting:translate-y-full ' +
          'lg:max-h-[80dvh] lg:max-w-content lg:rounded-card lg:starting:translate-y-0 lg:starting:opacity-0'
        }
      >
        <header className="glass flex items-center gap-2 border-b border-separator py-1 pr-2 pl-4">
          <h2 ref={heading} id={titleId} tabIndex={-1} className="grow text-headline font-semibold">
            {title}
          </h2>
          <IconButton label="Close" icon={X} onClick={onClose} />
        </header>
        <div className="overflow-y-auto overscroll-contain px-4 py-4">{children}</div>
        {footer && <div className="border-t border-separator px-4 py-3">{footer}</div>}
      </section>
    </div>,
    document.body,
  )
}

/** The round badge that opens a confirming sheet and says, before a word is read, what kind of thing is about to happen. */
export function Badge({ icon: Icon }) {
  return (
    <span aria-hidden="true" className="flex size-12 items-center justify-center rounded-full bg-clay-tint text-clay">
      <Icon strokeWidth={1.75} className="size-6" />
    </span>
  )
}

/**
 * The sheet that asks before something whole goes for good (T-11, Decision 111(a)(6); design-system.md §17 and §26, Decision 131): a whole
 * CV, ending a practice, a conversation, everything remembered. It opens on a clay badge with the thing's icon (`icon`, the trash unless
 * it is something else that ends), names what goes (`children`), then offers two buttons of the same weight side by side: "Keep it" (or the words that fit, `keep`; `action-sheets.md › Best practices` asks for
 * a button that lets people reject an action that might destroy data, and Muiyuro preferred these words to "Cancel") and the action in
 * words (`confirm`, never "OK") in clay. Focus starts on the safe button, so Enter pressed by habit destroys nothing. Pressed, the
 * clay button is busy until `onConfirm` settles; a failure is said inside the sheet, which stays open so the student can try again or
 * cancel. On success the caller closes it (usually by navigating away or reloading what it shows).
 */
export function ConfirmSheet({ title, confirm, onConfirm, onClose, returnFocus = null, returnFirst = false, icon = TrashIcon, keep = KEEP, children }) {
  const [failure, setFailure] = useState(null)
  const cancelId = useId()
  const focusCancel = useCallback(() => document.getElementById(cancelId), [cancelId])

  async function press() {
    setFailure(null)
    try {
      await onConfirm()
    } catch (error) {
      setFailure(describe(error) ?? FALLBACK_MESSAGE)
    }
  }

  return (
    <Sheet
      title={title}
      onClose={onClose}
      initialFocus={focusCancel}
      returnFocus={returnFocus}
      returnFirst={returnFirst}
      footer={
        // the safe button first, on the left, and the same size as the clay button beside it: the safe choice is as easy to press as the other
        <div className="grid grid-cols-2 gap-2">
          <Button id={cancelId} onClick={onClose}>
            {keep}
          </Button>
          <Button kind="destructive-confirm" onClick={press}>
            {confirm}
          </Button>
        </div>
      }
    >
      <div className="flex flex-col items-start gap-3">
        <Badge icon={icon} />
        {children}
        <div aria-live="polite">
          <ErrorMessage>{failure}</ErrorMessage>
        </div>
      </div>
    </Sheet>
  )
}
