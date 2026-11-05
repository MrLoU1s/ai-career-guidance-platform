import { useCallback, useEffect, useRef, useState } from 'react'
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
import { CareerPicker } from '../components/CareerPicker.jsx'
import { Button, Checkbox, Radio, Select, choiceRowClass } from '../components/controls.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { EmptyState, LoadFailed, Loading, Skeleton, SkeletonRows } from '../components/states.jsx'
import { ErrorMessage, PrimaryButton, inputClass, rowClass, secondaryButtonClass } from '../components/ui.jsx'
import { pollAfter } from '../attention.js'
import { useDraft } from '../drafts.js'
import { useBackground } from '../components/BackgroundWork.jsx'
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
  SESSIONS_POLL_MS,
  JOB_TEXT_LABEL,
  JOB_TITLE_LABEL,
  KEEP_JOB,
  LOADING_CAREERS,
  LOADING_JOBS,
  LOADING_SESSIONS,
  NEEDS_CAREER,
  NEEDS_JOB_TEXT,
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
  PRACTISE_FIRST,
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
  const { watch } = useBackground()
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
  // a pasted job description is kept on the device until it is kept on the platform (T-21)
  const [jobTitle, setJobTitle] = useDraft('interview.job-title')
  const [jobText, setJobText] = useDraft('interview.job-text')
  const [keeping, setKeeping] = useState(false)
  const [starting, setStarting] = useState(false)
  const [alert, setAlert] = useState(null)
  // what each press needs, said beside its field when pressed without it (T-03)
  const toStart = useMissing([{ field: 'career', missing: careerId === '', say: NEEDS_CAREER }])
  const toKeep = useMissing([{ field: 'job-text', missing: jobText.trim() === '', say: NEEDS_JOB_TEXT }])

  useEffect(() => {
    if (location.state?.careerId !== undefined) {
      navigate(location.pathname, { replace: true, state: null })
    }
  }, [location.state, location.pathname, navigate])

  // Each list reads itself, and each can be read again after a failure ("Try again", T-32); a list that arrives after the student has
  // left changes nothing. A career asked for that is not on the list (unknown, or retired since) leaves nothing chosen.
  const alive = useRef(true)
  const loadCareers = useCallback(() => {
    setCareers({ state: 'loading', items: [], error: null })
    return listCareers()
      .then((items) => {
        if (!alive.current) {
          return
        }
        setCareers({ state: 'ready', items, error: null })
        if (requestedCareer !== null && items.some((career) => career.careerId === requestedCareer)) {
          setCareerId(requestedCareer)
        }
      })
      .catch((error) => alive.current && setCareers({ state: 'failed', items: [], error: describe(error) }))
  }, [requestedCareer])
  const loadJobs = useCallback(() => {
    setJobs({ state: 'loading', items: [], error: null })
    return listJobDescriptions()
      .then((items) => alive.current && setJobs({ state: 'ready', items, error: null }))
      .catch((error) => alive.current && setJobs({ state: 'failed', items: [], error: describe(error) }))
  }, [])
  const loadSessions = useCallback(() => {
    setSessions({ state: 'loading', items: [], earlier: [], error: null })
    getInterviewProgress()
      .then((found) => alive.current && setProgress(found))
      .catch(() => {
        // progress is a summary of what the list already holds; without it the screen still works
      })
    return listInterviews()
      .then((list) => alive.current && setSessions({ state: 'ready', items: list.sessions, earlier: list.earlier, error: null }))
      .catch((error) => alive.current && setSessions({ state: 'failed', items: [], earlier: [], error: describe(error) }))
  }, [])

  // a session being prepared shows as such and is read again until it is not, while the tab is shown (T-23)
  useEffect(() => {
    if (sessions.state !== 'ready' || !sessions.items.some((session) => session.status === 'PREPARING')) {
      return undefined
    }
    return pollAfter(SESSIONS_POLL_MS, () =>
      listInterviews()
        .then((list) => alive.current && setSessions({ state: 'ready', items: list.sessions, earlier: list.earlier, error: null }))
        .catch(() => alive.current && setSessions((previous) => ({ ...previous }))),
    )
  }, [sessions])

  useEffect(() => {
    alive.current = true
    loadCareers()
    loadJobs()
    loadSessions()
    return () => {
      alive.current = false
    }
  }, [loadCareers, loadJobs, loadSessions])

  async function keepJob() {
    if (keeping || toKeep.check()) {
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
    if (starting || toStart.check()) {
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
      // the student may leave while it is prepared: the shell tells them, on any screen, when it is ready (T-23)
      watch('interview', created.interviewSessionId)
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
        <ErrorMessage>{alert}</ErrorMessage>
        <div className="flex flex-col gap-2">
          <label id="career-label" htmlFor="career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          {careers.state === 'loading' && (
            <Loading what={LOADING_CAREERS}>
              <Skeleton className="h-4 w-1/3" />
            </Loading>
          )}
          {careers.state === 'failed' && (
            <LoadFailed what="The careers" onRetry={loadCareers}>
              {careers.error}
            </LoadFailed>
          )}
          {careers.state === 'ready' && careers.items.length === 0 && <p className="text-text-secondary">{NO_CAREERS}</p>}
          <CareerPicker
            id="career"
            labelId="career-label"
            careers={careers.items}
            value={careerId}
            onChange={setCareerId}
            placeholder={CHOOSE_CAREER}
            disabled={starting || careers.state !== 'ready'}
            {...toStart.field('career')}
          />
          <MissingNote need={toStart} field="career" />
        </div>

        <div className="flex flex-col gap-2">
          <label htmlFor="job" className="font-semibold">
            {JOB_LABEL}
          </label>
          <p id="job-help" className="text-subhead text-text-secondary">
            {JOB_HELP}
          </p>
          {jobs.state === 'loading' && (
            <Loading what={LOADING_JOBS}>
              <Skeleton className="h-4 w-1/2" />
            </Loading>
          )}
          {jobs.state === 'failed' && (
            <LoadFailed what="Your job descriptions" onRetry={loadJobs}>
              {jobs.error}
            </LoadFailed>
          )}
          <Select
            id="job"
            aria-describedby="job-help"
            value={jobId}
            disabled={starting || jobs.state !== 'ready'}
            onChange={(event) => setJobId(event.target.value)}
          >
            <option value="">{NO_JOB}</option>
            {jobs.items.map((job) => (
              <option key={job.jobDescriptionId} value={job.jobDescriptionId}>
                {jobOption(job)}
              </option>
            ))}
          </Select>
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
                {...toKeep.field('job-text')}
                className={`${inputClass} resize-y`}
              />
              <MissingNote need={toKeep} field="job-text" />
              <Button busy={keeping} onClick={keepJob} className="w-fit">
                {KEEP_JOB}
              </Button>
            </div>
          )}
        </div>

        <fieldset className="flex flex-col gap-2" disabled={starting}>
          <legend className="font-semibold">{EXAMPLE_KIND_LABEL}</legend>
          {EXAMPLE_KINDS.map((kind) => (
            <label key={kind.value} htmlFor={`example-kind-${kind.value || 'none'}`} className={choiceRowClass}>
              <Radio
                id={`example-kind-${kind.value || 'none'}`}
                name="example-kind"
                value={kind.value}
                checked={exampleKind === kind.value}
                onChange={() => setExampleKind(kind.value)}
              />
              {kind.label}
            </label>
          ))}
        </fieldset>
        {hasProjects && (
          <label htmlFor="include-projects" className={choiceRowClass}>
            <Checkbox
              id="include-projects"
              checked={includeProjects}
              onChange={(event) => setIncludeProjects(event.target.checked)}
              disabled={starting}
            />
            <span>
              <span className="font-semibold">{INCLUDE_PROJECTS}</span>
              <span className="block text-subhead text-text-secondary">{INCLUDE_PROJECTS_HELP}</span>
            </span>
          </label>
        )}
        <div>
          <PrimaryButton type="submit" busy={starting}>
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
          <Loading what={LOADING_SESSIONS}>
            <SkeletonRows rows={2} />
          </Loading>
        )}
        {sessions.state === 'failed' && (
          <LoadFailed what="Your practice sessions" onRetry={loadSessions}>
            {sessions.error}
          </LoadFailed>
        )}
        {/* an empty list ends in the button its words name (T-15): the form above is where practice begins */}
        {sessions.state === 'ready' && sessions.items.length === 0 && sessions.earlier.length === 0 && (
          <EmptyState
            action={
              <Button
                onClick={() => {
                  const field = document.getElementById('career')
                  field?.scrollIntoView?.({ block: 'center' })
                  field?.focus()
                }}
              >
                {PRACTISE_FIRST}
              </Button>
            }
          >
            {NO_SESSIONS}
          </EmptyState>
        )}
        <ul className="flex flex-col gap-1">
          {sessions.items.map((session) => (
            <li key={session.interviewSessionId}>
              <Link
                to={`/interview/${session.interviewSessionId}`}
                className="block min-h-11 break-words rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill active:bg-fill active:duration-0"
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
                    className="block min-h-11 break-words rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill active:bg-fill active:duration-0"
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
