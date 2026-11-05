import { useEffect, useState } from 'react'
import { ClipboardList } from 'lucide-react'
import { Link, useLocation, useNavigate } from 'react-router'

import {
  getInterviewProgress,
  getRecord,
  keepJobDescription,
  listCareers,
  listInterviews,
  listJobDescriptions,
  startInterview,
} from '../api.js'
import { ErrorMessage, PrimaryButton, inputClass, rowClass, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { INCLUDE_PROJECTS, INCLUDE_PROJECTS_HELP } from '../recordText.js'
import {
  ADD_JOB,
  CAREER_LABEL,
  CHOOSE_CAREER,
  EARLIER_SESSIONS,
  EXAMPLE_KINDS,
  EXAMPLE_KIND_LABEL,
  HEADING,
  INTRO,
  JOB_HELP,
  JOB_LABEL,
  JOB_TEXT_LABEL,
  JOB_TITLE_LABEL,
  KEEP_JOB,
  LOADING_CAREERS,
  LOADING_JOBS,
  LOADING_SESSIONS,
  NO_CAREERS,
  NO_JOB,
  NO_SESSIONS,
  PAST_SESSIONS,
  PRACTISED,
  PROGRESS_HEADING,
  RETURNING,
  RETURNING_HELP,
  START,
  STARTING,
  STATUS_TAG,
  earlierLabel,
  jobOption,
  sessionLabel,
  sessionsCount,
} from '../interviewText.js'

const started = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})

const panelClass = 'flex max-w-content flex-col gap-6 rounded-card bg-grouped p-6'

