import { forwardRef, useCallback, useEffect, useId, useRef, useState } from 'react'
import { BriefcaseBusiness, Check, ChevronDown } from 'lucide-react'

import { recommend } from '../api.js'
import { fieldClass } from './controls.jsx'
import { fold } from './fold.js'
import { Sheet } from './Sheet.jsx'

/** The picker's words (they go to the wording layer's table with the rest). */
export const PICKER = {
  search: 'Search careers',
  recommended: 'Recommended for you',
  all: 'All careers',
  matches: 'Matching careers',
  finding: 'Finding your recommended careers…',
  none: (query) => `No career matches “${query}”.`,
}

/** How many of the student's recommended careers lead the list, as the Recommendations screen leads with five (T-09). */
export const RECOMMENDED_FIRST = 5

/** How long the sheet waits for the recommended careers before it shows the list without them, so it never shifts under a finger. */
export const RECOMMENDED_WAIT_MS = 3000

/**
 * The searchable career picker (T-14, C-09, P-09; Decision 111(a)(11); design-system.md §17). In place of a native list of 235 careers,
 * a field-like button that shows the chosen career and opens a sheet: a search field, then the student's recommended careers first, then
 * every career from A to Z. The recommended careers are the first five of the ranking the Recommendations screen shows (the same
 * request, made once when the sheet first opens; nothing is stored and no score is shown, FR-04's non-outputs); while they are found the
 * sheet says so in one line instead of a list, and after `RECOMMENDED_WAIT_MS`, or if they cannot be found (a profile too thin to rank),
 * it shows every career without them, so no row ever moves under a finger. Typing narrows to the careers whose title holds the words,
 * the recommended ones first. Choosing a row chooses that career, closes the sheet and returns focus to the button. With `noneLabel`,
 * a first row chooses no career (CV coaching may be coached against a job description alone).
 *
 * `rank` is the request for the ranking (the Recommendations screen's own); only the development preview passes another.
 *
 * The button takes the field's id (so a label, `useMissing` and focus reach it) and its `aria-invalid` and `aria-describedby`; its name
 * is the label's words and the chosen career's.
 */
export const CareerPicker = forwardRef(function CareerPicker(
  { id, labelId, careers, value, onChange, placeholder, noneLabel = null, disabled = false, rank = recommend, className = '', ...field },
  ref,
) {
  const [open, setOpen] = useState(false)
  const [found, ask] = useRecommended(rank)
  const chosen = careers.find((career) => career.careerId === value) ?? null
  const valueId = `${id}-value`

  return (
    <>
      <button
        ref={ref}
        id={id}
        type="button"
        aria-haspopup="dialog"
        aria-labelledby={`${labelId} ${valueId}`}
        disabled={disabled}
        onClick={() => {
          ask()
          setOpen(true)
        }}
        {...field}
        className={`${fieldClass} flex items-center justify-between gap-2 pr-4 text-left ${className}`}
      >
        {/* the plan's icon for a career (second-redesign-plan.md §3): the Careers tab's, on the career's row in CV coaching and Interview */}
        <BriefcaseBusiness aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
        <span id={valueId} className={`min-w-0 grow wrap-anywhere ${chosen ? '' : 'text-text-secondary'}`}>
          {chosen?.title ?? (value === '' && noneLabel ? noneLabel : placeholder)}
        </span>
        <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      </button>
      {open && (
        <PickerSheet
          title={document.getElementById(labelId)?.textContent ?? PICKER.all}
          careers={careers}
          value={value}
          noneLabel={noneLabel}
          found={found}
          onClose={() => setOpen(false)}
          onChoose={(careerId) => {
            setOpen(false)
            onChange(careerId)
          }}
        />
      )}
    </>
  )
})

/**
 * The recommended careers' ids, asked for when the sheet first opens and kept for the picker's life (one request per screen visit):
 * `finding`, then `ready` (none when they cannot be found), or `late` when the wait ran out first and the list was shown without them.
 */
function useRecommended(rank) {
  const [found, setFound] = useState({ state: 'idle', ids: [] })
  const asked = useRef(false)
  const alive = useRef(true)
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])

  const ask = useCallback(() => {
    if (asked.current) {
      return
    }
    asked.current = true
    setFound({ state: 'finding', ids: [] })
    const stop = setTimeout(
      () => alive.current && setFound((was) => (was.state === 'finding' ? { state: 'late', ids: [] } : was)),
      RECOMMENDED_WAIT_MS,
    )
    rank()
      .then((body) => (body?.results ?? []).slice(0, RECOMMENDED_FIRST).map((career) => career.careerId))
      .catch(() => [])
      .then((ids) => {
        clearTimeout(stop)
        if (alive.current) {
          setFound({ state: 'ready', ids })
        }
      })
  }, [rank])

  return [found, ask]
}

