import { useEffect, useRef } from 'react'
import { ChevronRight } from 'lucide-react'
import { Link } from 'react-router'

import { FieldDot } from '../ui.jsx'
import { FIELD_NAMES, SOURCES_LABEL, sourceCount } from '../../recommendationsText.js'

// Careers in layout C (Decision 148; design-system.md §31): the sources as tabs under the bar, and each list as one-line rows that open a
// career's detail at its own address. A row is a link, so it can be opened in a new tab, shared, and returned to with Back.

/** The id of the region the selected tab shows. */
export const SOURCE_PANEL = 'careers-source-panel'
export const tabIdOf = (key) => `careers-source-${key}`

/**
 * The sources as underlined section tabs in one sticky strip under the bar, on glass (the functional layer: §30). Four labels of different
 * lengths that may scroll sideways are tabs, not a segmented control (`segmented-controls.md › Best practices`: equal segments, few of them).
 * The selected tab is the action colour, semibold and underlined 2 px, so its state is never carried by colour alone. Arrow keys, Home and End
 * move between tabs (one tab stop for the strip). `sources` is [{ key, label, count }] where `count` is null until its list has loaded.
 */
export function SourceTabs({ sources, value, onChange }) {
  const strip = useRef(null)

  // the selected tab is always in view, also when the page chose it (a detail opened directly): the strip scrolls sideways, the page not
  useEffect(() => {
    const box = strip.current
    const tab = box?.querySelector(`#${tabIdOf(value)}`)
    if (!box || !tab) {
      return
    }
    const outer = box.getBoundingClientRect()
    const inner = tab.getBoundingClientRect()
    if (inner.left < outer.left) {
      box.scrollLeft -= outer.left - inner.left
    } else if (inner.right > outer.right) {
      box.scrollLeft += inner.right - outer.right
    }
  }, [value, sources.length])

  function move(event, index) {
    const last = sources.length - 1
    const next = { ArrowRight: index + 1, ArrowLeft: index - 1, Home: 0, End: last }[event.key]
    if (next === undefined) {
      return
    }
    event.preventDefault()
    const target = sources[(next + sources.length) % sources.length]
    onChange(target.key)
    strip.current?.querySelector(`#${tabIdOf(target.key)}`)?.focus()
  }

  return (
    <div className="careers-strip glass -mx-4 border-b border-separator px-4 md:-mx-6 md:px-6 lg:mx-0 lg:px-0">
      <div ref={strip} role="tablist" aria-label={SOURCES_LABEL} className="flex gap-6 overflow-x-auto">
        {sources.map((source, index) => {
          const selected = source.key === value
          return (
            <button
              key={source.key}
              type="button"
              role="tab"
              id={tabIdOf(source.key)}
              aria-selected={selected}
              aria-controls={SOURCE_PANEL}
              aria-label={source.count === null ? source.label : sourceCount(source.label, source.count)}
              tabIndex={selected ? 0 : -1}
              onClick={() => onChange(source.key)}
              onKeyDown={(event) => move(event, index)}
              className={
                'flex min-h-11 shrink-0 items-center gap-2 border-b-2 pt-3 pb-2 text-subhead whitespace-nowrap transition-colors ' +
                (selected ? 'border-action font-semibold text-action' : 'border-transparent text-text-secondary hover:text-text')
              }
            >
              {source.label}
              {source.count !== null && <span aria-hidden="true" className="tabular-nums">{source.count}</span>}
            </button>
          )
        })}
      </div>
    </div>
  )
}

/** The field's name under a title, in small capitals with its dot; a career with no field shows its industry instead, with no dot. */
export function FieldLabel({ field, industry = null, className = '' }) {
  const name = FIELD_NAMES[field] ?? industry
  if (!name) {
    return null
  }
  return (
    <span className={`label-caps text-text-secondary ${className}`}>
      <FieldDot field={FIELD_NAMES[field] ? field : null} />
      {name}
    </span>
  )
}

/**
 * One row (§31): the number as a large Lora numeral in the field's hue, set on the title's line, the title, the field in small capitals, the reasons line, and a
 * chevron; at least 60 px, a hairline between rows, a fill on hover and while pressed, and the action's tint while its detail is open
 * beside the list (`split-views.md › Best practices`: the selection stays highlighted). The number is hidden from assistive technology:
 * the list is ordered, so its place is read out with it.
 */
export function CareerRow({ number, title, field, industry, line, to, state, replace, current, rowKey }) {
  return (
    <Link
      to={to}
      state={state}
      replace={replace}
      data-row={rowKey}
      aria-current={current ? 'true' : undefined}
      className={
        '-mx-2 flex min-h-15 items-start gap-3 rounded-card px-2 py-3 transition-colors duration-(--duration-fast) ease-standard ' +
        'hover:bg-grouped active:bg-fill active:duration-0 aria-[current=true]:bg-action-tint'
      }
    >
      <span aria-hidden="true" data-field={field || undefined} className="career-numeral w-10 shrink-0 pt-1">
        {number}
      </span>
      <span className="flex min-w-0 grow flex-col gap-1">
        <span className="font-semibold wrap-anywhere">{title}</span>
        <FieldLabel field={field} industry={industry} />
        {line && <span className="text-subhead text-text-secondary">{line}</span>}
      </span>
      <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 self-center text-text-secondary" />
    </Link>
  )
}
