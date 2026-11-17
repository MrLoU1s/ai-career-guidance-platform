import { useId } from 'react'
import { ChevronRight, Search, X } from 'lucide-react'
import { Link } from 'react-router'

import { useAdminPage } from './adminPage.js'
import { fieldClass } from './controls.jsx'

// The parts every administrator screen is made of (the redesign of Decision 154's console; design-system.md §2, §7 and §19). Nothing here
// adds a colour or a shape the student's app does not already have: two surfaces (page and grouped), rows with a hairline above them, the
// action colour only on what can be pressed, and state said in words with an icon, never in a colour alone (§2.2: "No green, no yellow,
// no status colours"). Charts are drawn in the text and edge colours for the same reason.

/** A screen's title and its one line of purpose. On a phone the bar above already names the screen, so the heading is for assistive technology. */
export function PageIntro({ title, lead = null, children = null }) {
  const { root } = useAdminPage()
  return (
    <header className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-2">
        <div className="flex min-w-0 flex-col gap-1">
          <h1 className={`text-title-1 focus:outline-none ${root ? 'max-lg:sr-only' : 'sr-only'}`}>{title}</h1>
          {lead && <p className="max-w-reading text-subhead text-text-secondary">{lead}</p>}
        </div>
        {children}
      </div>
    </header>
  )
}

/** A group of related content on the grouped surface: a heading, an optional line under it, then what it holds. */
export function Panel({ title, lead = null, action = null, className = '', children, ...props }) {
  const id = useId()
  return (
    <section aria-labelledby={id} className={`flex flex-col gap-4 rounded-card bg-grouped p-4 md:p-6 ${className}`} {...props}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex min-w-0 flex-col gap-1">
          <h2 id={id} className="text-title-3">
            {title}
          </h2>
          {lead && <p className="text-subhead text-text-secondary">{lead}</p>}
        </div>
        {action}
      </div>
      {children}
    </section>
  )
}

/** A short word with a small icon: a state, said in words, in the quiet fill (an error's own text may be `danger`). */
export function StatusChip({ icon: Icon, children, danger = false }) {
  return (
    <span
      className={`inline-flex min-h-6 max-w-full items-center gap-2 rounded-full px-3 py-1 text-footnote font-semibold ${
        danger ? 'border border-danger text-danger' : 'bg-fill text-text-secondary'
      }`}
    >
      {Icon && <Icon aria-hidden="true" strokeWidth={2} className="size-3.5 shrink-0" />}
      <span className="min-w-0 truncate">{children}</span>
    </span>
  )
}

/** A person's initials in a circle: the first two letters of the part of their address before the @, so a list scans by face. */
export function Initials({ address, className = '' }) {
  const letters = (address ?? '').split('@')[0].replace(/[^a-z0-9]/gi, '').slice(0, 2).toUpperCase() || '?'
  return (
    <span
      aria-hidden="true"
      className={`inline-flex size-10 shrink-0 items-center justify-center rounded-full bg-fill text-subhead font-bold text-text-secondary ${className}`}
    >
      {letters}
    </span>
  )
}

/** How full something is: a bar and, for assistive technology, a meter with its numbers. The words beside it say the same in text. */
export function Meter({ value, max, label, className = '' }) {
  const share = max > 0 ? Math.min(1, Math.max(0, value / max)) : 0
  return (
    <span
      role="meter"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={max}
      aria-valuenow={Math.min(value, max)}
      className={`block h-2 overflow-hidden rounded-full bg-fill ${className}`}
    >
      <span className="block h-full rounded-full bg-text-secondary" style={{ width: `${Math.max(share > 0 ? 3 : 0, Math.round(share * 100))}%` }} />
    </span>
  )
}

