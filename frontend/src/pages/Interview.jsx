import { useEffect, useState } from 'react'
import { ClipboardList } from 'lucide-react'
import { Link, useLocation, useNavigate } from 'react-router'

import { listCareers, listInterviews, startInterview } from '../api.js'
import { ErrorMessage, PrimaryButton, inputClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  CAREER_LABEL,
  CHOOSE_CAREER,
  EXAMPLE_KINDS,
  EXAMPLE_KIND_LABEL,
  FINISHED_TAG,
  HEADING,
  INTRO,
  LOADING_CAREERS,
  LOADING_SESSIONS,
  NO_CAREERS,
  NO_SESSIONS,
  PAST_SESSIONS,
  START,
  STARTING,
  sessionLabel,
} from '../interviewText.js'

const started = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})

// FR-06 / UC-06 (item G3). The student chooses one of the active careers and starts a practice interview for it; no career means
// no session, and the career is chosen from the dataset, never typed. A recommendation, or a button in the chat, arrives with a
// career in router state and has it chosen here, as the CV Review screen does: it is dropped at once so that a reload does not
// choose it again, and it is checked against the active careers once they are loaded. Below are the student's own sessions, each a
// link to its screen; they are listed here and not in Guidance. There is no score, grade or readiness anywhere on this screen.
export function Interview() {
  const location = useLocation()
  const navigate = useNavigate()
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  const [careerId, setCareerId] = useState('')
  const [exampleKind, setExampleKind] = useState('')
  const [careers, setCareers] = useState({ state: 'loading', items: [], error: null })
  const [sessions, setSessions] = useState({ state: 'loading', items: [], error: null })
  const [starting, setStarting] = useState(false)
  const [alert, setAlert] = useState(null)

  useEffect(() => {
    if (location.state?.careerId !== undefined) {
      navigate(location.pathname, { replace: true, state: null })
    }
  }, [location.state, location.pathname, navigate])

  // A career asked for that is not on the list (unknown, or retired since) leaves nothing chosen.
  useEffect(() => {
    let current = true
    listCareers()
      .then((items) => {
        if (!current) {
          return
        }
        setCareers({ state: 'ready', items, error: null })
        if (requestedCareer !== null && items.some((career) => career.careerId === requestedCareer)) {
          setCareerId(requestedCareer)
        }
      })
      .catch((error) => current && setCareers({ state: 'failed', items: [], error: describe(error) }))
    return () => {
      current = false
    }
  }, [requestedCareer])

  useEffect(() => {
    let current = true
    listInterviews()
      .then((items) => current && setSessions({ state: 'ready', items, error: null }))
      .catch((error) => current && setSessions({ state: 'failed', items: [], error: describe(error) }))
    return () => {
      current = false
    }
  }, [])

  async function begin(event) {
    event.preventDefault()
    if (careerId === '' || starting) {
      return
    }
    setAlert(null)
    setStarting(true)
    try {
      const created = await startInterview(careerId, exampleKind)
      navigate(`/interview/${created.conversationId}`)
    } catch (error) {
      setAlert(describe(error))
      setStarting(false)
    }
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-2xl flex-col gap-2">
        <h1 className="flex items-center gap-2 text-3xl">
          <ClipboardList aria-hidden="true" className="size-8 text-primary" />
          {HEADING}
        </h1>
        <p className="text-muted-ink">{INTRO}</p>
      </div>

      <form
        onSubmit={begin}
        className="flex max-w-2xl flex-col gap-6 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
      >
        <ErrorMessage>{alert ?? careers.error}</ErrorMessage>
        <div className="flex flex-col gap-2">
          <label htmlFor="career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          {careers.state === 'loading' && (
            <p role="status" className="text-muted-ink">
              {LOADING_CAREERS}
            </p>
          )}
          {careers.state === 'ready' && careers.items.length === 0 && <p className="text-muted-ink">{NO_CAREERS}</p>}
          <select
            id="career"
            value={careerId}
            disabled={starting || careers.state !== 'ready'}
            onChange={(event) => setCareerId(event.target.value)}
            className={inputClass}
          >
            <option value="">{CHOOSE_CAREER}</option>
            {careers.items.map((career) => (
              <option key={career.careerId} value={career.careerId}>
                {career.title}
              </option>
            ))}
          </select>
        </div>
        <fieldset className="flex flex-col gap-2" disabled={starting}>
          <legend className="font-semibold">{EXAMPLE_KIND_LABEL}</legend>
          {EXAMPLE_KINDS.map((kind) => (
            <label key={kind.value} htmlFor={`example-kind-${kind.value || 'none'}`} className="flex items-center gap-2">
              <input
                id={`example-kind-${kind.value || 'none'}`}
                type="radio"
                name="example-kind"
                value={kind.value}
                checked={exampleKind === kind.value}
                onChange={() => setExampleKind(kind.value)}
                className="size-4 shrink-0 accent-primary"
              />
              {kind.label}
            </label>
          ))}
        </fieldset>
        <div>
          <PrimaryButton type="submit" disabled={careerId === '' || starting}>
            {starting ? STARTING : START}
          </PrimaryButton>
        </div>
      </form>

      <section aria-label={PAST_SESSIONS} className="flex max-w-2xl flex-col gap-2">
        <h2 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{PAST_SESSIONS}</h2>
        {sessions.state === 'loading' && (
          <p role="status" className="text-muted-ink">
            {LOADING_SESSIONS}
          </p>
        )}
        {sessions.state === 'failed' && <ErrorMessage>{sessions.error}</ErrorMessage>}
        {sessions.state === 'ready' && sessions.items.length === 0 && <p className="text-muted-ink">{NO_SESSIONS}</p>}
        <ul className="flex flex-col gap-1">
          {sessions.items.map((session) => (
            <li key={session.conversationId}>
              <Link
                to={`/interview/${session.conversationId}`}
                className="block break-words rounded-lg px-4 py-2 transition duration-150 hover:bg-muted-bg"
              >
                {sessionLabel(session, started.format(new Date(session.startedAt)))}
                {session.finished && <span className="text-muted-ink"> · {FINISHED_TAG}</span>}
              </Link>
            </li>
          ))}
        </ul>
      </section>
    </div>
  )
}
