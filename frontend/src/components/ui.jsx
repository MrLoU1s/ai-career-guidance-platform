import { CircleAlert, Compass } from 'lucide-react'
import { Link } from 'react-router'

import { buttonClass } from './controls.jsx'

// Shared pieces, styled only with the contract's tokens (design-system.md §11). Since 8C.4's tokens layer the button styles here are the
// contract's own (controls.jsx), kept under their old names so that every screen moved with them; the primitives layer gives them the rest
// of their states.

/** The page around every signed-out screen: the brand line, then the screen's own card. */
export function PublicPage({ children, wide = false }) {
  return (
    <main className="flex min-h-dvh flex-col items-center px-4 py-12">
      <div className={`flex w-full flex-col gap-8 ${wide ? 'max-w-content' : 'max-w-reading'}`}>
        <Brand />
        {children}
      </div>
    </main>
  )
}

/** The card the signed-out forms sit in: a grouped surface, no edge and no shadow (design-system.md §4.3, §4.4). */
export const cardClass = 'flex flex-col gap-6 rounded-card bg-grouped p-8'

/** A link inside text: the action colour (5.6:1 on white), underlined so that it is told from the words around it by more than colour. */
export function TextLink({ to, children, ...rest }) {
  return (
    <Link
      to={to}
      {...rest}
      className="rounded-control font-semibold text-action underline underline-offset-4 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill"
    >
      {children}
    </Link>
  )
}

/** Brand line (Figures 4.9, 4.10, 4.11, 4.15). The icon takes the colour of the words beside it (design-system.md §6). */
export function Brand() {
  return (
    <span className="flex items-center gap-2 text-headline text-text">
      <Compass aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
      Career Guidance Platform
    </span>
  )
}

/** The screen's one filled action (design-system.md §7: the primary button), as a style so that a link can wear it too. */
export const primaryActionClass = buttonClass('primary')

export function PrimaryButton({ children, className = '', ...props }) {
  return (
    <button className={`${primaryActionClass} ${className}`} {...props}>
      {children}
    </button>
  )
}

/** A fixed error area (the Figure 4.9 interpretation: a stable home, not a transient notice). Red text and icon, told from help by both. */
export function ErrorMessage({ children }) {
  if (!children) {
    return null
  }
  return (
    <div role="alert" className="flex items-start gap-2 text-danger">
      <CircleAlert aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
      <span>{children}</span>
    </div>
  )
}

/**
 * A box of words set apart from what is around it (a note, a status, a callout): grouped on the page, the page's white inside a grouped
 * card, so it always shows (design-system.md §2.3, rule 5). It holds words only: a control inside it would sit on the same white.
 */
export const noteClass = 'rounded-card bg-grouped px-4 py-3 in-[.bg-grouped]:bg-page'

/** An item inside a card: a hairline above it, never a box of its own (design-system.md §2.3, rule 6; T-12). */
export const rowClass = 'flex flex-col gap-2 border-t border-separator pt-3'

/** A neutral notice, announced politely (for example "Your session has ended. Sign in again."). */
export function Notice({ children }) {
  if (!children) {
    return null
  }
  return (
    <p role="status" className={`${noteClass} text-text`}>
      {children}
    </p>
  )
}

/** A field's own message from the server, shown as sent under the labelled field (rule R2). */
export function FieldError({ id, children }) {
  if (!children) {
    return null
  }
  return (
    <p id={id} className="flex items-start gap-2 text-danger">
      <CircleAlert aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
      {children}
    </p>
  )
}

/**
 * A text field: white, its edge 3.6:1 against white (a control's boundary needs 3:1), red when in error, at least 44 px tall. It may
 * shrink below its own width beside a button, so that a row of field and button fits at 200 % text (T-27).
 */
export const inputClass =
  'min-h-11 w-full min-w-0 rounded-control border border-edge bg-page px-4 py-2 text-text transition-colors duration-(--duration-fast) ' +
  'ease-standard aria-[invalid=true]:border-danger'

/** A quiet action beside a row or a form (design-system.md §7: the secondary button). Never the screen's one main action. */
export const secondaryButtonClass = buttonClass('secondary')

/** A deletion: the red label (design-system.md §7: the destructive button). A permanent action is never the filled one. */
export const destructiveButtonClass = buttonClass('destructive')
