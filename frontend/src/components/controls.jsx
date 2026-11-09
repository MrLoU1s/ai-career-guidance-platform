import { forwardRef, useCallback, useLayoutEffect, useRef, useState } from 'react'
import { Check, ChevronDown, X } from 'lucide-react'
import { Link } from 'react-router'

// The contract's primitives (design-system.md §7, Decision 115), first used by the assistant's turn (8C.3) and completed at 8C.4's
// primitives layer (design-system.md §16): every one in default, pressed, focus-visible, disabled, busy and error where they apply. Every
// value is a token; every control is at least 44 px or sits in a 44 px row that presses it; a press shows at once and only its release
// is eased; a busy control keeps its width and refuses a second press (T-25). Focus is the page's one ring (index.css), never restyled.

const base =
  'inline-flex min-h-11 items-center justify-center gap-2 rounded-control px-4 py-2 text-body font-semibold ' +
  'transition-colors duration-(--duration-fast) ease-standard active:duration-0 ' +
  'disabled:cursor-not-allowed disabled:opacity-40 aria-busy:cursor-progress'

const KINDS = {
  // the view's one filled action
  primary: 'bg-action text-on-action active:bg-action-pressed',
  // a quieter action: grouped fill, action label (5.1:1 on grouped); inside a grouped surface (a card) it takes the page's fill instead, so
  // it keeps its shape wherever it sits (design-system.md §2.3, rule 5)
  secondary: 'bg-grouped text-action active:bg-fill in-[.bg-grouped]:bg-page',
  // a secondary action on a grouped surface (a card): page fill, action label (5.6:1)
  'secondary-on-grouped': 'bg-page text-action active:bg-fill',
  // words only
  plain: 'bg-transparent text-action active:bg-fill',
  // a deletion, quiet (Decision 131; design-system.md §26): the label in clay on the same fill as a secondary button, so it is clear and
  // not alarming; pressed, the clay fill with its own label, as red was filled before. Red is for errors only now.
  destructive: 'bg-grouped text-clay active:bg-clay active:text-on-clay in-[.bg-grouped]:bg-page',
  // the confirming button of a sheet that destroys something: clay on the grouped fill, the same weight as Cancel beside it, so neither
  // shouts and the safe choice is as easy to press as the other (Decision 131, option B "quiet"; §26); pressed, the clay fill
  'destructive-confirm': 'bg-grouped text-clay active:bg-clay active:text-on-clay',
}

export function buttonClass(kind = 'secondary', extra = '') {
  return `${base} ${KINDS[kind] ?? KINDS.secondary} ${extra}`.trim()
}

/** One ref from two: the forwarded one and the button's own (to measure its width). */
function useBothRefs(forwarded) {
  const own = useRef(null)
  const set = useCallback(
    (node) => {
      own.current = node
      if (typeof forwarded === 'function') {
        forwarded(node)
      } else if (forwarded) {
        forwarded.current = node
      }
    },
    [forwarded],
  )
  return [own, set]
}

/**
 * The button (design-system.md §7). `busy` holds it busy while the screen's own request runs (a form's submit); and when `onClick`
 * returns a promise the button holds itself busy from the press until the promise settles, so a double tap cannot act twice (T-25,
 * IX-05). While busy it shows a small spinner beside its words, keeps at least the width it had before the press (the label and what is
 * beside it do not jump), says so to assistive technology (`aria-busy`) and refuses a second press. It is not faded: only a disabled
 * control is (§14).
 */
export const Button = forwardRef(function Button(
  { kind = 'secondary', busy = false, type = 'button', className = '', children, onClick, disabled, style, ...props },
  ref,
) {
  const [own, setRef] = useBothRefs(ref)
  const [pending, setPending] = useState(false)
  const width = useRef(null)
  const isBusy = busy || pending

  // the width before the press, measured whenever the button is not busy, so the busy state can hold it
  useLayoutEffect(() => {
    if (!isBusy && own.current) {
      width.current = own.current.offsetWidth || null
    }
  })

  function press(event) {
    if (isBusy) {
      event.preventDefault()
      return
    }
    const result = onClick?.(event)
    if (result && typeof result.then === 'function') {
      setPending(true)
      // the screen reports any failure itself; the button only stops being busy
      Promise.resolve(result)
        .catch(() => {})
        .finally(() => setPending(false))
    }
  }

  return (
    <button
      ref={setRef}
      type={type}
      aria-busy={isBusy || undefined}
      aria-disabled={isBusy || undefined}
      disabled={disabled}
      onClick={press}
      style={isBusy && width.current ? { ...style, minWidth: width.current } : style}
      {...props}
      className={buttonClass(kind, className)}
    >
      {isBusy && <Spinner />}
      {children}
    </button>
  )
})