// FR-06 / UC-06, version 2 (Decision 99). The student chooses one of the active careers (no career, no session) and, if they wish,
// one of the job descriptions they keep, which they may paste here as on CV coaching. Starting a session opens it at once; its
// questions are prepared there. Below are the student's own sessions, those of the earlier version (read only), and their progress
// across sessions, which names what was practised and what keeps coming back, with no score, grade or readiness anywhere.
export function Interview() {
  const location = useLocation()
  const navigate = useNavigate()
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  const [careerId, setCareerId] = useState('')
  const [jobId, setJobId] = useState('')
  const [exampleKind, setExampleKind] = useState('')
  // FR-13 rule 16: offered only when the record holds a project
  const [hasProjects, setHasProjects] = useState(false)
  const [includeProjects, setIncludeProjects] = useState(false)
  useEffect(() => {
    // read after a tick, so a screen whose record cannot be read still starts a session without projects
    Promise.resolve()
      .then(() => getRecord())
      .then((record) => setHasProjects(record.entries.some((entry) => entry.kind === 'project')))
      .catch(() => setHasProjects(false))
  }, [])
  const [careers, setCareers] = useState({ state: 'loading', items: [], error: null })
  const [jobs, setJobs] = useState({ state: 'loading', items: [], error: null })
  const [sessions, setSessions] = useState({ state: 'loading', items: [], earlier: [], error: null })
  const [progress, setProgress] = useState(null)
  const [adding, setAdding] = useState(false)
  const [jobTitle, setJobTitle] = useState('')
  const [jobText, setJobText] = useState('')
  const [keeping, setKeeping] = useState(false)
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
    listJobDescriptions()
      .then((items) => current && setJobs({ state: 'ready', items, error: null }))
      .catch((error) => current && setJobs({ state: 'failed', items: [], error: describe(error) }))
    listInterviews()
      .then((list) => current && setSessions({ state: 'ready', items: list.sessions, earlier: list.earlier, error: null }))
      .catch((error) => current && setSessions({ state: 'failed', items: [], earlier: [], error: describe(error) }))
    getInterviewProgress()
      .then((found) => current && setProgress(found))
      .catch(() => {
        // progress is a summary of what the list already holds; without it the screen still works
      })
    return () => {
      current = false
    }
  }, [])

  async function keepJob() {
    if (jobText.trim() === '' || keeping) {
      return
    }
    setAlert(null)
    setKeeping(true)
    try {
      const kept = await keepJobDescription(jobTitle.trim(), jobText)
      setJobs((previous) => ({ ...previous, items: [kept, ...previous.items] }))
      setJobId(String(kept.jobDescriptionId))
      setAdding(false)
      setJobTitle('')
      setJobText('')
    } catch (error) {
      setAlert(describe(error))
    } finally {
      setKeeping(false)
    }
  }

  async function begin(event) {
    event.preventDefault()
    if (careerId === '' || starting) {
      return
    }
    setAlert(null)
    setStarting(true)
    try {
      const created = await startInterview({
        careerId,
        jobDescriptionId: jobId === '' ? null : Number(jobId),
        exampleKind,
        includeProjects: hasProjects && includeProjects,
      })
      navigate(`/interview/${created.interviewSessionId}`)
    } catch (error) {
      setAlert(describe(error))
      setStarting(false)
    }
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="flex items-center gap-2 text-title-1">
          <ClipboardList aria-hidden="true" strokeWidth={1.75} className="size-[1em] shrink-0" />
          {HEADING}
        </h1>
        <p className="text-text-secondary">{INTRO}</p>
      </div>

      <form onSubmit={begin} className={panelClass}>
        <ErrorMessage>{alert ?? careers.error}</ErrorMessage>
        <div className="flex flex-col gap-2">
          <label htmlFor="career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          {careers.state === 'loading' && (
            <p role="status" className="text-text-secondary">
              {LOADING_CAREERS}
            </p>
          )}
          {careers.state === 'ready' && careers.items.length === 0 && <p className="text-text-secondary">{NO_CAREERS}</p>}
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

        <div className="flex flex-col gap-2">
          <label htmlFor="job" className="font-semibold">
            {JOB_LABEL}
          </label>
          <p id="job-help" className="text-subhead text-text-secondary">
            {JOB_HELP}
          </p>
          {jobs.state === 'loading' && (
            <p role="status" className="text-text-secondary">
              {LOADING_JOBS}
            </p>
          )}
          <ErrorMessage>{jobs.error}</ErrorMessage>
          <select
            id="job"
            aria-describedby="job-help"
            value={jobId}
            disabled={starting || jobs.state !== 'ready'}
            onChange={(event) => setJobId(event.target.value)}
            className={inputClass}
          >
            <option value="">{NO_JOB}</option>
            {jobs.items.map((job) => (
              <option key={job.jobDescriptionId} value={job.jobDescriptionId}>
                {jobOption(job)}
              </option>
            ))}
          </select>
          {!adding && (
            <button type="button" className={`${secondaryButtonClass} w-fit`} onClick={() => setAdding(true)} disabled={starting}>
              {ADD_JOB}
            </button>
          )}
          {adding && (
            <div className={`${rowClass} pt-4`}>
              <label htmlFor="job-title" className="font-semibold">
                {JOB_TITLE_LABEL}
              </label>
              <input id="job-title" value={jobTitle} onChange={(event) => setJobTitle(event.target.value)} className={inputClass} />
              <label htmlFor="job-text" className="font-semibold">
                {JOB_TEXT_LABEL}
              </label>
              <textarea
                id="job-text"
                rows={6}
                value={jobText}
                onChange={(event) => setJobText(event.target.value)}
                className={`${inputClass} resize-y`}
              />
              <button
                type="button"
                className={`${secondaryButtonClass} w-fit`}
                onClick={keepJob}
                disabled={keeping || jobText.trim() === ''}
              >
                {KEEP_JOB}
              </button>
            </div>
          )}
        </div>

        <fieldset className="flex flex-col gap-2" disabled={starting}>
          <legend className="font-semibold">{EXAMPLE_KIND_LABEL}</legend>
          {EXAMPLE_KINDS.map((kind) => (
            <label key={kind.value} htmlFor={`example-kind-${kind.value || 'none'}`} className="flex min-h-11 items-center gap-2">
              <input
                id={`example-kind-${kind.value || 'none'}`}
                type="radio"
                name="example-kind"
                value={kind.value}
                checked={exampleKind === kind.value}
                onChange={() => setExampleKind(kind.value)}
                className="size-4 shrink-0 accent-action"
              />
              {kind.label}
            </label>
          ))}
        </fieldset>
        {hasProjects && (
          <label htmlFor="include-projects" className="flex min-h-11 items-start gap-2">
            <input
              id="include-projects"
              type="checkbox"
              checked={includeProjects}
              onChange={(event) => setIncludeProjects(event.target.checked)}
              disabled={starting}
              className="mt-1 size-4 shrink-0 accent-action"
            />
            <span>
              <span className="font-semibold">{INCLUDE_PROJECTS}</span>
              <span className="block text-subhead text-text-secondary">{INCLUDE_PROJECTS_HELP}</span>
            </span>
          </label>
        )}
        <div>
          <PrimaryButton type="submit" disabled={careerId === '' || starting}>
            {starting ? STARTING : START}
          </PrimaryButton>
        </div>
      </form>

      {progress !== null && progress.sessions > 0 && (
        <section aria-label={PROGRESS_HEADING} className={panelClass}>
          <h2 className="text-title-2">{PROGRESS_HEADING}</h2>
          {progress.practised.length > 0 && (
            <div className="flex flex-col gap-1">
              <h3 className="font-semibold">{PRACTISED}</h3>
              <ul className="list-disc pl-6">
                {progress.practised.map((item) => (
                  <li key={item.requirement}>
                    {item.requirement} <span className="text-text-secondary">· {sessionsCount(item.sessions)}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}
          {progress.returning.length > 0 && (
            <div className="flex flex-col gap-1">
              <h3 className="font-semibold">{RETURNING}</h3>
              <p className="text-subhead text-text-secondary">{RETURNING_HELP}</p>
              <ul className="list-disc pl-6">
                {progress.returning.map((item) => (
                  <li key={item.requirement}>
                    {item.requirement} <span className="text-text-secondary">· {sessionsCount(item.sessions)}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </section>
      )}

      <section aria-label={PAST_SESSIONS} className="flex max-w-content flex-col gap-2">
        <h2 className="text-subhead font-semibold text-text-secondary">{PAST_SESSIONS}</h2>
        {sessions.state === 'loading' && (
          <p role="status" className="text-text-secondary">
            {LOADING_SESSIONS}
          </p>
        )}
        {sessions.state === 'failed' && <ErrorMessage>{sessions.error}</ErrorMessage>}
        {sessions.state === 'ready' && sessions.items.length === 0 && sessions.earlier.length === 0 && (
          <p className="text-text-secondary">{NO_SESSIONS}</p>
        )}
        <ul className="flex flex-col gap-1">
          {sessions.items.map((session) => (
            <li key={session.interviewSessionId}>
              <Link
                to={`/interview/${session.interviewSessionId}`}
                className="block min-h-11 break-words rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill"
              >
                {sessionLabel(session, started.format(new Date(session.createdAt)))}
                <span className="text-text-secondary"> · {STATUS_TAG[session.status] ?? session.status}</span>
              </Link>
            </li>
          ))}
        </ul>
        {sessions.earlier.length > 0 && (
          <>
            <h3 className="mt-4 text-subhead font-semibold text-text-secondary">{EARLIER_SESSIONS}</h3>
            <ul className="flex flex-col gap-1">
              {sessions.earlier.map((session) => (
                <li key={session.conversationId}>
                  <Link
                    to={`/interview/earlier/${session.conversationId}`}
                    className="block min-h-11 break-words rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill"
                  >
                    {earlierLabel(session, started.format(new Date(session.startedAt)))}
                  </Link>
                </li>
              ))}
            </ul>
          </>
        )}
      </section>
    </div>
  )
}
