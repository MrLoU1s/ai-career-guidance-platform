import { useState } from 'react'

import {
  CARD_ACTIVITIES,
  CARD_COMPARISON,
  CARD_DIRECTIONS,
  CARD_DRAFT_COPIED,
  CARD_DRAFT_COPY,
  CARD_DRAFT_EDIT,
  CARD_NEAREST,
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
import { jobLabel } from '../jobLabel.js'
import { FACET_DECLINED, FACET_KEEP, FACET_KEPT } from '../interestText.js'
import { REMEMBERED, REMEMBER_BUTTON, REMEMBER_DECLINED, RULES_IN, RULES_OUT } from '../memoryText.js'
import { Link } from 'react-router'

import { Button, LabelChip } from './controls.jsx'
import { EntrySummary } from './EntrySummary.jsx'
import { KIND_OPTIONS, STATUS_BUTTON, STATUS_LABELS } from '../recordText.js'
import { reasonsLine } from '../recommendationsText.js'

// Cards under an answer (item A3): data the server built from its own records, drawn in the contract's tokens (design-system.md §8.2,
// item 4: the measure's full width, a grouped surface, no edge or shadow) and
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

const heading = 'text-footnote font-semibold text-text-secondary'
// A link inside a card: the action colour, with a 44 px target (design-system.md §2.3, §5).
const cardLink = 'inline-flex min-h-11 items-center self-start text-subhead font-semibold text-action underline-offset-4 hover:underline rounded-control active:bg-fill active:duration-0'

function CardLink({ to, state, children }) {
  return (
    <Link to={to} state={state} className={cardLink}>
      {children}
    </Link>
  )
}

function Chips({ items }) {
  return (
    <ul className="flex flex-wrap gap-2">
      {items.map((item) => (
        <LabelChip as="li" key={item}>
          {item}
        </LabelChip>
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
          <ul className="flex list-disc flex-col gap-1 pl-6">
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
        <p key={note} className="rounded-control bg-page px-4 py-2">
          {note}
        </p>
      ))}
      {fields.length > 0 && (
        <Labelled label={CARD_FIELDS}>
          <Chips items={fields} />
        </Labelled>
      )}
      {career.source?.title && (
        <p className="text-subhead text-text-secondary">
          {CARD_SOURCE}: {career.source.title}
        </p>
      )}
    </div>
  )
}

const cardFrame = 'flex flex-col gap-4 rounded-card bg-grouped p-4 text-body'

function RecommendationsCard({ items, directions, directionsNotice }) {
  const careers = Array.isArray(items) ? items : []
  const beyond = Array.isArray(directions) ? directions : []
  return (
    <section aria-label={CARD_RECOMMENDED} className={cardFrame}>
      <h3 className={heading}>{CARD_RECOMMENDED}</h3>
      <ol className="flex flex-col gap-2">
        {careers.map((career) => (
          <li key={career.careerId} className="rounded-control bg-page">
            <details>
              <summary className="flex min-h-11 cursor-pointer items-center gap-4 rounded-control px-4 py-2 active:bg-fill">
                <span aria-hidden="true" className="flex size-8 shrink-0 items-center justify-center rounded-full bg-grouped text-subhead font-semibold tabular-nums">
                  {career.rank}
                </span>
                <span className="flex min-w-0 grow flex-col">
                  <span className="font-semibold">{career.title}</span>
                  <span className="text-subhead text-text-secondary">{career.industry}</span>
                  {/* Decision 142: the kinds of work it shares with what the student wants; labels, never a number */}
                  {list(career.reasons).length > 0 && (
                    <span className="text-subhead text-text-secondary">{reasonsLine(list(career.reasons))}</span>
                  )}
                </span>
              </summary>
              <div className="flex flex-col gap-4 px-4 pb-4 pt-2">
                <CareerBody career={career} />
                <CardLink to="/cv" state={{ careerId: career.careerId }}>
                  {CARD_REVIEW_CV}
                </CardLink>
              </div>
            </details>
          </li>
        ))}
      </ol>
      {/* Decision 142: directions beyond the catalogue, the model's general knowledge, labelled by the notice the server sends */}
      {beyond.length > 0 && (
        <div className="flex flex-col gap-2">
          <h4 className={heading}>{CARD_DIRECTIONS}</h4>
          <ul className="flex flex-col gap-2">
            {beyond.map((direction) => (
              <li key={direction.title} className="flex flex-col gap-1 rounded-control bg-page px-4 py-3">
                <span className="font-semibold">{direction.title}</span>
                <span>{direction.why}</span>
                {list((direction.nearest ?? []).map((n) => n?.title)).length > 0 && (
                  <span className="text-subhead text-text-secondary">
                    {CARD_NEAREST}: {list((direction.nearest ?? []).map((n) => n?.title)).join(', ')}
                  </span>
                )}
              </li>
            ))}
          </ul>
          {directionsNotice && <p className="text-subhead text-text-secondary">{directionsNotice}</p>}
        </div>
      )}
    </section>
  )
}

/**
 * Decision 143(d): a draft the assistant wrote from the student's record, in a box the student edits, then copies. The edit stays on
 * the screen only (the message keeps the draft as it was written); nothing is sent by the platform.
 */
function DraftCard({ card }) {
  const [text, setText] = useState(typeof card.text === 'string' ? card.text : '')
  const [copied, setCopied] = useState(false)
  const id = `draft-${card.title ?? card.kind}`

  async function copy() {
    try {
      await navigator.clipboard.writeText(text)
      setCopied(true)
      setTimeout(() => setCopied(false), 2000)
    } catch {
      const box = document.getElementById(id)
      box?.focus()
      box?.select()
    }
  }

  const rows = Math.min(24, Math.max(6, text.split('\n').length + 1))
  return (
    <section aria-label={card.title ?? card.label} className={cardFrame}>
      <div className="flex flex-col">
        <h3 className={heading}>{card.label}</h3>
        {card.title && <p className="text-headline font-semibold">{card.title}</p>}
      </div>
      <label htmlFor={id} className="text-subhead text-text-secondary">
        {CARD_DRAFT_EDIT}
      </label>
      <textarea
        id={id}
        value={text}
        rows={rows}
        onChange={(event) => setText(event.target.value)}
        className="w-full rounded-control border border-separator bg-page px-4 py-3 text-body text-text focus:outline-2 focus:outline-action"
      />
      <div className="flex flex-wrap items-center gap-3">
        <Button kind="secondary-on-grouped" onClick={copy}>
          {copied ? CARD_DRAFT_COPIED : CARD_DRAFT_COPY}
        </Button>
      </div>
      {card.notice && <p className="text-subhead text-text-secondary">{card.notice}</p>}
    </section>
  )
}

function FactsCard({ card }) {
  return (
    <section aria-label={card.title} className={cardFrame}>
      <div className="flex flex-col">
        <h3 className="text-title-3 font-semibold">{card.title}</h3>
        {card.industry && <p className="text-subhead text-text-secondary">{card.industry}</p>}
      </div>
      <CareerBody career={card} />
      <CardLink to="/cv" state={{ careerId: card.careerId }}>
        {CARD_REVIEW_CV}
      </CardLink>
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
          <article key={career.careerId} aria-label={career.title} className="flex flex-col gap-4 rounded-control bg-page p-4">
            <h4 className="text-headline font-semibold">{career.title}</h4>
            {career.industry && <p className="text-subhead text-text-secondary">{career.industry}</p>}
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
          {CARD_REVIEW_FOR} {card.jobTitle ? jobLabel(card.jobTitle) : card.careerTitle}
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
        <CardLink to={`/cv/${card.coachingRunId}`}>{CARD_OPEN_REVIEW}</CardLink>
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
      <p className="text-headline font-semibold">{card.prompt}</p>
      {remember && card.rulesOut?.length > 0 && (
        <p className="text-subhead">{RULES_OUT}{card.rulesOut.map((career) => career.title).join(', ')}</p>
      )}
      {card.action === 'ADD_RECORD_ENTRY' && card.entry && (
        <div className="text-subhead">
          <p>{KIND_OPTIONS[card.entry.kind] ?? card.entry.kind}{card.entry.status ? ` · ${STATUS_LABELS[card.entry.status]}` : ''}</p>
          <EntrySummary entry={card.entry} />
        </div>
      )}
      {remember && card.rulesIn?.length > 0 && (
        <p className="text-subhead">{RULES_IN}{card.rulesIn.map((career) => career.title).join(', ')}</p>
      )}
      {!done && (
        <div className="flex flex-wrap gap-2">
          <Button kind="secondary-on-grouped" onClick={add} busy={state.status === 'saving'} disabled={!onConfirm}>
            {state.status === 'saving'
              ? CONFIRM_SAVING
              : remember
                ? REMEMBER_BUTTON
                : facet
                  ? FACET_KEEP
                  : card.action === 'SET_PROJECT_STATUS'
                    ? STATUS_BUTTON
                    : CONFIRM_ADD}
          </Button>
          <Button kind="secondary-on-grouped" onClick={() => setState({ status: 'declined', error: null })} disabled={state.status === 'saving'}>
            {CONFIRM_NO}
          </Button>
        </div>
      )}
      <div aria-live="polite" className="text-subhead">
        {state.status === 'added' && <p>{remember ? REMEMBERED : facet ? FACET_KEPT : CONFIRM_ADDED}</p>}
        {state.status === 'already' && <p>{CONFIRM_ALREADY}</p>}
        {state.status === 'declined' && <p>{remember ? REMEMBER_DECLINED : facet ? FACET_DECLINED : CONFIRM_DECLINED}</p>}
        {state.error && (
          <p role="alert" className="text-danger">
            {state.error}
          </p>
        )}
      </div>
    </section>
  )
}

/** The cards of one message, in the order the server gave them. */
export function Cards({ cards = [], onConfirm }) {
  return cards.map((card, index) => {
    switch (card?.type) {
      case 'RECOMMENDATIONS':
        return <RecommendationsCard key={index} items={card.items} directions={card.directions} directionsNotice={card.directionsNotice} />
      case 'DRAFT':
        return <DraftCard key={index} card={card} />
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