/**
 * An icon-only button (design-system.md §6.1): an action everyone reads from its icon, in a bar or repeated on many items. It always has
 * a spoken name, and the same name as its `title` so a pointer shows it. 44 px, a round pressed fill, the icon in text-secondary unless
 * it is `selected`, when it takes the action colour; `destructive` gives it the clay of a deletion (Decision 131).
 */
export function iconButtonClass({ selected = false, destructive = false, className = '' } = {}) {
  const tone = destructive ? 'text-clay active:bg-clay active:text-on-clay hover:bg-fill' : selected ? 'text-action active:bg-fill' : 'text-text-secondary active:bg-fill'
  return (
    'inline-flex size-11 shrink-0 items-center justify-center rounded-full transition-colors duration-(--duration-fast) ' +
    `ease-standard active:duration-0 disabled:cursor-not-allowed disabled:opacity-40 ${tone} ${className}`
  )
}

export const IconButton = forwardRef(function IconButton(
  { label, icon: Icon, selected = false, filled = false, destructive = false, className = '', ...props },
  ref,
) {
  return (
    <button
      ref={ref}
      type="button"
      aria-label={label}
      title={label}
      {...props}
      className={iconButtonClass({ selected, destructive, className })}
    >
      <Icon aria-hidden="true" strokeWidth={1.75} fill={filled ? 'currentColor' : 'none'} className="size-[1.25em]" />
    </button>
  )
})

/**
 * An icon-only link (design-system.md §6.1), drawn as the icon button: an action that goes to another place, such as a new conversation.
 * `to` is a router location; the spoken name and the `title` are `label`.
 */
export function IconLink({ label, icon: Icon, to, className = '', ...props }) {
  return (
    <Link to={to} aria-label={label} title={label} {...props} className={iconButtonClass({ className })}>
      <Icon aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
    </Link>
  )
}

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

/**
 * A text field and a text area (design-system.md §7): white, its edge 3.6:1 against white (a control's boundary needs 3:1), red when in
 * error (`aria-invalid`), at least 44 px tall, faded while a request is in flight. It may shrink below its own width beside a button, so
 * that a row of field and button fits at 200 % text (T-27).
 */
export const fieldClass =
  'min-h-11 w-full min-w-0 rounded-control border border-edge bg-page px-4 py-2 text-text transition-colors duration-(--duration-fast) ' +
  'ease-standard placeholder:text-text-secondary aria-[invalid=true]:border-danger disabled:cursor-not-allowed disabled:opacity-40'

/**
 * A choice from a short list (design-system.md §7): the native select, so a phone shows its own picker and a screen reader its own list,
 * drawn as a text field with a chevron. A long list (the 235 careers) becomes the searchable picker at the composites layer (T-14).
 */
export const Select = forwardRef(function Select({ className = '', children, ...props }, ref) {
  return (
    <span className={`relative flex w-full min-w-0 items-center ${className}`}>
      <select ref={ref} {...props} className={`${fieldClass} appearance-none pr-12`}>
        {children}
      </select>
      <ChevronDown
        aria-hidden="true"
        strokeWidth={1.75}
        className="pointer-events-none absolute right-4 size-[1.25em] text-text-secondary"
      />
    </span>
  )
})

// The box of a checkbox and the ring of a radio: page white with the control's edge; chosen, the action colour. Sized in em so they grow
// with the text at 200 % (§6). The real input keeps its place in the tab order and the page's focus ring; its row (a label of 44 px)
// is what a finger presses.
const mark =
  'peer size-[1.25em] shrink-0 cursor-pointer appearance-none border border-edge bg-page transition-colors duration-(--duration-fast) ' +
  'ease-standard checked:border-action checked:bg-action aria-[invalid=true]:border-danger disabled:cursor-not-allowed disabled:opacity-40'

