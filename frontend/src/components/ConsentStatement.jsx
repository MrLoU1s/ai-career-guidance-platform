import { useId, useState } from 'react'
import { Ban, ChevronDown, Globe, Server, Trash2 } from 'lucide-react'

import {
  CONSENT_INTRO,
  CONSENT_SECTIONS,
  CONSENT_SUMMARY_NOTE,
  CONSENT_SUMMARY_POINTS,
  CONSENT_SUMMARY_TITLE,
  CONSENT_TITLE,
  partsOf,
} from '../consent.js'

export const OPEN_ALL = 'Open all'
export const CLOSE_ALL = 'Close all'

const ICONS = { server: Server, globe: Globe, ban: Ban, trash: Trash2 }

/** A heading is drawn without the full stop it ends with in the statement's text: it is a name here, and its words are not changed. */
export const headingOf = (section) => section.heading.replace(/\.$/, '')

/**
 * The consent statement, laid out as Muiyuro's review page draws it (Decision 140; design-system.md §28). Two layers, so that a reader can
 * stop at any depth and still have understood something true: a card of four points, each with an icon, a title and one sentence; then the
 * full statement as a list of headings, each with one plain line saying what its section says and opening, on a press, to its whole text in
 * parts under small labels. Every heading starts closed, so that all nine lines can be read at once (the first section alone is 400 words, which the review page shortens and the app cannot); "Open all" opens every one for a student who wants it as a single page. The words
 * of the statement are not changed by any of this. `surface` is the colour of the cards: `grouped` on a page, `page` inside a card.
 */
export function ConsentStatement({
  id = 'consent-statement',
  titleId = 'consent-title',
  title = CONSENT_TITLE,
  sections = CONSENT_SECTIONS,
  surface = 'grouped',
}) {
  const base = useId()
  const [open, setOpen] = useState(() => new Set())
  const all = open.size === sections.length
  const card = surface === 'page' ? 'bg-page' : 'bg-grouped'

  const toggle = (index) =>
    setOpen((current) => {
      const next = new Set(current)
      if (next.has(index)) {
        next.delete(index)
      } else {
        next.add(index)
      }
      return next
    })

  return (
    <section id={id} aria-labelledby={titleId} className="flex flex-col gap-6">
      <div className={`flex flex-col gap-4 rounded-card p-4 ${card}`}>
        <h2 className="sr-only">{CONSENT_SUMMARY_TITLE}</h2>
        <ul className="flex flex-col gap-4">
          {CONSENT_SUMMARY_POINTS.map((point) => {
            const Icon = ICONS[point.icon]
            return (
              <li key={point.title} className="flex items-start gap-3">
                <span className="flex size-9 shrink-0 items-center justify-center rounded-control bg-action-tint text-action">
                  <Icon aria-hidden="true" strokeWidth={1.75} className="size-[1.125rem]" />
                </span>
                <p className="min-w-0">
                  <span className="block font-semibold">{point.title}</span>
                  <span className="text-subhead text-text-secondary">{point.text}</span>
                </p>
              </li>
            )
          })}
        </ul>
        <p className="text-footnote text-text-secondary">{CONSENT_SUMMARY_NOTE}</p>
      </div>
      <div className="flex flex-col gap-3">
        <div className="flex flex-col gap-1 px-1">
          <div className="flex items-center justify-between gap-3">
            <h2 id={titleId} className="text-title-2">
              {title}
            </h2>
            <button
              type="button"
              onClick={() => setOpen(all ? new Set() : new Set(sections.keys()))}
              className="min-h-11 shrink-0 rounded-control px-2 font-semibold text-action active:bg-fill"
            >
              {all ? CLOSE_ALL : OPEN_ALL}
            </button>
          </div>
          <p className="text-subhead text-text-secondary">{CONSENT_INTRO}</p>
        </div>
        <div className={`flex flex-col divide-y divide-separator overflow-hidden rounded-card ${card}`}>
          {sections.map((section, index) => {
            const isOpen = open.has(index)
            const summaryId = `${base}-${index}-summary`
            return (
              <div key={section.heading}>
                <h3>
                  <button
                    type="button"
                    aria-expanded={isOpen}
                    aria-controls={`${base}-${index}`}
                    aria-describedby={section.summary ? summaryId : undefined}
                    aria-label={headingOf(section)}
                    onClick={() => toggle(index)}
                    className="flex min-h-12 w-full items-start justify-between gap-3 px-4 py-3 text-left active:bg-fill"
                  >
                    <span className="flex min-w-0 flex-col gap-1">
                      <span className="font-semibold">{headingOf(section)}</span>
                      {/* one plain line saying what the section says; the layout's own words, not a sentence of the statement */}
                      {section.summary && (
                        <span id={summaryId} className="text-subhead text-text-secondary">
                          {section.summary}
                        </span>
                      )}
                    </span>
                    <ChevronDown
                      aria-hidden="true"
                      strokeWidth={2}
                      className={`mt-1 size-[1.125em] shrink-0 text-text-secondary transition-transform duration-(--duration-fast) ease-standard ${isOpen ? 'rotate-180' : ''}`}
                    />
                  </button>
                </h3>
                {/* the statement itself, in parts under small labels, set for reading: 16 px, a line height of 1.6, about 62 characters wide */}
                <div id={`${base}-${index}`} hidden={!isOpen} className="flex max-w-statement flex-col gap-3 px-4 pb-4 text-statement">
                  {partsOf(section).map((part) => (
                    <div key={part.label ?? 'whole'} className="flex flex-col gap-1">
                      {part.label && <h4 className="text-footnote font-semibold text-action">{part.label}</h4>}
                      <p>{part.text}</p>
                    </div>
                  ))}
                </div>
              </div>
            )
          })}
        </div>
      </div>
    </section>
  )
}
