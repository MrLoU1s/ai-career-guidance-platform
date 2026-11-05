import { forwardRef } from 'react'

// The contract's controls (design-system.md §7, Decision 115), first used by the assistant's turn (8C.3) and grown into the full set of
// primitives at 8C.4's primitives layer. Every value is a token; every control is at least 44 px; a press shows at once and only its
// release is eased; a busy control keeps its width and refuses a second press.

const base =
  'inline-flex min-h-11 items-center justify-center gap-2 rounded-control px-4 text-body font-semibold ' +
  'transition-colors duration-(--duration-fast) ease-standard active:duration-0 ' +
  'disabled:cursor-not-allowed disabled:opacity-40'

const KINDS = {
  // the view's one filled action
  primary: 'bg-action text-on-action active:bg-action-pressed',
  // a quieter action: grouped fill, action label (5.1:1 on grouped); inside a grouped surface (a card) it takes the page's fill instead, so
  // it keeps its shape wherever it sits (since 8C.4's tokens layer, which moved every older screen's buttons onto this one)
  secondary: 'bg-grouped text-action active:bg-fill in-[.bg-grouped]:bg-page',
  // a secondary action on a grouped surface (a card): page fill, action label (5.6:1)
  'secondary-on-grouped': 'bg-page text-action active:bg-fill',
  // words only
  plain: 'bg-transparent text-action active:bg-fill',
  // a destructive action's label (4.9:1 on grouped); pressed, the red fill with a white label (5.4:1), because red on the pressed grey is
  // 4.4:1 and red never sits on fill (design-system.md §2.3, rule 1). The filled confirming button of a sheet comes with the primitives layer
  destructive: 'bg-grouped text-danger active:bg-danger active:text-on-action in-[.bg-grouped]:bg-page',
}

export function buttonClass(kind = 'secondary', extra = '') {
  return `${base} ${KINDS[kind] ?? KINDS.secondary} ${extra}`.trim()
}

export const Button = forwardRef(function Button({ kind = 'secondary', busy = false, className = '', children, ...props }, ref) {
  return (
    <button
      ref={ref}
      type="button"
      aria-busy={busy || undefined}
      {...props}
      disabled={props.disabled || busy}
      className={buttonClass(kind, className)}
    >
      {busy && <Spinner />}
      {children}
    </button>
  )
})

/**
 * An icon-only button (design-system.md §6.1): an action everyone reads from its icon, in a bar or repeated on many items. It always has
 * a spoken name, and the same name as its `title` so a pointer shows it. 44 px, a round pressed fill, the icon in text-secondary unless
 * it is `selected`, when it takes the action colour.
 */
export const IconButton = forwardRef(function IconButton(
  { label, icon: Icon, selected = false, filled = false, className = '', ...props },
  ref,
) {
  return (
    <button
      ref={ref}
      type="button"
      aria-label={label}
      title={label}
      {...props}
      className={
        'inline-flex size-11 shrink-0 items-center justify-center rounded-full transition-colors duration-(--duration-fast) ' +
        'ease-standard active:bg-fill active:duration-0 disabled:cursor-not-allowed disabled:opacity-40 ' +
        `${selected ? 'text-action' : 'text-text-secondary'} ${className}`
      }
    >
      <Icon aria-hidden="true" strokeWidth={1.75} fill={filled ? 'currentColor' : 'none'} className="size-[1.25em]" />
    </button>
  )
})

/** A small turning ring beside words that say what is happening; it never stands alone (the banned list, item 12). */
export function Spinner() {
  return (
    <span
      aria-hidden="true"
      className="inline-block size-[1em] shrink-0 rounded-full border-2 border-fill border-t-text-secondary"
      style={{ animation: 'spin-turn 0.8s linear infinite' }}
    />
  )
}