/** A checkbox (design-system.md §7): a box with the control's edge, filled with the action colour and a white tick when chosen. */
export const Checkbox = forwardRef(function Checkbox({ className = '', ...props }, ref) {
  return (
    <span className={`relative inline-flex shrink-0 items-center justify-center ${className}`}>
      <input ref={ref} type="checkbox" {...props} className={`${mark} rounded-control`} />
      <Check
        aria-hidden="true"
        strokeWidth={2.5}
        className="pointer-events-none invisible absolute size-[1em] text-on-action peer-checked:visible"
      />
    </span>
  )
})

/** A radio (design-system.md §7): a ring with the control's edge; chosen, the action colour with a white centre. */
export const Radio = forwardRef(function Radio({ className = '', ...props }, ref) {
  return (
    <span className={`relative inline-flex shrink-0 items-center justify-center ${className}`}>
      <input ref={ref} type="radio" {...props} className={`${mark} rounded-full`} />
      <span aria-hidden="true" className="pointer-events-none invisible absolute size-[0.5em] rounded-full bg-page peer-checked:visible" />
    </span>
  )
})

/** The row a checkbox or radio sits in: the whole row presses it, at least 44 px tall, its words beside the mark and wrapping. */
export const choiceRowClass = 'flex min-h-11 min-w-0 cursor-pointer items-center gap-3 wrap-anywhere'

/**
 * A switch for a setting that is on or off (design-system.md §7; T-18, K-15): off, the control's edge as its track; on, the action
 * colour; a white knob that slides. Its words are its name; the whole row, at least 44 px, presses it.
 */
export function Switch({ checked, onChange, children, disabled = false, id, className = '', ...props }) {
  return (
    <button
      type="button"
      role="switch"
      id={id}
      aria-checked={checked}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      {...props}
      className={`flex min-h-11 items-center justify-between gap-4 text-left disabled:cursor-not-allowed disabled:opacity-40 ${className}`}
    >
      <span className="min-w-0">{children}</span>
      <span
        aria-hidden="true"
        className={
          'inline-flex h-[1.75em] w-[3em] shrink-0 items-center rounded-full border-2 border-transparent transition-colors ' +
          `duration-(--duration-fast) ease-standard ${checked ? 'bg-action' : 'bg-edge'}`
        }
      >
        <span
          className={
            'size-[calc(1.75em-4px)] rounded-full bg-page transition-transform duration-(--duration-fast) ease-standard ' +
            (checked ? 'translate-x-[1.25em]' : 'translate-x-0')
          }
        />
      </span>
    </button>
  )
}

// The two chips (design-system.md §7; T-18): one look, two kinds. Both are grouped on the page and white inside a grouped card (§2.3,
// rule 5), in subhead, wrapping inside themselves rather than widening the row (T-27).
const chipShape = 'inline-flex max-w-full items-center rounded-full bg-grouped text-subhead wrap-anywhere in-[.bg-grouped]:bg-page'

/**
 * An action chip: a suggestion that acts when pressed (a starter question, a next step). The action colour, 44 px tall, pressed in fill.
 */
export function ActionChip({ className = '', children, ...props }) {
  return (
    <button
      type="button"
      {...props}
      className={
        `${chipShape} min-h-11 gap-2 px-4 py-2 text-left text-action transition-colors duration-(--duration-fast) ease-standard ` +
        `active:bg-fill active:duration-0 disabled:cursor-not-allowed disabled:opacity-40 ${className}`
      }
    >
      {children}
    </button>
  )
}

/**
 * A label chip: a tag that names something (a skill, an entry) and is not pressable, in text-secondary. With `onRemove` it ends in a
 * 44 px remove button (an X, design-system.md §6.1) named by `removeLabel`; with `error` its edge is red. `as` lets it be an `li` in a
 * list or a `span` inside a button.
 */
export function LabelChip({ as: Tag = 'span', onRemove, removeLabel, error = false, className = '', children, ...props }) {
  return (
    <Tag
      {...props}
      className={
        `${chipShape} text-text-secondary ${onRemove ? 'min-h-11 gap-1 pl-4' : 'px-3 py-1'} ` +
        `${error ? 'border border-danger' : ''} ${className}`
      }
    >
      <span className="min-w-0">{children}</span>
      {onRemove && <IconButton label={removeLabel} icon={X} onClick={onRemove} />}
    </Tag>
  )
}
