import { useState } from 'react'

import {
  CARD_ACTIVITIES,
  CARD_COMPARISON,
  CARD_FIELDS,
  CARD_KNOWLEDGE,
  CARD_TOOLS,
  CARD_LAST_REVIEW,
  CARD_NOT_SHOWN,
  CARD_OPEN_REVIEW,
  CARD_RECOMMENDED,
  CARD_REVIEW_CV,
  CARD_REVIEW_FOR,
  CARD_ROUTES,
  CARD_SHOWN,
  CARD_SKILLS,
  CARD_SOURCE,
  CONFIRM_ADD,
  CONFIRM_ADDED,
  CONFIRM_ALREADY,
  CONFIRM_DECLINED,
  CONFIRM_NO,
  CONFIRM_SAVING,
} from '../chat/copy.js'
import { describe } from '../errors.js'
import { FACET_DECLINED, FACET_KEEP, FACET_KEPT } from '../interestText.js'
import { REMEMBERED, REMEMBER_BUTTON, REMEMBER_DECLINED, RULES_IN, RULES_OUT } from '../memoryText.js'
import { ErrorMessage, TextLink, secondaryButtonClass } from './ui.jsx'
import { EntrySummary } from './EntrySummary.jsx'
import { KIND_OPTIONS, STATUS_BUTTON, STATUS_LABELS } from '../recordText.js'

// Cards under an answer (item A3): data the server built from its own records, drawn here in the design system's tokens and
// never as prose. A recommendation card shows what the Recommendations screen shows and no more: no score, percentage, label
// or reason for the match (FR-04's non-outputs hold in chat). A card of a type this version does not know shows nothing.

// The changes to the profile a card may offer; a card with any other action is not drawn.
// REMEMBER keeps a note in the student's own words (item M3), through the memory endpoint rather than the profile; KEEP_FACET keeps
// a line about the work the student enjoys (Decision 95(f)), through the interest check's facets endpoint.
// ADD_RECORD_ENTRY and SET_PROJECT_STATUS change the student's record (FR-13), through its own endpoints, on the press only.
const OFFERS = [
  'ADD_SKILLS',
  'ADD_INTERESTS',
  'SET_PROGRAMME',
  'SET_ROUTES',
  'SET_ASPIRATION',
  'REMEMBER',
  'KEEP_FACET',
  'ADD_RECORD_ENTRY',
  'SET_PROJECT_STATUS',
]

const list = (value) => (Array.isArray(value) ? value.filter((item) => typeof item === 'string') : [])

const heading = 'text-sm font-semibold uppercase tracking-wide text-muted-ink'

function Chips({ items }) {
  return (
    <ul className="flex flex-wrap gap-2">
      {items.map((item) => (
        <li key={item} className="rounded-full bg-muted-bg px-4 py-1 text-ink">
          {item}
        </li>
      ))}
    </ul>
  )
}

function Labelled({ label, children }) {
  return (
    <div className="flex flex-col gap-2">
      <h4 className={heading}>{label}</h4>
      {children}
    </div>
  )
}

/** The record's own fields for one career, as the Recommendations screen lays them out. */
function CareerBody({ career }) {
  const skills = list(career.requiredSkills)
  // Decision 98, D2: the career facts the assistant reads name them one way, the Recommendations screen's cards the other
  const knowledge = list(career.knowledge ?? career.knowledgeAreas)
  const activities = list(career.activities ?? career.workActivities)
  const tools = list(career.tools ?? career.toolsAndTechnology)
  const fields = list(career.relatedFields)
  const notes = list(career.routeNotes)
  return (
    <div className="flex flex-col gap-4">
      {career.description && <p>{career.description}</p>}
      {skills.length > 0 && (
        <Labelled label={CARD_SKILLS}>
          <Chips items={skills} />
        </Labelled>
      )}
      {knowledge.length > 0 && (
        <Labelled label={CARD_KNOWLEDGE}>
          <Chips items={knowledge} />
        </Labelled>
      )}
      {activities.length > 0 && (
        <Labelled label={CARD_ACTIVITIES}>
          <ul className="list-disc pl-6">
            {activities.map((activity) => (
              <li key={activity}>{activity}</li>
            ))}
          </ul>
        </Labelled>
      )}
      {tools.length > 0 && (
        <Labelled label={CARD_TOOLS}>
          <Chips items={tools} />
        </Labelled>
      )}
      {career.entryRoutes && (
        <Labelled label={CARD_ROUTES}>
          <p>{career.entryRoutes}</p>
        </Labelled>
      )}
      {notes.map((note) => (
        <p key={note} className="rounded-lg border-l-4 border-primary bg-tint px-4 py-2">
          {note}
        </p>
      ))}
      {fields.length > 0 && (
        <Labelled label={CARD_FIELDS}>
          <Chips items={fields} />
        </Labelled>
      )}
      {career.source?.title && (
        <p className="text-muted-ink">
          {CARD_SOURCE}: {career.source.title}
        </p>
      )}
    </div>
  )
}

