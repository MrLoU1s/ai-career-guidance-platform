import { useEffect, useRef, useState } from 'react'
import { ChevronDown, ChevronUp, SquarePen } from 'lucide-react'
import { Link } from 'react-router'

import { recommend } from '../api.js'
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
  const [open, setOpen] = useState(() => new Set([1]))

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
      .then((body) => setView({ state: 'ready', results: body.results, error: null, status: null }))
      .catch((failure) =>
        setView({ state: 'failed', results: [], error: describe(failure), status: failure?.status ?? null }),
      )
  }, [])

  function toggle(rank) {
    setOpen((current) => {
      const next = new Set(current)
      if (next.has(rank)) {
        next.delete(rank)
      } else {
        next.add(rank)
      }
      return next
    })
  }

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
            <CareerCard key={career.careerId} career={career} isOpen={open.has(career.rank)} onToggle={toggle} />
          ))}
        </ol>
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

function CareerCard({ career, isOpen, onToggle }) {
  const toggleId = `career-${career.rank}-toggle`
  const detailsId = `career-${career.rank}-details`
  const Chevron = isOpen ? ChevronUp : ChevronDown

  return (
    <li className="rounded-2xl border border-border-tint bg-surface shadow-soft">
      <h2 className="text-xl">
        <button
          type="button"
          id={toggleId}
          aria-expanded={isOpen}
          aria-controls={detailsId}
          onClick={() => onToggle(career.rank)}
          className="flex w-full flex-col gap-4 rounded-2xl px-6 py-4 text-left transition duration-150 hover:bg-muted-bg"
        >
          {/* A fixed row, so the chevron stays at the right edge however long the title or industry is. */}
          <span className="flex w-full items-center gap-4">
            <span
              aria-hidden="true"
              className={`flex size-10 shrink-0 items-center justify-center rounded-full text-ink ${isOpen ? 'bg-secondary' : 'bg-muted-bg'}`}
            >
              {career.rank}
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
      </h2>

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
