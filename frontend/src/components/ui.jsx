import { CircleAlert, Compass } from 'lucide-react'
import { Link } from 'react-router'

// Shared pieces, styled only with the design tokens in index.css.

/** Shown beside a module whose sprint has not landed (Decision 53, D1; Decision 52(a), (b)). */
export const NOT_AVAILABLE_YET = 'Not available yet'

/** The page around every signed-out screen: the brand line, then the screen's own card. */
export function PublicPage({ children, wide = false }) {
  return (
    <main className="flex min-h-screen flex-col items-center px-4 py-16">
      <div className={`flex w-full flex-col gap-8 ${wide ? 'max-w-xl' : 'max-w-md'}`}>
        <Brand />
        {children}
      </div>
    </main>
  )
}

/** The card the signed-out forms sit in. */
export const cardClass = 'flex flex-col gap-6 rounded-2xl border border-border-tint bg-surface p-8 shadow-soft'

/** A link that reads as text: ink and underlined, never teal text (teal is 3.7:1 on white). */
export function TextLink({ to, children, ...rest }) {
  return (
    <Link
      to={to}
      {...rest}
      className="rounded font-semibold text-ink underline underline-offset-4 transition duration-150 hover:bg-muted-bg"
    >
      {children}
    </Link>
  )
}

/** Brand line (Figures 4.9, 4.10, 4.11, 4.15). */
export function Brand() {
  return (
    <span className="flex items-center gap-2 font-heading text-xl font-semibold text-ink">
      <Compass aria-hidden="true" className="size-6 text-primary" />
      Career Guidance Platform
    </span>
  )
}

/**
 * The screen's one amber call to action (Decision 18), as a style so that a link can wear it too. Its label is large
 * and bold on purpose: white on amber is 3.2:1, which WCAG accepts for large bold text only.
 */
export const primaryActionClass =
  'rounded-lg bg-accent px-6 py-2 font-heading text-xl font-semibold text-on-accent shadow-soft transition duration-200 hover:brightness-95 disabled:cursor-not-allowed disabled:opacity-60'

export function PrimaryButton({ children, className = '', ...props }) {
  return (
    <button className={`${primaryActionClass} ${className}`} {...props}>
      {children}
    </button>
  )
}

/** A fixed error area (the Figure 4.9 interpretation: a stable home, not a transient notice). */
export function ErrorMessage({ children }) {
  if (!children) {
    return null
  }
  return (
    <div
      role="alert"
      className="flex items-start gap-2 rounded-lg border border-destructive bg-surface px-4 py-2 text-destructive"
    >
      <CircleAlert aria-hidden="true" className="mt-1 size-4 shrink-0" />
      <span>{children}</span>
    </div>
  )
}

/** A neutral notice, announced politely (for example "Your session has ended. Sign in again."). */
export function Notice({ children }) {
  if (!children) {
    return null
  }
  return (
    <p role="status" className="rounded-lg bg-muted-bg px-4 py-2 text-ink">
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
    <p id={id} className="flex items-center gap-2 text-destructive">
      <CircleAlert aria-hidden="true" className="size-4 shrink-0" />
      {children}
    </p>
  )
}

/** Inputs have a teal edge: 3.7:1 against white, above the 3:1 WCAG asks of a control's boundary. */
export const inputClass =
  'w-full rounded-lg border border-primary bg-surface px-4 py-2 text-ink transition duration-150 aria-[invalid=true]:border-destructive'

/** A quiet action beside a row or a form (teal edge, ink label): never amber, which is the screen's one main action. */
export const secondaryButtonClass =
  'rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60'

/** A deletion: the destructive red on white is 4.8:1, so the label is ordinary text. Permanent actions are never amber. */
export const destructiveButtonClass =
  'rounded-lg border border-destructive px-4 py-2 font-semibold text-destructive transition duration-200 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60'
