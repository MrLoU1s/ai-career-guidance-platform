import { useId } from 'react'

import { Disclosure } from './Disclosure.jsx'

export const HOW_THIS_WORKS = 'How this works'

/**
 * The long explanation a screen used to open with (T-15, W-07; design-system.md §20; `offering-help.md › Creating tips`: one or two
 * sentences, the rest on request): a screen says what it is in one sentence, and the rest sits behind this, closed. Nothing in it is cut:
 * it is what the screen said before, word for word. The summary row is the control, so it is not a heading of the screen's outline.
 */
export function HowThisWorks({ children }) {
  return (
    <Disclosure titleId={useId()} title={HOW_THIS_WORKS} level="p" titleClass="text-headline">
      {children}
    </Disclosure>
  )
}