/** A figure with its label, in a tile on the page colour inside a grouped panel (two surfaces, alternating). It is a link when given `to`. */
export function Tile({ label, value, of = null, note = null, meter = null, to = null, tone = 'page', children = null }) {
  const body = (
    <>
      <span className="flex items-center justify-between gap-2 text-subhead text-text-secondary">
        {label}
        {to && <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0" />}
      </span>
      <span className="flex flex-wrap items-baseline gap-x-2">
        <span className="text-title-1 tabular-nums">{value}</span>
        {of && <span className="text-subhead text-text-secondary">{of}</span>}
      </span>
      {meter}
      {note && <span className="text-footnote text-text-secondary">{note}</span>}
      {children}
    </>
  )
  const base = `flex min-w-0 flex-col gap-2 rounded-card p-4 ${tone === 'grouped' ? 'bg-grouped' : 'bg-page'}`
  return to ? (
    <Link to={to} className={`${base} transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0`}>
      {body}
    </Link>
  ) : (
    <div className={base}>{body}</div>
  )
}

/**
 * Bars, one per day, drawn in the text colours: the last bar (today) in `text`, the others in `edge`, a dashed line where a limit is. The
 * numbers it shows are also a table for assistive technology, and its heading says what it shows (charting-data.md: "provide accessibility
 * labels that describe chart values").
 *
 * @param data `[{ label, value, display }]` oldest first
 */
export function Bars({ data, max, limit = null, caption, className = '' }) {
  const top = Math.max(max, ...data.map((day) => day.value), 1)
  const width = 100 / data.length
  return (
    <figure className={`flex flex-col gap-2 ${className}`}>
      <svg viewBox="0 0 100 40" preserveAspectRatio="none" role="img" aria-label={caption} className="h-24 w-full overflow-visible">
        {limit !== null && (
          <line x1="0" x2="100" y1={40 - (limit / top) * 36} y2={40 - (limit / top) * 36} stroke="var(--color-edge)" strokeDasharray="2 2" strokeWidth="0.6" vectorEffect="non-scaling-stroke" />
        )}
        {data.map((day, index) => {
          const height = day.value > 0 ? Math.max(1.5, (day.value / top) * 36) : 0.8
          return (
            <rect
              key={day.label}
              x={index * width + width * 0.18}
              y={40 - height}
              width={width * 0.64}
              height={height}
              rx="1"
              fill={index === data.length - 1 ? 'var(--color-text)' : 'var(--color-edge)'}
            />
          )
        })}
      </svg>
      <div aria-hidden="true" className="flex justify-between gap-1 text-footnote text-text-secondary">
        {data.map((day) => (
          <span key={day.label} className="min-w-0 flex-1 truncate text-center">
            {day.label}
          </span>
        ))}
      </div>
      <table className="sr-only">
        <caption>{caption}</caption>
        <tbody>
          {data.map((day) => (
            <tr key={day.label}>
              <th scope="row">{day.label}</th>
              <td>{day.display ?? day.value}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </figure>
  )
}

/** A search field: a field with the Search icon and a Clear button, that searches as you type (search-fields.md › Best practices). */
export function SearchField({ label, placeholder, value, onChange, id }) {
  const own = useId()
  const inputId = id ?? own
  return (
    <div className="flex min-w-0 flex-col gap-2" role="search">
      <label htmlFor={inputId} className="text-subhead font-semibold">
        {label}
      </label>
      <div className="relative flex items-center">
        <Search aria-hidden="true" strokeWidth={1.75} className="pointer-events-none absolute left-3 size-5 text-text-secondary" />
        <input
          id={inputId}
          type="search"
          autoComplete="off"
          spellCheck="false"
          placeholder={placeholder}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          className={`${fieldClass} pr-12 pl-12 [&::-webkit-search-cancel-button]:hidden`}
        />
        {value !== '' && (
          <button
            type="button"
            aria-label="Clear the search"
            onClick={() => onChange('')}
            className="absolute right-1 inline-flex size-11 items-center justify-center rounded-control text-text-secondary active:bg-fill"
          >
            <X aria-hidden="true" strokeWidth={1.75} className="size-5" />
          </button>
        )}
      </div>
    </div>
  )
}

/** A labelled control in a toolbar (a select, say), the label above it in the same voice as the search field's. */
export function Labelled({ label, htmlFor, children, className = '' }) {
  return (
    <div className={`flex min-w-0 flex-col gap-2 ${className}`}>
      <label htmlFor={htmlFor} className="text-subhead font-semibold">
        {label}
      </label>
      {children}
    </div>
  )
}

/** A list of rows on the grouped surface: a hairline between them, nothing boxed inside (§2.3 rule 6). */
export function DataList({ label, children, className = '' }) {
  return (
    <ul aria-label={label} className={`overflow-hidden rounded-card bg-grouped [&>li+li]:border-t [&>li+li]:border-separator ${className}`}>
      {children}
    </ul>
  )
}

/** "Showing 51 to 60 of 60 accounts" with Previous and Next, said in words; both stay in place and say so when there is nowhere to go. */
export function Pager({ page, pageSize, shown, matching, noun, onPage, buttonClass }) {
  const from = matching > 0 ? page * pageSize + 1 : 0
  const to = page * pageSize + shown
  return (
    <nav aria-label={`Pages of ${noun}`} className="flex flex-wrap items-center justify-between gap-3">
      <p className="text-subhead text-text-secondary">
        Showing {from} to {to} of {matching}
      </p>
      {matching > pageSize && (
        <div className="flex gap-2">
          <button type="button" disabled={page === 0} onClick={() => onPage(page - 1)} className={buttonClass}>
            Previous page
          </button>
          <button type="button" disabled={to >= matching} onClick={() => onPage(page + 1)} className={buttonClass}>
            Next page
          </button>
        </div>
      )}
    </nav>
  )
}
