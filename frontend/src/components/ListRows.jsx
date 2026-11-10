import { ChevronRight } from 'lucide-react'
import { Link } from 'react-router'

// The grouped list of the redesign (phases 3 to 5): a label, then rows on the grouped surface, each a 44 px-or-taller link or button with a
// small tinted icon, a title, a line under it and a value or chevron at the end. The Profile hub and Settings are made of these.

const rowClass =
  'flex min-h-(--row-h) w-full items-center gap-3 px-4 py-2 text-left transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0'

/** A named group of rows. `note` is a footnote under it. */
export function RowGroup({ label, note = null, children }) {
  return (
    <section className="flex flex-col gap-2">
      {label && <h2 className="px-1 text-subhead font-semibold text-text-secondary">{label}</h2>}
      <ul className="overflow-hidden rounded-card bg-grouped [&>li+li]:border-t [&>li+li]:border-separator">{children}</ul>
      {note && <p className="px-1 text-footnote text-text-secondary">{note}</p>}
    </section>
  )
}

function Body({ icon: Icon, leading, title, subtitle, value, chevron, tone }) {
  return (
    <>
      {Icon && (
        <span
          aria-hidden="true"
          className={`inline-flex size-8 shrink-0 items-center justify-center rounded-control ${tone === 'clay' ? 'bg-clay-tint text-clay' : 'bg-fill text-action'}`}
        >
          <Icon strokeWidth={1.75} className="size-[1.125rem]" />
        </span>
      )}
      {leading}
      <span className="flex min-w-0 grow flex-col">
        <span className={`wrap-anywhere ${tone === 'clay' ? 'text-clay' : ''}`}>{title}</span>
        {subtitle && <span className="truncate text-subhead text-text-secondary">{subtitle}</span>}
      </span>
      {value && <span className="max-w-[40%] shrink-0 truncate text-subhead text-text-secondary">{value}</span>}
      {chevron && <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />}
    </>
  )
}

/** One row: a link when given `to`, a button when given `onClick`, and, when given `control` (a switch), a plain row that holds it at its end. */
export function Row({ to, onClick, control = null, chevron = true, ...body }) {
  if (control !== null || (!to && !onClick)) {
    return (
      <li className={`${rowClass} cursor-default active:bg-transparent`}>
        <Body {...body} chevron={false} />
        {control}
      </li>
    )
  }
  return (
    <li>
      {to ? (
        <Link to={to} className={rowClass}>
          <Body {...body} chevron={chevron} />
        </Link>
      ) : (
        <button type="button" onClick={onClick} className={rowClass}>
          <Body {...body} chevron={chevron} />
        </button>
      )}
    </li>
  )
}