function PickerSheet({ title, careers, value, noneLabel, found: latest, onClose, onChoose }) {
  const [query, setQuery] = useState('')
  const searchId = useId()
  const list = useRef(null)
  // what this opening first showed is what it keeps showing: careers found after the list appeared wait for the next opening, so no
  // row moves under a finger
  const settled = useRef(null)
  if (settled.current === null && latest.state !== 'finding' && latest.state !== 'idle') {
    settled.current = latest
  }
  const found = settled.current ?? latest

  const byId = new Map(careers.map((career) => [career.careerId, career]))
  const recommended = found.state === 'ready' ? found.ids.map((careerId) => byId.get(careerId)).filter(Boolean) : []
  const alphabetical = [...careers].sort((a, b) => a.title.localeCompare(b.title, 'en-GB'))
  const words = fold(query.trim())
  const searching = words.length > 0
  const matches = searching
    ? [...recommended, ...alphabetical.filter((career) => !recommended.includes(career))].filter((career) => fold(career.title).includes(words))
    : []
  const finding = !searching && (found.state === 'finding' || found.state === 'idle')

  const moveIn = useCallback((event) => {
    const rows = [...(list.current?.querySelectorAll('button') ?? [])]
    const at = rows.indexOf(document.activeElement)
    let next = null
    if (event.key === 'ArrowDown') {
      next = at + 1
    } else if (event.key === 'ArrowUp') {
      next = at - 1
    }
    if (next === null) {
      return
    }
    event.preventDefault()
    if (next < 0) {
      document.getElementById(searchId)?.focus()
    } else {
      rows[Math.min(next, rows.length - 1)]?.focus()
    }
  }, [searchId])

  const row = (career, key = career.careerId) => (
    <li key={key}>
      <Row chosen={career.careerId === value} onClick={() => onChoose(career.careerId)}>
        {career.title}
      </Row>
    </li>
  )

  return (
    <Sheet title={title} onClose={onClose}>
      <div className="flex flex-col gap-4" onKeyDown={moveIn}>
        <div className="flex flex-col gap-1">
          <label htmlFor={searchId} className="text-subhead text-text-secondary">
            {PICKER.search}
          </label>
          <input
            id={searchId}
            type="search"
            autoComplete="off"
            enterKeyHint="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'ArrowDown') {
                event.preventDefault()
                event.stopPropagation()
                list.current?.querySelector('button')?.focus()
              }
            }}
            className={fieldClass}
          />
        </div>
        <div ref={list} className="flex flex-col gap-4">
          {finding && (
            <p role="status" className="text-text-secondary">
              {PICKER.finding}
            </p>
          )}
          {searching && matches.length === 0 && (
            <p role="status" className="text-text-secondary">
              {PICKER.none(query.trim())}
            </p>
          )}
          {searching && matches.length > 0 && (
            <Group heading={PICKER.matches}>{matches.map((career) => row(career))}</Group>
          )}
          {!searching && !finding && (
            <>
              {noneLabel && (
                <ul className="flex flex-col">
                  <li>
                    <Row chosen={value === ''} onClick={() => onChoose('')}>
                      {noneLabel}
                    </Row>
                  </li>
                </ul>
              )}
              {recommended.length > 0 && (
                <Group heading={PICKER.recommended}>{recommended.map((career) => row(career, `r-${career.careerId}`))}</Group>
              )}
              <Group heading={PICKER.all}>{alphabetical.map((career) => row(career))}</Group>
            </>
          )}
        </div>
      </div>
    </Sheet>
  )
}

/** A titled group of rows, a hairline between rows (design-system.md §4.4). */
function Group({ heading, children }) {
  const headingId = useId()
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-1">
      <h3 id={headingId} className="text-subhead font-semibold text-text-secondary">
        {heading}
      </h3>
      <ul className="flex flex-col divide-y divide-separator">{children}</ul>
    </section>
  )
}

/** One career: a 44 px row of words, `fill` while pressed; the chosen one in the action colour with a tick, and said to be current. */
function Row({ chosen, onClick, children }) {
  return (
    <button
      type="button"
      aria-current={chosen ? 'true' : undefined}
      onClick={onClick}
      className={
        'flex min-h-11 w-full items-center justify-between gap-2 rounded-control px-2 text-left wrap-anywhere transition-colors ' +
        'duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 ' +
        (chosen ? 'font-semibold text-action' : 'text-text')
      }
    >
      <span className="min-w-0">{children}</span>
      {chosen && <Check aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />}
    </button>
  )
}
