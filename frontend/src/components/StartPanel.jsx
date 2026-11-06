import { useEffect, useState } from 'react'
import { ChevronRight } from 'lucide-react'
import { Link } from 'react-router'

import { getMemory, getNextStep, listCoachingRuns, listInterviews } from '../api.js'
import { destinationOf } from '../chat/actions.js'
import { FILL_IN_FORM, LEFT_OFF_COACHING, LEFT_OFF_HEADING, LEFT_OFF_INTERESTED, LEFT_OFF_PRACTICE, NEXT_STEP_HEADING } from '../chat/copy.js'
import { FLOWS } from '../chat/flows.js'
import { formatWhen } from '../coachingText.js'
import { STATUS_TAG } from '../interviewText.js'
import { jobLabel } from '../jobLabel.js'
import { CAREERS, PROFILE, coachingRunPath, interviewPath } from '../routes.js'
import { Button, buttonClass } from './controls.jsx'

/** The newest of a list of things with a creation time (the server lists them newest first; this does not depend on it). */
const newest = (items) =>
  [...(items ?? [])].sort((a, b) => Date.parse(b.createdAt ?? 0) - Date.parse(a.createdAt ?? 0))[0] ?? null

/** "Interested in Software Engineer" is how memory keeps a career marked Interested (MemoryStore.CareerMark); the careers are what follows. */
const INTERESTED_LEAD = 'Interested in '
const interestedCareers = (notes) =>
  (Array.isArray(notes) ? notes : [])
    .filter((note) => !note.pending && note.status !== 'RETIRED' && typeof note.content === 'string' && note.content.startsWith(INTERESTED_LEAD))
    .map((note) => note.content.slice(INTERESTED_LEAD.length))

/** One line of "Continue where you left off": a link of at least 44 px, its label over what it points to. */
function Row({ to, label, children }) {
  return (
    <li>
      <Link
        to={to}
        className="flex min-h-11 items-center gap-4 rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
      >
        <span className="flex min-w-0 grow flex-col">
          <span className="text-footnote text-text-secondary">{label}</span>
          <span className="text-subhead wrap-anywhere">{children}</span>
        </span>
        <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      </Link>
    </li>
  )
}

/**
 * What the empty assistant holds in place of the Dashboard (T-02, DB-1, K-30; Decision 112(c); design-system.md §19): the one thing to do
 * next, by the server's rules (the first-run start of a profile, a conversation or a screen), and, "Continue where you left off", the
 * student's latest CV coaching, latest practice and the careers they marked Interested. Nothing is stored for it: it reads what the other
 * screens already hold, each read on its own, so one that fails leaves only its line out; with nothing to show it shows nothing.
 *
 * @param onStart begins a flow the server named (the assistant's own `start`)
 * @param middle what stands between the next step and "Continue where you left off": the questions to start with, which are the screen's
 *   purpose and so come before what the student left (design-system.md §23)
 */
export function StartPanel({ onStart, middle = null }) {
  const [next, setNext] = useState(null)
  const [run, setRun] = useState(null)
  const [session, setSession] = useState(null)
  const [interested, setInterested] = useState([])
  const [starting, setStarting] = useState(false)

  useEffect(() => {
    let current = true
    getNextStep()
      .then((found) => current && setNext(found?.step ?? null))
      .catch(() => {})
    listCoachingRuns()
      .then((runs) => current && setRun(newest(runs)))
      .catch(() => {})
    listInterviews()
      .then((list) => current && setSession(newest(list?.sessions)))
      .catch(() => {})
    getMemory()
      .then((memory) => current && setInterested(interestedCareers(memory?.notes)))
      .catch(() => {})
    return () => {
      current = false
    }
  }, [])

  // A first welcome (item J1): a profile still to set up is offered as a short conversation, with the form as the alternative.
  const startsFlow = next?.kind === 'START' && typeof next.label === 'string' && Object.hasOwn(FLOWS, next.target)
  const suggestion = next === null || startsFlow ? null : destinationOf(next)
  const resumes = run !== null || session !== null || interested.length > 0

  return (
    <>
      {startsFlow && (
        <section aria-label={NEXT_STEP_HEADING} className="flex flex-col gap-3 rounded-card bg-grouped p-4">
          <h2 className="text-subhead font-semibold text-text-secondary">{NEXT_STEP_HEADING}</h2>
          <div className="flex flex-wrap items-center gap-4">
            <Button
              onClick={async () => {
                setStarting(true)
                try {
                  await onStart(next)
                } finally {
                  setStarting(false)
                }
              }}
              busy={starting}
            >
              {next.label}
            </Button>
            <Link to={PROFILE} className={buttonClass('plain')}>
              {FILL_IN_FORM}
            </Link>
          </div>
        </section>
      )}
      {suggestion !== null && (
        <section aria-label={NEXT_STEP_HEADING} className="flex flex-col gap-1 rounded-card bg-grouped p-4">
          <h2 className="text-subhead font-semibold text-text-secondary">{NEXT_STEP_HEADING}</h2>
          <Link
            {...suggestion}
            className="flex min-h-11 items-center gap-4 rounded-control font-semibold text-action transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
          >
            <span className="grow">{next.label}</span>
            <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
          </Link>
        </section>
      )}
      {middle}
      {resumes && (
        <section aria-label={LEFT_OFF_HEADING} className="flex flex-col gap-1 rounded-card bg-grouped py-3">
          <h2 className="px-4 text-subhead font-semibold text-text-secondary">{LEFT_OFF_HEADING}</h2>
          <ul className="flex flex-col">
            {run !== null && (
              <Row to={coachingRunPath(run.coachingRunId)} label={LEFT_OFF_COACHING}>
                {[formatWhen(run.createdAt), run.jobTitle ? jobLabel(run.jobTitle) : null, run.career?.title].filter(Boolean).join(' · ')}
              </Row>
            )}
            {session !== null && (
              <Row to={interviewPath(session.interviewSessionId)} label={LEFT_OFF_PRACTICE}>
                {[session.career?.title, formatWhen(session.createdAt), STATUS_TAG[session.status]].filter(Boolean).join(' · ')}
              </Row>
            )}
            {interested.length > 0 && (
              <Row to={CAREERS} label={LEFT_OFF_INTERESTED}>
                {interested.join(', ')}
              </Row>
            )}
          </ul>
        </section>
      )}
    </>
  )
}
