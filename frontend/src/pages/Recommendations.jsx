import { useEffect, useRef, useState } from 'react'
import { ChevronDown, ChevronUp, SquarePen } from 'lucide-react'
import { Link } from 'react-router'

import { recommend, recommendCloseToNote } from '../api.js'
import { CLOSE_HEADING, CLOSE_LOADING, CLOSE_NONE, CLOSE_SUBTITLE } from '../aspiration.js'
import { ErrorMessage, Notice, TextLink, primaryActionClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  ASK_IN_CHAT,
  EDIT_PROFILE,
  HEADING_WHILE_WAITING,
  LOADING,
  PRACTISE_AN_INTERVIEW,
  REVIEW_MY_CV,
  ROUTES_LABEL,
  SKILLS_LABEL,
  SUBTITLE,
  chatQuestion,
  heading,
} from '../recommendationsText.js'

// FR-04 / UC-04, screen S10 (Figure 4.12). Opening the screen is the request: the server ranks the stored profile,
// stores the result and sends back the careers in rank order. Each card shows the career's own fields and any route
// notes, exactly as sent. There is no score, percentage, label or explanation to show, because the server sends none
// (FR-04 Not output), and no save control, history, filter, sort or refresh: no requirement covers one. A new visit is
// a new request.
export function Recommendations() {
  const [view, setView] = useState({ state: 'loading', results: [], error: null, status: null })
  // The first card is open on arrival, as drawn; each card then opens and closes on its own.
  const [open, setOpen] = useState(() => new Set(['career-1']))
  // Decision 73: careers close to the note the student kept, asked for once the main list is shown. 'none' is a student with no note.
  const [close, setClose] = useState({ state: 'idle', results: [], error: null })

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
        setView({ state: 'ready', results: body.results, error: null, status: null })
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
        setView({ state: 'failed', results: [], error: describe(failure), status: failure?.status ?? null }),
      )
  }, [])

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

  // The second list adds careers; one the first list already shows is not repeated, and the rest are numbered from 1.
  const shown = new Set(view.results.map((career) => career.careerId))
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

      {view.state === 'ready' && (
        <ol aria-label="Careers in rank order" className="flex flex-col gap-4">
          {view.results.map((career) => (
            <CareerCard key={career.careerId} career={career} position={career.rank} prefix="career"
              isOpen={open.has(`career-${career.rank}`)} onToggle={toggle} />
          ))}
        </ol>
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
function CareerCard({ career, position, prefix, level: Level = 'h2', isOpen, onToggle }) {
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

      {isOpen && (
        <div id={detailsId} role="region" aria-labelledby={toggleId} className="flex flex-col gap-4 px-6 pb-6">
          <p>{career.description}</p>
          <div className="flex flex-col gap-2">
            <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{SKILLS_LABEL}</h3>
            <SkillChips skills={career.requiredSkills} label={SKILLS_LABEL} />
          </div>
          <div className="flex flex-col gap-2">
            <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{ROUTES_LABEL}</h3>
            <p>{career.entryRoutes}</p>
          </div>
          {career.routeNotes.map((note) => (
            <p key={note} className="rounded-lg border-l-4 border-primary bg-tint px-4 py-2">
              {note}
            </p>
          ))}
          <div className="flex flex-wrap items-start justify-between gap-4 border-t border-border-tint pt-4">
            <div className="flex flex-wrap items-start gap-6">
              {/* Interview practice opens with this career chosen (G-c point 7, acceptance test 2): the career travels in router
                  state, not in the address, and the screen checks it against the active careers when it loads. */}
              <TextLink to="/interview" state={{ careerId: career.careerId }}>
                {PRACTISE_AN_INTERVIEW}
              </TextLink>
              {/* The CV review opens with this career chosen. The career travels in router state, not in the address, and
                  the CV Review screen checks it against the active careers when it loads (RS1; G-b point 3). */}
              <TextLink to="/cv-review" state={{ careerId: career.careerId }}>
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
