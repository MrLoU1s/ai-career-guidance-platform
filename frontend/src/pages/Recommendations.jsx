import { useEffect, useRef, useState } from 'react'
import { ChevronDown, ChevronUp, SquarePen } from 'lucide-react'
import { Link } from 'react-router'

import { explainCareer, markCareer, recommend, recommendCloseToNote, recommendLinkedToInterests } from '../api.js'
import { CLOSE_HEADING, CLOSE_LOADING, CLOSE_NONE, CLOSE_SUBTITLE } from '../aspiration.js'
import { ErrorMessage, Notice, TextLink, primaryActionClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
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
  SHOW_AGAIN,
  SKILLS_LABEL,
  SUBTITLE,
  TAKE_HEADING,
  WHY_HEADING,
  chatQuestion,
  heading,
  setAsideNow,
} from '../recommendationsText.js'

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
  // Decision 73: careers close to the note the student kept, asked for once the main list is shown. 'none' is a student with no note.
  const [close, setClose] = useState({ state: 'idle', results: [], error: null })
  // Decision 83: careers linked to the student's interest check result. 'none' is a student who has not taken the check.
  const [linked, setLinked] = useState({ state: 'idle', results: [], takenAt: null, ordered: false, error: null })

  // One request for one visit. React's development mode runs an effect twice on mount, which would rank and store
  // twice; the ref keeps the first request, and its answer reaches the same screen. An answer that arrives after the
  // student has gone elsewhere changes nothing (the server has already stored it).
  const requested = useRef(false)
  useEffect(() => {
    if (requested.current) {
      return
    }
    requested.current = true
    recommend()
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
        setLinked({ state: 'loading', results: [], takenAt: null, ordered: false, error: null })
        recommendLinkedToInterests()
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
        setClose({ state: 'loading', results: [], error: null })
        recommendCloseToNote()
          .then((second) => setClose({ state: 'ready', results: second.results, error: null }))
          .catch((failure) =>
            setClose(
              failure?.status === 409
                ? { state: 'none', results: [], error: null }
                : { state: 'failed', results: [], error: describe(failure) },
            ),
          )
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

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="flex max-w-2xl flex-col gap-2">
          <h1 className="text-3xl">
            {view.state === 'ready' ? heading(view.results.length) : HEADING_WHILE_WAITING}
          </h1>
          <p className="text-muted-ink">{SUBTITLE}</p>
        </div>
        <Link to="/profile" className={`${primaryActionClass} flex items-center gap-2`}>
          <SquarePen aria-hidden="true" className="size-5" />
          {EDIT_PROFILE}
        </Link>
      </div>

      {view.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {LOADING}
        </p>
      )}
      {/* The server's own words. A profile that is not enough is a direction to the profile, not a fault. */}
      {view.state === 'failed' && view.status === 409 && <Notice>{view.error}</Notice>}
      {view.state === 'failed' && view.status !== 409 && <ErrorMessage>{view.error}</ErrorMessage>}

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
        <p role="status" className="text-muted-ink">
          {setAsideNow(justSetAside)}
        </p>
      )}

      {/* Decision 94 option 7: one career from an area of work the list does not reach; no word about how well it suits. */}
      {view.state === 'ready' && different && (
        <section aria-labelledby="different-heading" className="flex flex-col gap-4">
          <div className="flex max-w-2xl flex-col gap-2">
            <h2 id="different-heading" className="text-2xl">
              {DIFFERENT_HEADING}
            </h2>
            <p className="text-muted-ink">{DIFFERENT_SUBTITLE}</p>
          </div>
          <ol aria-label={DIFFERENT_HEADING} className="flex flex-col gap-4">
            <CareerCard career={different} position={1} prefix="different" level="h3" isOpen={open.has('different-1')}
              onToggle={toggle} explainable marking={view.marking} mark={marks[different.careerId] ?? null} onMark={mark}
              saving={saving} />
          </ol>
        </section>
      )}

      {/* The careers the student marked "Not for me": left out of the list, and each can be brought back. */}
      {view.state === 'ready' && setAside.length > 0 && (
        <section aria-labelledby="set-aside-heading" className="flex flex-col gap-2">
          <h2 id="set-aside-heading" className="text-2xl">
            {SET_ASIDE_HEADING}
          </h2>
          <p className="text-muted-ink">{SET_ASIDE_HELP}</p>
          <ul aria-label={SET_ASIDE_HEADING} className="flex flex-col gap-2">
            {setAside.map((career) => (
              <li key={career.careerId} className="flex flex-wrap items-center gap-4">
                <span>{career.title}</span>
                <button type="button" onClick={() => bringBack(career)} className={markClass} disabled={saving}
                  aria-label={`${SHOW_AGAIN}: ${career.title}`}>
                  {SHOW_AGAIN}
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* Decision 83: the third list, after the first. A student who has not taken the check is invited to; nothing else is said. */}
      {view.state === 'ready' && linked.state !== 'idle' && (
        <section aria-labelledby="linked-heading" className="flex flex-col gap-4">
          <div className="flex max-w-2xl flex-col gap-2">
            <h2 id="linked-heading" className="text-2xl">
              {LIST_HEADING}
            </h2>
            {linked.state === 'ready' && (
              <div className="flex flex-wrap items-center gap-4">
                <p className="text-muted-ink">{listSubtitle(dayOf(linked.takenAt), linked.ordered)}</p>
                <Link to="/interests" state={{ back: '/recommendations', done: '/recommendations' }} className={retakeClass}>
                  {TAKE_AGAIN}
                </Link>
              </div>
            )}
            {linked.state === 'none' && (
              <div className="flex flex-wrap items-center gap-4">
                <p className="text-muted-ink">{LIST_INVITATION}</p>
                <Link to="/interests" state={{ back: '/recommendations', done: '/recommendations' }} className={retakeClass}>
                  {PANEL_TAKE}
                </Link>
              </div>
            )}
          </div>
          {linked.state === 'loading' && (
            <p role="status" className="text-muted-ink">
              {LIST_LOADING}
            </p>
          )}
          {linked.state === 'failed' && <ErrorMessage>{linked.error}</ErrorMessage>}
          {linked.state === 'ready' && linkedHere.length === 0 && <p className="text-muted-ink">{LIST_NONE}</p>}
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
      {view.state === 'ready' && close.state !== 'idle' && close.state !== 'none' && (
        <section aria-labelledby="close-heading" className="flex flex-col gap-4">
          <div className="flex max-w-2xl flex-col gap-2">
            <h2 id="close-heading" className="text-2xl">
              {CLOSE_HEADING}
            </h2>
            <p className="text-muted-ink">{CLOSE_SUBTITLE}</p>
          </div>
          {close.state === 'loading' && (
            <p role="status" className="text-muted-ink">
              {CLOSE_LOADING}
            </p>
          )}
          {close.state === 'failed' && <ErrorMessage>{close.error}</ErrorMessage>}
          {close.state === 'ready' && closer.length === 0 && <p className="text-muted-ink">{CLOSE_NONE}</p>}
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

const retakeClass = 'rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg'
// At least 44 px tall, as every tap target on a phone (v2 plan 6.13).
const markClass =
  'min-h-11 rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg aria-pressed:bg-tint ' +
  'disabled:cursor-wait disabled:opacity-60'

// Decision 94 option 6: the two parts written on a tap, once; the skills not shown and the route come from the record, not the model.
function CareerExplanation({ career }) {
  const [state, setState] = useState({ state: 'closed', body: null, error: null })
  const regionId = `explain-${career.careerId}`

  function show() {
    if (state.state === 'ready') {
      setState((current) => ({ ...current, state: 'hidden' }))
      return
    }
    if (state.state === 'hidden') {
      setState((current) => ({ ...current, state: 'ready' }))
      return
    }
    if (state.state === 'loading') {
      return
    }
    setState({ state: 'loading', body: null, error: null })
    explainCareer(career.careerId)
      .then((body) => setState({ state: 'ready', body, error: null }))
      .catch((failure) => setState({ state: 'failed', body: null, error: describe(failure) }))
  }

  return (
    <div className="flex flex-col gap-2">
      <button type="button" onClick={show} aria-expanded={state.state === 'ready'} aria-controls={regionId}
        className="min-h-11 self-start py-2 text-left font-semibold text-primary underline-offset-4 hover:underline">
        {WHY_HEADING}
      </button>
      <div id={regionId}>
        {state.state === 'loading' && (
          <p role="status" className="text-muted-ink">
            {EXPLAIN_LOADING}
          </p>
        )}
        {state.state === 'failed' && <ErrorMessage>{state.error}</ErrorMessage>}
        {state.state === 'ready' && state.body && (
          <div className="flex flex-col gap-3 rounded-lg bg-tint px-4 py-3">
            <p>{state.body.why}</p>
            <h4 className="font-semibold">{TAKE_HEADING}</h4>
            <p>{state.body.whatItTakes}</p>
            {state.body.skillsNotShown.length > 0 && (
              <div className="flex flex-col gap-2">
                <p className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{NOT_SHOWN_LABEL}</p>
                <SkillChips skills={state.body.skillsNotShown} label={NOT_SHOWN_LABEL} />
              </div>
            )}
            <p className="text-sm text-muted-ink">{EXPLAIN_SOURCE}</p>
          </div>
        )}
      </div>
    </div>
  )
}

// Decision 94 option 5: "Interested" toggles; "Not for me" sets the career aside. Shown only when the student's memory is on.
function CareerMarks({ career, mark, onMark, saving }) {
  return (
    <div className="flex flex-col gap-2">
      <p className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{MARKS_LABEL}</p>
      <div className="flex flex-wrap gap-4">
        <button type="button" aria-pressed={mark === 'interested'} className={markClass} disabled={saving}
          onClick={() => onMark(career, mark === 'interested' ? null : 'interested')}>
          {INTERESTED}
        </button>
        <button type="button" className={markClass} disabled={saving} onClick={() => onMark(career, 'not-for-me')}>
          {NOT_FOR_ME}
        </button>
      </div>
      <p className="text-sm text-muted-ink">{MARKS_HELP}</p>
    </div>
  )
}

function SkillChips({ skills, label }) {
  return (
    <ul aria-label={label} className="flex flex-wrap gap-2">
      {skills.map((skill) => (
        <li key={skill} className="rounded-full bg-muted-bg px-4 py-2 text-ink">
          {skill}
        </li>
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
    <li className="rounded-2xl border border-border-tint bg-surface shadow-soft">
      <Level className="text-xl">
        <button
          type="button"
          id={toggleId}
          aria-expanded={isOpen}
          aria-controls={detailsId}
          onClick={() => onToggle(`${prefix}-${position}`)}
          className="flex w-full flex-col gap-4 rounded-2xl px-6 py-4 text-left transition duration-150 hover:bg-muted-bg"
        >
          {/* A fixed row, so the chevron stays at the right edge however long the title or industry is. */}
          <span className="flex w-full items-center gap-4">
            <span
              aria-hidden="true"
              className={`flex size-10 shrink-0 items-center justify-center rounded-full text-ink ${isOpen ? 'bg-secondary' : 'bg-muted-bg'}`}
            >
              {position}
            </span>
            <span className="flex min-w-0 grow flex-col">
              <span>{career.title}</span>
              <span className="font-body text-base font-normal text-muted-ink">{career.industry}</span>
            </span>
            <Chevron aria-hidden="true" className="size-6 shrink-0 text-primary" />
          </span>
          {/* A closed card shows its skills under its title, as drawn; an open one shows them in its body. */}
          {!isOpen && (
            <span className="flex flex-wrap gap-2 pl-14 font-body text-base font-normal">
              {career.requiredSkills.map((skill) => (
                <span key={skill} className="rounded-full bg-muted-bg px-4 py-2 text-ink">
                  {skill}
                </span>
              ))}
            </span>
          )}
        </button>
      </Level>

      {/* Decision 83(g)(5): the reason a career is on the interest list, built by rule; visible whether the card is open or not. */}
      {career.reason && <p className="px-6 pb-4 text-muted-ink">{career.reason}</p>}

      {isOpen && (
        <div id={detailsId} role="region" aria-labelledby={toggleId} className="flex flex-col gap-4 px-6 pb-6">
          <p>{career.description}</p>
          <div className="flex flex-col gap-2">
            <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{SKILLS_LABEL}</h3>
            <SkillChips skills={career.requiredSkills} label={SKILLS_LABEL} />
          </div>
          {career.knowledge?.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{KNOWLEDGE_LABEL}</h3>
              <SkillChips skills={career.knowledge} label={KNOWLEDGE_LABEL} />
            </div>
          )}
          {career.activities?.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{ACTIVITIES_LABEL}</h3>
              <ul aria-label={ACTIVITIES_LABEL} className="list-disc pl-6">
                {career.activities.map((activity) => (
                  <li key={activity}>{activity}</li>
                ))}
              </ul>
            </div>
          )}
          {career.tools?.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{TOOLS_LABEL}</h3>
              <SkillChips skills={career.tools} label={TOOLS_LABEL} />
            </div>
          )}
          <div className="flex flex-col gap-2">
            <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{ROUTES_LABEL}</h3>
            <p>{career.entryRoutes}</p>
          </div>
          {career.routeNotes.map((note) => (
            <p key={note} className="rounded-lg border-l-4 border-primary bg-tint px-4 py-2">
              {note}
            </p>
          ))}
          {explainable && <CareerExplanation career={career} />}
          {marking && onMark && <CareerMarks career={career} mark={mark} onMark={onMark} saving={saving} />}
          <div className="flex flex-wrap items-start justify-between gap-4 border-t border-border-tint pt-4">
            <div className="flex flex-wrap items-start gap-6">
              {/* Interview practice opens with this career chosen (G-c point 7, acceptance test 2): the career travels in router
                  state, not in the address, and the screen checks it against the active careers when it loads. */}
              <TextLink to="/interview" state={{ careerId: career.careerId }}>
                {PRACTISE_AN_INTERVIEW}
              </TextLink>
              {/* CV coaching opens with this career chosen. The career travels in router state, not in the address, and
                  the CV Review screen checks it against the active careers when it loads (RS1; G-b point 3). */}
              <TextLink to="/cv-coaching" state={{ careerId: career.careerId }}>
                {REVIEW_MY_CV}
              </TextLink>
            </div>
            {/* A new conversation holding an editable question; nothing is sent until the student presses Send. */}
            <TextLink to="/guidance" state={{ draft: chatQuestion(career.title) }}>
              {ASK_IN_CHAT}
            </TextLink>
          </div>
        </div>
      )}
    </li>
  )
}