const cardFrame = 'flex flex-col gap-4 rounded-2xl border border-border-tint bg-tint p-4'

function RecommendationsCard({ items }) {
  const careers = Array.isArray(items) ? items : []
  return (
    <section aria-label={CARD_RECOMMENDED} className={cardFrame}>
      <h3 className={heading}>{CARD_RECOMMENDED}</h3>
      <ol className="flex flex-col gap-2">
        {careers.map((career) => (
          <li key={career.careerId} className="rounded-xl border border-border-tint bg-surface">
            <details>
              <summary className="flex cursor-pointer items-center gap-4 rounded-xl px-4 py-2 transition duration-150 hover:bg-muted-bg">
                <span aria-hidden="true" className="flex size-8 shrink-0 items-center justify-center rounded-full bg-muted-bg">
                  {career.rank}
                </span>
                <span className="flex min-w-0 grow flex-col">
                  <span className="font-semibold">{career.title}</span>
                  <span className="text-muted-ink">{career.industry}</span>
                </span>
              </summary>
              <div className="flex flex-col gap-4 px-4 pb-4 pt-2">
                <CareerBody career={career} />
                <TextLink to="/cv-coaching" state={{ careerId: career.careerId }}>
                  {CARD_REVIEW_CV}
                </TextLink>
              </div>
            </details>
          </li>
        ))}
      </ol>
    </section>
  )
}

function FactsCard({ card }) {
  return (
    <section aria-label={card.title} className={cardFrame}>
      <h3 className="text-xl">{card.title}</h3>
      {card.industry && <p className="text-muted-ink">{card.industry}</p>}
      <CareerBody career={card} />
      <TextLink to="/cv-coaching" state={{ careerId: card.careerId }}>
        {CARD_REVIEW_CV}
      </TextLink>
    </section>
  )
}

function ComparisonCard({ careers }) {
  const both = Array.isArray(careers) ? careers : []
  return (
    <section aria-label={CARD_COMPARISON} className={cardFrame}>
      <h3 className={heading}>{CARD_COMPARISON}</h3>
      <div className="grid gap-4 md:grid-cols-2">
        {both.map((career) => (
          <article key={career.careerId} aria-label={career.title} className="flex flex-col gap-4 rounded-xl border border-border-tint bg-surface p-4">
            <h4 className="text-lg font-semibold">{career.title}</h4>
            {career.industry && <p className="text-muted-ink">{career.industry}</p>}
            <CareerBody career={career} />
          </article>
        ))}
      </div>
    </section>
  )
}

function LastReviewCard({ card }) {
  const shown = list(card.shownSkills)
  const notShown = list(card.notShownSkills)
  return (
    <section aria-label={CARD_LAST_REVIEW} className={cardFrame}>
      <h3 className={heading}>{CARD_LAST_REVIEW}</h3>
      {(card.jobTitle || card.careerTitle) && (
        <p>
          {CARD_REVIEW_FOR} {card.jobTitle ?? card.careerTitle}
        </p>
      )}
      {shown.length > 0 && (
        <Labelled label={CARD_SHOWN}>
          <Chips items={shown} />
        </Labelled>
      )}
      {notShown.length > 0 && (
        <Labelled label={CARD_NOT_SHOWN}>
          <Chips items={notShown} />
        </Labelled>
      )}
      {card.coachingRunId !== undefined && (
        <TextLink to={`/cv-coaching/${card.coachingRunId}`}>{CARD_OPEN_REVIEW}</TextLink>
      )}
    </section>
  )
}

