import { useId, useState } from 'react'
import { Check, ChevronDown } from 'lucide-react'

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

/**
 * The consent statement itself, shown above the checkbox at registration and again to an account that agreed to an older one (design-system.md
 * §26; Decision 131). Its words are the statement's, unchanged, so the version stays what it was. What changed is how it is dressed: a short
 * summary first, labelled as not the statement; then nine headings, each opening to its whole text, the first open and "Open all" for a
 * student who wants it as one page; and no card inside the card, so the statement stands in the layout beside it.
 */
export function ConsentStatement({ id = 'consent-statement', titleId = 'consent-title', title = CONSENT_TITLE, sections = CONSENT_SECTIONS }) {
  const base = useId()
  const [open, setOpen] = useState(() => new Set([0]))
  const all = open.size === sections.length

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
    <section id={id} aria-labelledby={titleId} className="flex flex-col gap-4">
      <div className="flex flex-col gap-3 rounded-card bg-page p-4">
        <h2 className="text-headline">{CONSENT_SUMMARY_TITLE}</h2>
        <ul className="flex flex-col gap-3">
          {CONSENT_SUMMARY_POINTS.map((point) => (
            <li key={point} className="flex items-start gap-3 text-subhead">
              <Check aria-hidden="true" strokeWidth={2.2} className="mt-1 size-[1.125em] shrink-0 text-action" />
              {point}
            </li>
          ))}
        </ul>
        <p className="text-footnote text-text-secondary">{CONSENT_SUMMARY_NOTE}</p>
      </div>
      <div className="flex flex-col">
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
        <p className="pb-2">{CONSENT_INTRO}</p>
        {sections.map((section, index) => {
          const isOpen = open.has(index)
          return (
            <div key={section.heading} className="border-t border-separator">
              <h3>
                <button
                  type="button"
                  aria-expanded={isOpen}
                  aria-controls={`${base}-${index}`}
                  onClick={() => toggle(index)}
                  className="flex min-h-12 w-full items-center justify-between gap-3 rounded-control text-left font-semibold active:bg-fill"
                >
                  <span>{section.heading}</span>
                  <ChevronDown
                    aria-hidden="true"
                    strokeWidth={2}
                    className={`size-[1.125em] shrink-0 text-text-secondary transition-transform duration-(--duration-fast) ease-standard ${isOpen ? 'rotate-180' : ''}`}
                  />
                </button>
              </h3>
              {/* one plain line under the heading, for a section that has one (they ship with consent version 10; none has one yet) */}
              {section.summary && <p className="max-w-statement pb-2 text-subhead text-text-secondary">{section.summary}</p>}
              {/* the statement itself, in parts under small labels, set for reading: 16 px, a line height of 1.6, about 62 characters wide */}
              <div id={`${base}-${index}`} hidden={!isOpen} className="flex max-w-statement flex-col gap-3 pb-3 text-statement">
                {partsOf(section).map((part) => (
                  <div key={part.label ?? 'whole'} className="flex flex-col gap-1">
                    {part.label && <h4 className="text-footnote font-semibold text-text-secondary">{part.label}</h4>}
                    <p>{part.text}</p>
                  </div>
                ))}
              </div>
            </div>
          )
        })}
      </div>
    </section>
  )
}
