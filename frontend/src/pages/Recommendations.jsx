import { useEffect, useRef, useState } from 'react'
import { ChevronDown, ChevronRight, ChevronUp, Heart, ListChecks, UserRoundPen } from 'lucide-react'
import { Link } from 'react-router'

import { explainCareer, markCareer, recommend, recommendCloseToNote, recommendDirections, recommendLinkedToInterests } from '../api.js'
import { CLOSE_HEADING, CLOSE_LOADING, CLOSE_NONE, CLOSE_SUBTITLE } from '../aspiration.js'
import { INTERESTS, WORK_I_WANT } from '../routes.js'
import { ErrorMessage, FieldDot, Notice, TextLink, noteClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  CHECK_ENTRY_DESCRIPTION,
  CHECK_HEADING,
  LIST_HEADING,
  LIST_INVITATION,
  LIST_LOADING,
  LIST_NONE,
  PANEL_TAKE,
  TAKE_AGAIN,
  dayOf,
  listSubtitle,
} from '../interestText.js'
import {
  ACTIVITIES_LABEL,
  ASK_IN_CHAT,
  KNOWLEDGE_LABEL,
  TOOLS_LABEL,
  DIFFERENT_HEADING,
  DIFFERENT_SUBTITLE,
  EDIT_PROFILE,
  ADD_TO_PROFILE,
  EXPLAIN_LOADING,
  EXPLAIN_SOURCE,
  HEADING_WHILE_WAITING,
  INTERESTED,
  LOADING,
  MARKS_HELP,
  MARKS_LABEL,
  NOT_FOR_ME,
  NOT_SHOWN_LABEL,
  PRACTISE_AN_INTERVIEW,
  REVIEW_MY_CV,
  ROUTES_LABEL,
  SET_ASIDE_HEADING,
  SET_ASIDE_HELP,
  SET_ASIDE_ROW,
  THE_WORK_I_WANT,
  SHOW_AGAIN,
  SKILLS_LABEL,
  MORE_CLOSE,
  MORE_LINKED,
  MORE_LISTS,
  SUBTITLE,
  SUBTITLE_SHORT,
  TAKE_HEADING,
  WHY_HEADING,
  DIRECTIONS_ENTER,
  DIRECTIONS_HEADING,
  DIRECTIONS_LOADING,
  DIRECTIONS_NEAREST,
  DIRECTIONS_SUBTITLE,
  chatQuestion,
  directionQuestion,
  heading,
  reasonsLine,
  setAsideNow,
} from '../recommendationsText.js'
import { TRY_AGAIN } from '../chat/copy.js'
import { Button, LabelChip, Spinner, buttonClass } from '../components/controls.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { HowThisWorks } from '../components/HowThisWorks.jsx'
import { EmptyAction, LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { Sheet } from '../components/Sheet.jsx'

// FR-04 / UC-04, screen S10 (Figure 4.12). Opening the screen is the request: the server ranks everything the student confirmed,
// stores the result and sends back the careers in rank order. Each card shows the career's own fields and any route
// notes, exactly as sent. There is no score, percentage or label to show, because the server sends none (FR-04 Not output), and no
// save control, history, filter, sort or refresh: no requirement covers one. A new visit is a new request. Decision 94 adds, on the
// main list's cards: "Interested" and "Not for me" (option 5; kept in the student's memory on the click, so shown only when memory is
// on), and "Why this might suit you", written on a tap (option 6); after the list, one career from another area of work (option 7) and
// the careers the student set aside, each of which can be brought back. Beneath it, in this order and never repeating a career: "Careers linked to your interests" (Decision 83), the
// careers whose O*NET occupation has the shape of the student's interest check result, each with the reason it is listed and no
// score, or an invitation to take the check; and "Careers close to what you said you enjoy" (Decision 73).
export function Recommendations() {
  const [view, setView] = useState({ state: 'loading', results: [], different: null, marking: false, error: null, status: null })
  // Decision 94 option 5: the student's marks, by career, and the careers set aside. A mark changes the list only on the next visit;
  // a career set aside now leaves the screen at once.
  const [marks, setMarks] = useState({})
  const [setAside, setSetAside] = useState([])
  const [markError, setMarkError] = useState(null)
  // Ledger V-31: while a mark is saving every mark button is locked, so repeated clicks on a slow network send nothing more.
  const [saving, setSaving] = useState(false)
  const savingNow = useRef(false)
  const [justSetAside, setJustSetAside] = useState(null)
  // The first card is open on arrival, as drawn; each card then opens and closes on its own.
  const [open, setOpen] = useState(() => new Set(['career-1']))
  // which of the lists after the top careers is shown (T-09)
  const [more, setMore] = useState('linked')
  // Decision 73: careers close to the note the student kept, asked for once the main list is shown. 'none' is a student with no note.
  const [close, setClose] = useState({ state: 'idle', results: [], error: null })
  // Decision 83: careers linked to the student's interest check result. 'none' is a student who has not taken the check.
  const [linked, setLinked] = useState({ state: 'idle', results: [], takenAt: null, ordered: false, error: null })
  // Decision 142: directions beyond the catalogue, written by the model once the main list is shown. 'none' is nothing known yet.
  const [directions, setDirections] = useState({ state: 'idle', items: [], notice: null, error: null })

  function loadDirections() {
    setDirections({ state: 'loading', items: [], notice: null, error: null })
    return recommendDirections()
      .then((body) => setDirections({ state: 'ready', items: body.directions ?? [], notice: body.notice ?? null, error: null }))
      .catch((failure) =>
        setDirections(
          failure?.status === 409
            ? { state: 'none', items: [], notice: null, error: null }
            : { state: 'failed', items: [], notice: null, error: describe(failure) },
        ),
      )
  }

  // One request for one visit. React's development mode runs an effect twice on mount, which would rank and store
  // twice; the ref keeps the first request, and its answer reaches the same screen. An answer that arrives after the
  // student has gone elsewhere changes nothing (the server has already stored it).
  // Each list reads itself, and each can be read again after a failure ("Try again", T-32). Returns the request, so a button can hold busy.
  function loadLinked() {
    setLinked({ state: 'loading', results: [], takenAt: null, ordered: false, error: null })
    return recommendLinkedToInterests()
      .then((third) =>
        setLinked({
          state: 'ready',
          results: third.results,
          takenAt: third.takenAt,
          ordered: third.orderedByFacets === true,
          error: null,
        }),
      )
      .catch((failure) =>
        setLinked(
          failure?.status === 409
            ? { state: 'none', results: [], takenAt: null, ordered: false, error: null }
            : { state: 'failed', results: [], takenAt: null, ordered: false, error: describe(failure) },
        ),
      )
  }

  function loadClose() {
    setClose({ state: 'loading', results: [], error: null })
    return recommendCloseToNote()
      .then((second) => setClose({ state: 'ready', results: second.results, error: null }))
      .catch((failure) =>
        setClose(
          failure?.status === 409
            ? { state: 'none', results: [], error: null }
            : { state: 'failed', results: [], error: describe(failure) },
        ),
      )
  }

  function rank() {
    setView({ state: 'loading', results: [], different: null, marking: false, error: null, status: null })
    return recommend()
      .then((body) => {
        setView({
          state: 'ready',
          results: body.results,
          different: body.different ?? null,
          improve: body.improve ?? null,
          marking: body.marking === true,
          error: null,
          status: null,
        })
        const marked = [...body.results, ...(body.different ? [body.different] : [])]
        setMarks(Object.fromEntries(marked.map((c) => [c.careerId, c.mark ?? null])))
        setSetAside(body.setAside ?? [])
        loadLinked()
        loadClose()
        loadDirections()
      })
      .catch((failure) =>
        setView({
          state: 'failed',
          results: [],
          different: null,
          marking: false,
          error: describe(failure),
          status: failure?.status ?? null,
        }),
      )
  }

  const requested = useRef(false)
  useEffect(() => {
    if (requested.current) {
      return
    }
    requested.current = true
    rank()
  }, [])

  function saveMark(careerId, value) {
    if (savingNow.current) {
      return null
    }
    savingNow.current = true
    setSaving(true)
    setMarkError(null)
    return markCareer(careerId, value).finally(() => {
      savingNow.current = false
      setSaving(false)
    })
  }

  // One mark at a time; the server's refusal is shown in its own words and nothing changes on the screen.
  function mark(career, value) {
    saveMark(career.careerId, value)
      ?.then(() => {
        if (value === 'not-for-me') {
          setSetAside((current) => [
            ...current.filter((c) => c.careerId !== career.careerId),
            { careerId: career.careerId, title: career.title },
          ])
          setJustSetAside(career.title)
        }
        setMarks((current) => ({ ...current, [career.careerId]: value === 'interested' ? 'interested' : null }))
      })
      .catch((failure) => setMarkError(describe(failure)))
  }

  function bringBack(career) {
    saveMark(career.careerId, null)
      ?.then(() => {
        setSetAside((current) => current.filter((c) => c.careerId !== career.careerId))
        setJustSetAside(null)
      })
      .catch((failure) => setMarkError(describe(failure)))
  }

  const setAsideIds = new Set(setAside.map((c) => c.careerId))
  const mainShown = view.results.filter((career) => !setAsideIds.has(career.careerId))
  const different = view.different && !setAsideIds.has(view.different.careerId) ? view.different : null

  function toggle(key) {
    setOpen((current) => {
      const next = new Set(current)
      if (next.has(key)) {
        next.delete(key)
      } else {
        next.add(key)
      }
      return next
    })
  }

  // Each later list adds careers; one an earlier list already shows is not repeated, and the rest are numbered from 1.
  const shown = new Set([...view.results, ...(view.different ? [view.different] : [])].map((career) => career.careerId))
  const linkedHere = linked.results.filter((career) => !shown.has(career.careerId))
  linkedHere.forEach((career) => shown.add(career.careerId))
  const closer = close.results.filter((career) => !shown.has(career.careerId))

  // The lists after the top careers: one at a time behind a segmented control when the student has both (T-09), and as they were when
  // there is one. "Close to your note" exists only for a student who kept a note.
  const hasLinked = linked.state !== 'idle'
  const hasClose = close.state !== 'idle' && close.state !== 'none'
  const tabs = [hasLinked && { value: 'linked', label: MORE_LINKED }, hasClose && { value: 'close', label: MORE_CLOSE }].filter(Boolean)
  const showing = tabs.some((tab) => tab.value === more) ? more : tabs[0]?.value
  const panelOf = (value) => `more-panel-${value}`

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-4">
        <div className="flex max-w-content flex-col gap-2">
          <h1 className="text-title-1">
            {view.state === 'ready' ? heading(view.results.length) : HEADING_WHILE_WAITING}
          </h1>
          <p className="text-text-secondary">{SUBTITLE_SHORT}</p>
          <HowThisWorks>
            <p>{SUBTITLE}</p>
          </HowThisWorks>
        </div>
        {/* Under the heading, a labelled link to what the list is made from (Sprint 8E.3): the work the student wants, with the heart, in
            words, not an icon alone in the bar. Beside it the way back to the profile, as before (UC-04), a tonal pill, not the one filled
            button (the look pass's open point, Decision 125): the careers are what this screen is for, and Apple's tinted style is for an
            action that is not the most likely one (buttons.md › Style). The person-and-pencil mark says whose details are edited; the
            pencil alone was the new-conversation icon. */}
        <div className="flex w-full flex-wrap items-center gap-2">
          <Link
            to={WORK_I_WANT}
            className="inline-flex min-h-11 items-center gap-2 rounded-full bg-grouped px-4 text-subhead font-semibold text-action transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
          >
            <Heart aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
            {THE_WORK_I_WANT}
            <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          </Link>
          <Link
            to="/you"
            className="inline-flex min-h-11 items-center gap-2 rounded-full bg-grouped px-4 text-subhead font-semibold text-action transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
          >
            <UserRoundPen aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
            {EDIT_PROFILE}
          </Link>
        </div>
      </div>

      {/* T-04: the interest check is a way into this screen's list, so it is reached from here, at the top, not from a screen of its own */}
      <Link
        to={INTERESTS}
        state={{ back: '/careers', done: '/careers' }}
        className="flex min-h-11 items-center gap-4 rounded-card bg-grouped px-4 py-3 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
      >
        <ListChecks aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
        <span className="flex min-w-0 grow flex-col">
          <span className="text-headline">{CHECK_HEADING}</span>
          <span className="text-text-secondary">{CHECK_ENTRY_DESCRIPTION}</span>
        </span>
        <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      </Link>

      {view.state === 'loading' && (
        <Loading what={LOADING}>
          <SkeletonCard lines={3} />
          <SkeletonCard lines={3} />
          <SkeletonCard lines={3} />
        </Loading>
      )}
      {/* The server's own words. A profile that is not enough is a direction to the profile, not a fault, and it ends in the two ways
          to give it what it needs (T-15): the words name them, so the buttons are there. */}
      {view.state === 'failed' && view.status === 409 && (
        <>
          <Notice>{view.error}</Notice>
          <div className="flex flex-wrap gap-3">
            <EmptyAction to={INTERESTS} state={{ back: '/careers', done: '/careers' }}>
              {PANEL_TAKE}
            </EmptyAction>
            <EmptyAction to="/you">{ADD_TO_PROFILE}</EmptyAction>
          </div>
        </>
      )}
      {view.state === 'failed' && view.status !== 409 && (
        <LoadFailed what="Your careers" onRetry={rank}>
          {view.error}
        </LoadFailed>
      )}

      {view.state === 'ready' && view.improve && <Notice>{view.improve}</Notice>}
      {view.state === 'ready' && (
        <ol aria-label="Careers in rank order" className="flex flex-col gap-4">
          {mainShown.map((career) => (
            <CareerCard key={career.careerId} career={career} position={career.rank} prefix="career"
              isOpen={open.has(`career-${career.rank}`)} onToggle={toggle} explainable
              marking={view.marking} mark={marks[career.careerId] ?? null} onMark={mark} saving={saving} />
          ))}
        </ol>
      )}
      {markError && <ErrorMessage>{markError}</ErrorMessage>}
      {justSetAside && (
        <p role="status" className="text-text-secondary">
          {setAsideNow(justSetAside)}
        </p>
      )}

      {/* Decision 94 option 7: one career from an area of work the list does not reach; no word about how well it suits. */}
      {view.state === 'ready' && different && (
        <section aria-labelledby="different-heading" className="flex flex-col gap-4">
          <div className="flex max-w-content flex-col gap-2">
            <h2 id="different-heading" className="text-title-2">
              {DIFFERENT_HEADING}
            </h2>
            <p className="text-text-secondary">{DIFFERENT_SUBTITLE}</p>
          </div>
          <ol aria-label={DIFFERENT_HEADING} className="flex flex-col gap-4">
            <CareerCard career={different} position={1} prefix="different" level="h3" isOpen={open.has('different-1')}
              onToggle={toggle} explainable marking={view.marking} mark={marks[different.careerId] ?? null} onMark={mark}
              saving={saving} />
          </ol>
        </section>
      )}

      {/* Decision 142: directions beyond the catalogue, the model's general knowledge beside the platform's checked list, labelled. */}
      {view.state === 'ready' && directions.state !== 'none' && directions.state !== 'idle' && (
        <section aria-labelledby="directions-heading" className="flex flex-col gap-4">
          <div className="flex max-w-content flex-col gap-2">
            <h2 id="directions-heading" className="text-title-2">
              {DIRECTIONS_HEADING}
            </h2>
            <p className="text-text-secondary">{DIRECTIONS_SUBTITLE}</p>
          </div>
          {directions.state === 'loading' && (
            <p role="status" className="flex items-center gap-2 text-text-secondary">
              <Spinner />
              {DIRECTIONS_LOADING}
            </p>
          )}
          {directions.state === 'failed' && (
            <LoadFailed what="These directions" onRetry={loadDirections}>
              {directions.error}
            </LoadFailed>
          )}
          {directions.state === 'ready' && (
            <>
              <ol aria-label={DIRECTIONS_HEADING} className="flex flex-col gap-4">
                {directions.items.map((direction) => (
                  <li key={direction.title} className="flex flex-col gap-3 rounded-card bg-grouped px-4 py-4">
                    <h3 className="text-headline">{direction.title}</h3>
                    {/* Decision 147: the strands its nearest careers carry that the student wants, by the list's own rule; computed on read */}
                    {direction.reasons?.length > 0 && <p className="text-text-secondary">{reasonsLine(direction.reasons)}</p>}
                    <p>{direction.why}</p>
                    {direction.howPeopleEnter && (
                      <div className="flex flex-col gap-1">
                        <p className="text-subhead font-semibold text-text-secondary">{DIRECTIONS_ENTER}</p>
                        <p>{direction.howPeopleEnter}</p>
                      </div>
                    )}
                    {direction.nearest?.length > 0 && (
                      <div className="flex flex-col gap-2">
                        <p className="text-subhead font-semibold text-text-secondary">{DIRECTIONS_NEAREST}</p>
                        <SkillChips skills={direction.nearest.map((career) => career.title)} label={DIRECTIONS_NEAREST} />
                      </div>
                    )}
                    <TextLink to="/assistant" state={{ draft: directionQuestion(direction.title) }}>
                      {ASK_IN_CHAT}
                    </TextLink>
                  </li>
                ))}
              </ol>
              {directions.notice && <p className="text-subhead text-text-secondary">{directions.notice}</p>}
            </>
          )}
        </section>
      )}

      {/* The careers the student marked "Not for me": left out of the list, and each can be brought back. */}
      {view.state === 'ready' && setAside.length > 0 && (
        <section aria-labelledby="set-aside-heading" className="flex flex-col gap-2">
          <h2 id="set-aside-heading" className="text-title-2">
            {SET_ASIDE_HEADING}
          </h2>
          <p className="text-text-secondary">{SET_ASIDE_HELP}</p>
          <ul aria-label={SET_ASIDE_HEADING} className="flex flex-col divide-y divide-separator rounded-card bg-grouped px-4">
            {setAside.map((career) => (
              <li key={career.careerId} className="flex flex-wrap items-center gap-3 py-2">
                <span className="flex min-w-0 grow flex-col">
                  <span className="font-semibold wrap-anywhere">{career.title}</span>
                  <span className="text-subhead text-text-secondary">{SET_ASIDE_ROW}</span>
                </span>
                <button type="button" onClick={() => bringBack(career)} className={markClass} disabled={saving}
                  aria-label={`${SHOW_AGAIN}: ${career.title}`}>
                  {SHOW_AGAIN}
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* T-09: the top careers come first; the lists that follow them are one at a time behind a segmented control, when there are two */}
      {view.state === 'ready' && tabs.length > 1 && (
        <SegmentedControl kind="views" label={MORE_LISTS} options={tabs} value={showing} onChange={setMore} idPrefix="more" panelId={panelOf} />
      )}
      {/* Decision 83: the third list, after the first. A student who has not taken the check is invited to; nothing else is said. */}
      {view.state === 'ready' && hasLinked && showing === 'linked' && (
        <section aria-labelledby="linked-heading" id={panelOf('linked')} role={tabs.length > 1 ? 'tabpanel' : undefined} className="flex flex-col gap-4">
          <div className="flex max-w-content flex-col gap-2">
            <h2 id="linked-heading" className="text-title-2">
              {LIST_HEADING}
            </h2>
            {linked.state === 'ready' && (
              <div className="flex flex-wrap items-center gap-4">
                <p className="text-text-secondary">{listSubtitle(dayOf(linked.takenAt), linked.ordered)}</p>
                <Link to="/careers/interests" state={{ back: '/careers', done: '/careers' }} className={retakeClass}>
                  {TAKE_AGAIN}
                </Link>
              </div>
            )}
            {linked.state === 'none' && (
              <div className="flex flex-wrap items-center gap-4">
                <p className="text-text-secondary">{LIST_INVITATION}</p>
                <Link to="/careers/interests" state={{ back: '/careers', done: '/careers' }} className={retakeClass}>
                  {PANEL_TAKE}
                </Link>
              </div>
            )}
          </div>
          {linked.state === 'loading' && (
            <Loading what={LIST_LOADING}>
              <SkeletonCard lines={2} />
            </Loading>
          )}
          {linked.state === 'failed' && (
            <LoadFailed what="This list" onRetry={loadLinked}>
              {linked.error}
            </LoadFailed>
          )}
          {linked.state === 'ready' && linkedHere.length === 0 && <p className="text-text-secondary">{LIST_NONE}</p>}
          {linked.state === 'ready' && linkedHere.length > 0 && (
            <ol aria-label={LIST_HEADING} className="flex flex-col gap-4">
              {linkedHere.map((career, index) => (
                <CareerCard key={career.careerId} career={career} position={index + 1} prefix="linked" level="h3"
                  isOpen={open.has(`linked-${index + 1}`)} onToggle={toggle} />
              ))}
            </ol>
          )}
        </section>
      )}

      {/* Decision 73: only for a student who kept a note; a student with none sees nothing here, not an empty heading. */}
      {view.state === 'ready' && hasClose && showing === 'close' && (
        <section aria-labelledby="close-heading" id={panelOf('close')} role={tabs.length > 1 ? 'tabpanel' : undefined} className="flex flex-col gap-4">
          <div className="flex max-w-content flex-col gap-2">
            <h2 id="close-heading" className="text-title-2">
              {CLOSE_HEADING}
            </h2>
            <p className="text-text-secondary">{CLOSE_SUBTITLE}</p>
          </div>
          {close.state === 'loading' && (
            <Loading what={CLOSE_LOADING}>
              <SkeletonCard lines={2} />
            </Loading>
          )}
          {close.state === 'failed' && (
            <LoadFailed what="This list" onRetry={loadClose}>
              {close.error}
            </LoadFailed>
          )}
          {close.state === 'ready' && closer.length === 0 && <p className="text-text-secondary">{CLOSE_NONE}</p>}
          {close.state === 'ready' && closer.length > 0 && (
            <ol aria-label={CLOSE_HEADING} className="flex flex-col gap-4">
              {closer.map((career, index) => (
                <CareerCard key={career.careerId} career={career} position={index + 1} prefix="close" level="h3"
                  isOpen={open.has(`close-${index + 1}`)} onToggle={toggle} />
              ))}
            </ol>
          )}
        </section>
      )}
    </div>
  )
}

const retakeClass = buttonClass('secondary')
// At least 44 px tall, as every tap target on a phone (v2 plan 6.13).
const markClass = buttonClass('secondary', 'aria-pressed:bg-fill')

// Decision 94 option 6: the two parts written on a tap, once; the skills not shown and the route come from the record, not the model. They
// open in a sheet (T-10, C-06, S-02; K-22), so a card does not grow by a page when they are read: the request is made the first time the
// button is pressed and its answer is kept, so opening the sheet again asks for nothing.
function CareerExplanation({ career }) {
  const [open, setOpen] = useState(false)
  const [state, setState] = useState({ state: 'closed', body: null, error: null })

  function load() {
    setState({ state: 'loading', body: null, error: null })
    return explainCareer(career.careerId)
      .then((body) => setState({ state: 'ready', body, error: null }))
      .catch((failure) => setState({ state: 'failed', body: null, error: describe(failure) }))
  }

  function show() {
    setOpen(true)
    if (state.state === 'closed') {
      load()
    }
  }

  return (
    <>
      <button type="button" onClick={show} aria-haspopup="dialog"
        className="min-h-11 self-start py-2 text-left font-semibold text-action underline-offset-4 hover:underline rounded-control active:bg-fill active:duration-0">
        {WHY_HEADING}
      </button>
      {open && (
        <Sheet title={WHY_HEADING} onClose={() => setOpen(false)}>
          <div className="flex flex-col gap-3">
            <p className="text-subhead text-text-secondary">{career.title}</p>
            {state.state === 'loading' && (
              <p role="status" className="flex items-center gap-2 text-text-secondary">
                <Spinner />
                {EXPLAIN_LOADING}
              </p>
            )}
            {state.state === 'failed' && (
              <>
                <ErrorMessage>{state.error}</ErrorMessage>
                <Button className="self-start" onClick={load}>
                  {TRY_AGAIN}
                </Button>
              </>
            )}
            {state.state === 'ready' && state.body && (
              <>
                <p>{state.body.why}</p>
                <h3 className="text-headline">{TAKE_HEADING}</h3>
                <p>{state.body.whatItTakes}</p>
                {state.body.skillsNotShown.length > 0 && (
                  <div className="flex flex-col gap-2">
                    <p className="text-subhead font-semibold text-text-secondary">{NOT_SHOWN_LABEL}</p>
                    <SkillChips skills={state.body.skillsNotShown} label={NOT_SHOWN_LABEL} />
                  </div>
                )}
                <p className="text-subhead text-text-secondary">{EXPLAIN_SOURCE}</p>
              </>
            )}
          </div>
        </Sheet>
      )}
    </>
  )
}

// Decision 94 option 5: "Interested" toggles; "Not for me" sets the career aside. Shown only when the student's memory is on.
function CareerMarks({ career, mark, onMark, saving }) {
  return (
    <div className="flex flex-col gap-2">
      <p className="text-subhead font-semibold text-text-secondary">{MARKS_LABEL}</p>
      <div className="flex flex-wrap gap-4">
        <button type="button" aria-pressed={mark === 'interested'} className={markClass} disabled={saving}
          onClick={() => onMark(career, mark === 'interested' ? null : 'interested')}>
          {INTERESTED}
        </button>
        <button type="button" className={markClass} disabled={saving} onClick={() => onMark(career, 'not-for-me')}>
          {NOT_FOR_ME}
        </button>
      </div>
      <p className="text-subhead text-text-secondary">{MARKS_HELP}</p>
    </div>
  )
}

function SkillChips({ skills, label }) {
  return (
    <ul aria-label={label} className="flex flex-wrap gap-2">
      {skills.map((skill) => (
        <LabelChip as="li" key={skill}>
          {skill}
        </LabelChip>
      ))}
    </ul>
  )
}

// `position` is the number shown (the second list is numbered from 1 after the first list's careers are taken out); `prefix` keeps
// the two lists' element ids apart; `level` is the heading the card's title is, one below its list's heading.
function CareerCard({ career, position, prefix, level: Level = 'h2', isOpen, onToggle, explainable = false, marking = false,
  mark = null, onMark, saving = false }) {
  const toggleId = `${prefix}-${position}-toggle`
  const detailsId = `${prefix}-${position}-details`
  const Chevron = isOpen ? ChevronUp : ChevronDown

  return (
    <li className="rounded-card bg-grouped">
      <Level className="text-headline">
        <button
          type="button"
          id={toggleId}
          aria-expanded={isOpen}
          aria-controls={detailsId}
          onClick={() => onToggle(`${prefix}-${position}`)}
          className="flex w-full flex-col gap-4 rounded-card px-4 py-3 text-left transition-colors duration-(--duration-fast) ease-standard hover:bg-fill active:bg-fill active:duration-0"
        >
          {/* One line (Sprint 8E.3): the number, the career and its field, and the chevron fixed at the right edge however long the
              title or the field is. The skills and everything else the card holds are in its body, in one reading order. */}
          <span className="flex w-full items-center gap-3">
            {/* the number sits on a tint of its field's hue while Colour by field is on (Decision 147); the number stays in the text colour */}
            <span
              aria-hidden="true"
              data-field={career.field || undefined}
              className={`flex size-10 shrink-0 items-center justify-center rounded-full text-text ${isOpen ? 'field-num-open bg-fill' : 'field-num bg-page'}`}
            >
              {position}
            </span>
            <span className="min-w-0 grow wrap-anywhere">
              {career.title}
              <span className="text-body font-normal text-text-secondary">
                {' · '}
                <FieldDot field={career.field} />
                {career.industry}
              </span>
            </span>
            <Chevron aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
          </span>
        </button>
      </Level>

      {/* Decision 83(g)(5): the reason a career is on the interest list, built by rule; visible whether the card is open or not. */}
      {career.reason && <p className="px-4 pb-3 text-text-secondary">{career.reason}</p>}
      {/* Decision 142: the kinds of work the career shares with what the student wants, by the scorer's rule; labels, never numbers. */}
      {!career.reason && career.reasons?.length > 0 && <p className="px-4 pb-3 text-text-secondary">{reasonsLine(career.reasons)}</p>}

      {isOpen && (
        <div id={detailsId} role="region" aria-labelledby={toggleId} className="flex flex-col gap-4 px-4 pb-4">
          <p>{career.description}</p>
          <div className="flex flex-col gap-2">
            <h3 className="text-subhead font-semibold text-text-secondary">{SKILLS_LABEL}</h3>
            <SkillChips skills={career.requiredSkills} label={SKILLS_LABEL} />
          </div>
          {career.knowledge?.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-subhead font-semibold text-text-secondary">{KNOWLEDGE_LABEL}</h3>
              <SkillChips skills={career.knowledge} label={KNOWLEDGE_LABEL} />
            </div>
          )}
          {career.activities?.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-subhead font-semibold text-text-secondary">{ACTIVITIES_LABEL}</h3>
              <ul aria-label={ACTIVITIES_LABEL} className="list-disc pl-6">
                {career.activities.map((activity) => (
                  <li key={activity}>{activity}</li>
                ))}
              </ul>
            </div>
          )}
          {career.tools?.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-subhead font-semibold text-text-secondary">{TOOLS_LABEL}</h3>
              <SkillChips skills={career.tools} label={TOOLS_LABEL} />
            </div>
          )}
          <div className="flex flex-col gap-2">
            <h3 className="text-subhead font-semibold text-text-secondary">{ROUTES_LABEL}</h3>
            <p>{career.entryRoutes}</p>
          </div>
          {career.routeNotes.map((note) => (
            <p key={note} className={noteClass}>
              {note}
            </p>
          ))}
          {explainable && <CareerExplanation career={career} />}
          <div className="flex flex-wrap items-start justify-between gap-4 border-t border-separator pt-4">
            <div className="flex flex-wrap items-start gap-6">
              {/* Interview practice opens with this career chosen (G-c point 7, acceptance test 2): the career travels in router
                  state, not in the address, and the screen checks it against the active careers when it loads. */}
              <TextLink to="/interview" state={{ careerId: career.careerId }}>
                {PRACTISE_AN_INTERVIEW}
              </TextLink>
              {/* CV coaching opens with this career chosen. The career travels in router state, not in the address, and
                  the CV Review screen checks it against the active careers when it loads (RS1; G-b point 3). */}
              <TextLink to="/cv" state={{ careerId: career.careerId }}>
                {REVIEW_MY_CV}
              </TextLink>
            </div>
            {/* A new conversation holding an editable question; nothing is sent until the student presses Send. */}
            <TextLink to="/assistant" state={{ draft: chatQuestion(career.title) }}>
              {ASK_IN_CHAT}
            </TextLink>
          </div>
          {/* then, last, the student's own view of the career (Sprint 8E.3): Interested and Not for me */}
          {marking && onMark && <CareerMarks career={career} mark={mark} onMark={onMark} saving={saving} />}
        </div>
      )}
    </li>
  )
}