/**
 * A profile change the assistant offers (items A1e, G1, G2). Pressing Add asks the screen to make the change through the Profile
 * endpoint; pressing "No thanks" does nothing to the profile. Neither is remembered: a reopened conversation offers it again,
 * and adding a skill the profile already has changes nothing.
 */
function ConfirmCard({ card, onConfirm }) {
  const [state, setState] = useState({ status: 'idle', error: null })

  async function add() {
    setState({ status: 'saving', error: null })
    try {
      const result = await onConfirm(card)
      setState({ status: result === 'already' ? 'already' : 'added', error: null })
    } catch (error) {
      setState({ status: 'idle', error: describe(error) })
    }
  }

  const done = ['added', 'already', 'declined'].includes(state.status)
  const remember = card.action === 'REMEMBER'
  const facet = card.action === 'KEEP_FACET'
  return (
    <section aria-label={card.prompt} className={cardFrame}>
      <p className="font-semibold">{card.prompt}</p>
      {remember && card.rulesOut?.length > 0 && (
        <p className="text-sm">{RULES_OUT}{card.rulesOut.map((career) => career.title).join(', ')}</p>
      )}
      {card.action === 'ADD_RECORD_ENTRY' && card.entry && (
        <div className="text-sm">
          <p>{KIND_OPTIONS[card.entry.kind] ?? card.entry.kind}{card.entry.status ? ` · ${STATUS_LABELS[card.entry.status]}` : ''}</p>
          <EntrySummary entry={card.entry} />
        </div>
      )}
      {remember && card.rulesIn?.length > 0 && (
        <p className="text-sm">{RULES_IN}{card.rulesIn.map((career) => career.title).join(', ')}</p>
      )}
      {!done && (
        <div className="flex flex-wrap gap-2">
          <button type="button" onClick={add} disabled={state.status === 'saving' || !onConfirm} className={secondaryButtonClass}>
            {state.status === 'saving'
              ? CONFIRM_SAVING
              : remember
                ? REMEMBER_BUTTON
                : facet
                  ? FACET_KEEP
                  : card.action === 'SET_PROJECT_STATUS'
                    ? STATUS_BUTTON
                    : CONFIRM_ADD}
          </button>
          <button
            type="button"
            onClick={() => setState({ status: 'declined', error: null })}
            disabled={state.status === 'saving'}
            className={secondaryButtonClass}
          >
            {CONFIRM_NO}
          </button>
        </div>
      )}
      <div aria-live="polite">
        {state.status === 'added' && <p>{remember ? REMEMBERED : facet ? FACET_KEPT : CONFIRM_ADDED}</p>}
        {state.status === 'already' && <p>{CONFIRM_ALREADY}</p>}
        {state.status === 'declined' && <p>{remember ? REMEMBER_DECLINED : facet ? FACET_DECLINED : CONFIRM_DECLINED}</p>}
        <ErrorMessage>{state.error}</ErrorMessage>
      </div>
    </section>
  )
}

/** The cards of one message, in the order the server gave them. */
export function Cards({ cards = [], onConfirm }) {
  return cards.map((card, index) => {
    switch (card?.type) {
      case 'RECOMMENDATIONS':
        return <RecommendationsCard key={index} items={card.items} />
      case 'CAREER_FACTS':
        return <FactsCard key={index} card={card} />
      case 'COMPARISON':
        return <ComparisonCard key={index} careers={card.careers} />
      case 'LAST_CV_REVIEW':
        return <LastReviewCard key={index} card={card} />
      case 'CONFIRM':
        return OFFERS.includes(card.action) ? <ConfirmCard key={index} card={card} onConfirm={onConfirm} /> : null
      default:
        return null
    }
  })
}
