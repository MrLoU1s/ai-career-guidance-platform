import { forwardRef, useCallback, useEffect, useId, useRef, useState } from 'react'
import { BriefcaseBusiness, Check, ChevronDown, Plus } from 'lucide-react'

import { directionProfile, readDirections, recommend } from '../api.js'
import { describe } from '../errors.js'
import { fieldClass } from './controls.jsx'
import { fold } from './fold.js'
import { Sheet } from './Sheet.jsx'
import { ErrorMessage, secondaryButtonClass } from './ui.jsx'

/** The picker's words (they go to the wording layer's table with the rest). */
export const PICKER = {
  search: 'Search careers',
  recommended: 'Recommended for you',
  directions: 'Your directions',
  directionsNote: 'Beyond our catalogue. Written by the model, not checked by us.',
  all: 'All careers',
  matches: 'Matching careers',
  finding: 'Finding your recommended careers…',
  none: (query) => `No career matches “${query}”.`,
  somethingElse: 'Something else',
  somethingElseLine: 'A career that is not on this list',
  typeLabel: 'The career, in a few words',
  typeHelp: 'Its profile is written by the model the first time anyone asks for it, and is not checked by us.',
  use: 'Use this career',
  typeFirst: 'Type the career first.',
  writing: (title) => `Getting “${title}” ready. A new career takes a few seconds, once.`,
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
 * With `directions` (Decision 149), a career outside the catalogue can be chosen too: a group "Your directions" between the
 * recommended careers and every career (the student's current directions beyond the catalogue, read once, nothing written), and a last
 * row "Something else" that takes a typed title. Choosing either asks the server for that title's profile (the shared one, or written
 * once by the model), saying so while it waits, and chooses it as the target `direction:<id>`; a title that is not a career is refused
 * in the server's one sentence and the sheet stays open. `value` is then a target, and `chosenTitle` names a direction that is not in
 * `careers`. `onChange(value, { title, kind })`.
 *
 * `rank` is the request for the ranking (the Recommendations screen's own); only the development preview passes another.
 *
 * The button takes the field's id (so a label, `useMissing` and focus reach it) and its `aria-invalid` and `aria-describedby`; its name
 * is the label's words and the chosen career's.
 */
export const CareerPicker = forwardRef(function CareerPicker(
  {
    id,
    labelId,
    careers,
    value,
    onChange,
    placeholder,
    noneLabel = null,
    disabled = false,
    rank = recommend,
    directions = false,
    chosenTitle = null,
    className = '',
    ...field
  },
  ref,
) {
  const [open, setOpen] = useState(false)
  const [found, ask] = useRecommended(rank)
  const [yours, askYours] = useYourDirections(directions)
  const bare = typeof value === 'string' && value.startsWith('career:') ? value.slice('career:'.length) : value
  const chosen = careers.find((career) => career.careerId === bare) ?? null
  const shown = chosen?.title ?? (value && chosenTitle ? chosenTitle : null)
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
          askYours()
          setOpen(true)
        }}
        {...field}
        className={`${fieldClass} flex items-center justify-between gap-2 pr-4 text-left ${className}`}
      >
        {/* the plan's icon for a career (second-redesign-plan.md §3): the Careers tab's, on the career's row in CV coaching and Interview */}
        <BriefcaseBusiness aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
        <span id={valueId} className={`min-w-0 grow wrap-anywhere ${shown ? '' : 'text-text-secondary'}`}>
          {shown ?? (value === '' && noneLabel ? noneLabel : placeholder)}
        </span>
        <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      </button>
      {open && (
        <PickerSheet
          title={document.getElementById(labelId)?.textContent ?? PICKER.all}
          careers={careers}
          value={bare}
          chosenTitle={chosen ? null : chosenTitle}
          noneLabel={noneLabel}
          found={found}
          directions={directions}
          yours={yours}
          onClose={() => setOpen(false)}
          onChoose={(next, about) => {
            setOpen(false)
            onChange(next, about)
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

/**
 * The titles of the student's current directions beyond the catalogue (Decision 149), read when the sheet first opens, once a visit;
 * a read that writes nothing. None when the student has none, or the read fails: the group is then simply not drawn.
 */
function useYourDirections(enabled) {
  const [titles, setTitles] = useState([])
  const asked = useRef(false)
  const alive = useRef(true)
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])

  const ask = useCallback(() => {
    if (!enabled || asked.current) {
      return
    }
    asked.current = true
    readDirections()
      .then((body) => (body?.directions ?? []).map((direction) => direction.title).filter(Boolean))
      .catch(() => [])
      .then((found) => alive.current && setTitles(found))
  }, [enabled])

  return [titles, ask]
}

function PickerSheet({ title, careers, value, chosenTitle, noneLabel, found: latest, directions, yours, onClose, onChoose }) {
  const [query, setQuery] = useState('')
  const [typing, setTyping] = useState(false)
  const [typed, setTyped] = useState('')
  const [writing, setWriting] = useState(null)
  const [refusal, setRefusal] = useState(null)
  const searchId = useId()
  const typedId = useId()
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
    if (event.target?.id === typedId) {
      return
    }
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
  }, [searchId, typedId])

  /** A direction chosen by its title: its profile is asked for, and only once it is given is it chosen. */
  async function chooseDirection(directionTitle) {
    const asked = directionTitle.trim()
    if (writing) {
      return
    }
    if (asked === '') {
      setRefusal(PICKER.typeFirst)
      document.getElementById(typedId)?.focus()
      return
    }
    setRefusal(null)
    setWriting(asked)
    try {
      const profile = await directionProfile(asked)
      onChoose(profile.target, { title: profile.title, kind: 'direction' })
    } catch (error) {
      setRefusal(describe(error))
      setWriting(null)
    }
  }

  function openTyping() {
    setTyping(true)
    setRefusal(null)
    if (typed === '' && searching) {
      setTyped(query.trim())
    }
    setTimeout(() => document.getElementById(typedId)?.focus(), 0)
  }

  const row = (career, key = career.careerId) => (
    <li key={key}>
      <Row chosen={career.careerId === value} disabled={writing !== null} onClick={() => onChoose(career.careerId, { title: career.title, kind: 'career' })}>
        {career.title}
      </Row>
    </li>
  )

  const somethingElse = directions && (
    <section aria-label={PICKER.somethingElse} className="flex flex-col gap-2">
      {!typing ? (
        <ul className="flex flex-col">
          <li>
            <Row disabled={writing !== null} onClick={openTyping}>
              <span className="flex items-center gap-2">
                <Plus aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-action" />
                <span className="flex flex-col">
                  <span className="font-semibold text-action">{PICKER.somethingElse}</span>
                  <span className="text-subhead text-text-secondary">{PICKER.somethingElseLine}</span>
                </span>
              </span>
            </Row>
          </li>
        </ul>
      ) : (
        <div className="flex flex-col gap-2 rounded-card bg-grouped p-3">
          <label htmlFor={typedId} className="font-semibold">
            {PICKER.typeLabel}
          </label>
          <input
            id={typedId}
            type="text"
            autoComplete="off"
            enterKeyHint="done"
            maxLength={60}
            value={typed}
            disabled={writing !== null}
            aria-describedby={`${typedId}-help`}
            onChange={(event) => setTyped(event.target.value)}
            onKeyDown={(event) => {
              // no form here: the sheet sits inside the screen's own form, which Enter must not send
              if (event.key === 'Enter') {
                event.preventDefault()
                chooseDirection(typed)
              }
            }}
            className={fieldClass}
          />
          <p id={`${typedId}-help`} className="text-subhead text-text-secondary">
            {PICKER.typeHelp}
          </p>
          <button
            type="button"
            disabled={writing !== null}
            onClick={() => chooseDirection(typed)}
            className={`${secondaryButtonClass} min-h-11 self-start`}
          >
            {PICKER.use}
          </button>
        </div>
      )}
    </section>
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
              if (event.key === 'Enter') {
                event.preventDefault()
              }
            }}
            className={fieldClass}
          />
        </div>
        {writing !== null && (
          <p role="status" className="text-text-secondary">
            {PICKER.writing(writing)}
          </p>
        )}
        <ErrorMessage>{refusal}</ErrorMessage>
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
                    <Row chosen={value === ''} disabled={writing !== null} onClick={() => onChoose('', null)}>
                      {noneLabel}
                    </Row>
                  </li>
                </ul>
              )}
              {recommended.length > 0 && (
                <Group heading={PICKER.recommended}>{recommended.map((career) => row(career, `r-${career.careerId}`))}</Group>
              )}
              {directions && yours.length > 0 && (
                <Group heading={PICKER.directions} note={PICKER.directionsNote}>
                  {yours.map((direction) => (
                    <li key={`d-${direction}`}>
                      <Row
                        chosen={chosenTitle !== null && fold(chosenTitle) === fold(direction)}
                        disabled={writing !== null}
                        onClick={() => chooseDirection(direction)}
                      >
                        {direction}
                      </Row>
                    </li>
                  ))}
                </Group>
              )}
              <Group heading={PICKER.all}>{alphabetical.map((career) => row(career))}</Group>
            </>
          )}
          {somethingElse}
        </div>
      </div>
    </Sheet>
  )
}

/** A titled group of rows, a hairline between rows (design-system.md §4.4), with an optional quiet line under the heading. */
function Group({ heading, note = null, children }) {
  const headingId = useId()
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-1">
      <h3 id={headingId} className="text-subhead font-semibold text-text-secondary">
        {heading}
      </h3>
      {note && <p className="text-footnote text-text-secondary">{note}</p>}
      <ul className="flex flex-col divide-y divide-separator">{children}</ul>
    </section>
  )
}

/** One career: a 44 px row of words, `fill` while pressed; the chosen one in the action colour with a tick, and said to be current. */
function Row({ chosen = false, disabled = false, onClick, children }) {
  return (
    <button
      type="button"
      aria-current={chosen ? 'true' : undefined}
      disabled={disabled}
      onClick={onClick}
      className={
        'flex min-h-11 w-full items-center justify-between gap-2 rounded-control px-2 text-left wrap-anywhere transition-colors ' +
        'duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 disabled:opacity-40 ' +
        (chosen ? 'font-semibold text-action' : 'text-text')
      }
    >
      <span className="min-w-0">{children}</span>
      {chosen && <Check aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />}
    </button>
  )
}
