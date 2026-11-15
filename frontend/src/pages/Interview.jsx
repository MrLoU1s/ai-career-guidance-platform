import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { ChevronRight } from 'lucide-react'
import { Link, useLocation, useNavigate } from 'react-router'

import {
  getInterviewProgress,
  getRecord,
  listCareers,
  listInterviews,
  startInterview,
} from '../api.js'
import { CareerPicker } from '../components/CareerPicker.jsx'
import { useDirectionTarget } from '../components/directionTarget.js'
import { MODEL_WRITTEN, WRITING_PROFILE, directionTag, directionsFor, isDirection } from '../targetText.js'
import { HowThisWorks } from '../components/HowThisWorks.jsx'
import { JobDescriptionPicker } from '../components/JobDescriptionPicker.jsx'
import { Checkbox, choiceRowClass } from '../components/controls.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { useHistorySource } from '../components/shell.jsx'
import { LoadFailed, Loading, Skeleton } from '../components/states.jsx'
import { ErrorMessage, PrimaryButton } from '../components/ui.jsx'
import { pollAfter } from '../attention.js'
import { useBackground } from '../components/BackgroundWork.jsx'
import { describe } from '../errors.js'
import { INCLUDE_PROJECTS, INCLUDE_PROJECTS_HELP } from '../recordText.js'
import {
  CAREER_LABEL,
  CHOOSE_CAREER,
  EARLIER_QUIET,
  HISTORY_OPEN,
  HISTORY_SEARCH,
  HISTORY_SEARCH_PLACEHOLDER,
  historyNone,
  sessionQuiet,
  sessionTitle,
  EXAMPLE_KINDS,
  EXAMPLE_KIND_LABEL,
  HEADING,
  HOW_IT_WORKS,
  INTRO,
  JOB_HELP,
  JOB_LABEL,
  SESSIONS_POLL_MS,
  LOADING_CAREERS,
  LOADING_SESSIONS,
  NEEDS_CAREER,
  NO_CAREERS,
  NO_SESSIONS,
  PAST_SESSIONS,
  PRACTISED,
  PROGRESS_HEADING,
  RETURNING,
  RETURNING_HELP,
  START,
  STARTING,
  sessionsCount,
  PRACTISE_FIRST,
  CONTINUE_HEADING,
  PRACTICE_GROUP,
} from '../interviewText.js'
import { INTERVIEW } from '../routes.js'


// FR-06 / UC-06, version 2 (Decision 99). The student chooses one of the active careers (no career, no session) and, if they wish,
// one of the job descriptions they keep, which they may paste here as on CV coaching. Starting a session opens it at once; its
// questions are prepared there. Below are the student's own sessions, those of the earlier version (read only), and their progress
// across sessions, which names what was practised and what keeps coming back, with no score, grade or readiness anywhere.
export function Interview() {
  const location = useLocation()
  const navigate = useNavigate()
  const { watch } = useBackground()
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  // a direction's "Practise an interview" (Decision 148) arrives as its title; its profile makes it a target (Decision 149)
  const [requestedDirection] = useState(() => location.state?.direction ?? null)
  const [careerId, setCareerId] = useState('')
  const [targetTitle, setTargetTitle] = useState(null)
  const handedOver = useDirectionTarget(requestedDirection, (target, title) => {
    setCareerId(target)
    setTargetTitle(title)
  })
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
  const [sessions, setSessions] = useState({ state: 'loading', items: [], earlier: [], error: null })
  const [progress, setProgress] = useState(null)
  const [starting, setStarting] = useState(false)
  const [alert, setAlert] = useState(null)
  // the first session still being prepared or answered, if any: it is first on the page
  const unfinished = sessions.state === 'ready' ? (sessions.items.find((session) => ['READY', 'PREPARING'].includes(session.status)) ?? null) : null
  // what each press needs, said beside its field when pressed without it (T-03)
  const toStart = useMissing([{ field: 'career', missing: careerId === '', say: NEEDS_CAREER }])

  useEffect(() => {
    if (location.state?.careerId !== undefined || location.state?.direction !== undefined) {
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

  // The practice sessions are the tab's history (Sprint 8E.2): handed to the shell, which draws them as the drawer on a phone and in the
  // sidebar from 1024 px, with the sessions of the earlier version after them (read only). They stay there while a session of this tab is
  // open, and go when the student leaves the tab.
  const historySource = useMemo(
    () => ({
      area: INTERVIEW,
      title: PAST_SESSIONS,
      openLabel: HISTORY_OPEN,
      loadingWhat: LOADING_SESSIONS,
      failedWhat: 'Your practice sessions',
      searchLabel: HISTORY_SEARCH,
      searchPlaceholder: HISTORY_SEARCH_PLACEHOLDER,
      noMatch: historyNone,
      state: sessions.state,
      error: sessions.error,
      onRetry: loadSessions,
      // an empty list ends in the button its words name (T-15): the form is where practice begins
      empty: {
        words: NO_SESSIONS,
        action: {
          label: PRACTISE_FIRST,
          onClick: () =>
            setTimeout(() => {
              const field = document.getElementById('career')
              field?.scrollIntoView?.({ block: 'center' })
              field?.focus()
            }, 0),
        },
      },
      items: [
        ...sessions.items.map((session) => ({
          key: `s${session.interviewSessionId}`,
          to: `/interview/${session.interviewSessionId}`,
          title: sessionTitle(session),
          quiet: sessionQuiet(session),
          tag: directionTag(session),
          startedAt: session.createdAt,
        })),
        ...sessions.earlier.map((session) => ({
          key: `e${session.conversationId}`,
          to: `/interview/earlier/${session.conversationId}`,
          title: session.careerTitle ?? 'A career',
          quiet: EARLIER_QUIET,
          startedAt: session.startedAt,
        })),
      ],
    }),
    [sessions, loadSessions],
  )
  useHistorySource(historySource, { keep: true })

  useEffect(() => {
    alive.current = true
    loadCareers()
    loadSessions()
    return () => {
      alive.current = false
    }
  }, [loadCareers, loadSessions])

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
        <h1 className="sr-only">{HEADING}</h1>
        <p className="text-text-secondary">{INTRO}</p>
        <HowThisWorks>
          <p>{HOW_IT_WORKS}</p>
        </HowThisWorks>
      </div>

      {/* a session not finished is first on the page (Sprint 8E.5): one press goes back to it */}
      {unfinished !== null && (
        <Link
          to={`/interview/${unfinished.interviewSessionId}`}
          className="flex min-h-14 max-w-content items-center gap-3 rounded-card bg-grouped px-4 py-3 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
        >
          <span className="flex min-w-0 grow flex-col">
            <span className="text-footnote font-semibold text-text-secondary">{CONTINUE_HEADING}</span>
            <span className="font-semibold wrap-anywhere">{sessionTitle(unfinished)}</span>
            <span className="text-subhead text-text-secondary">{sessionQuiet(unfinished)}</span>
          </span>
          <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
        </Link>
      )}

      <form onSubmit={begin} className="flex grow flex-col gap-6">
        <ErrorMessage>{alert}</ErrorMessage>
        {/* one group of rows: the career, the job description, where the examples come from, and the projects */}
        <section aria-label={PRACTICE_GROUP} className="flex max-w-content flex-col gap-4 rounded-card bg-grouped p-4">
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
              <LoadFailed what="The list of careers" onRetry={loadCareers}>
                {careers.error}
              </LoadFailed>
            )}
            {careers.state === 'ready' && careers.items.length === 0 && <p className="text-text-secondary">{NO_CAREERS}</p>}
            <CareerPicker
              id="career"
              labelId="career-label"
              careers={careers.items}
              value={careerId}
              onChange={(next, about) => {
                setCareerId(next)
                setTargetTitle(about?.title ?? null)
              }}
              directions
              chosenTitle={targetTitle}
              placeholder={CHOOSE_CAREER}
              disabled={starting || careers.state !== 'ready' || handedOver?.state === 'writing'}
              {...toStart.field('career')}
            />
            <MissingNote need={toStart} field="career" />
            {handedOver?.state === 'writing' && (
              <p role="status" className="text-subhead text-text-secondary">
                {WRITING_PROFILE(handedOver.title)}
              </p>
            )}
            {handedOver?.state === 'failed' && <ErrorMessage>{handedOver.error}</ErrorMessage>}
            {isDirection(careerId) && <p className="text-subhead text-text-secondary">{MODEL_WRITTEN}</p>}
          </div>

          <div className="flex flex-col gap-2">
            <label htmlFor="job" className="font-semibold">
              {JOB_LABEL}
            </label>
            <JobDescriptionPicker id="job" label={JOB_LABEL} value={jobId} onChange={setJobId} draftKey="interview" disabled={starting} aria-describedby="job-help" />
            <p id="job-help" className="text-subhead text-text-secondary">
              {JOB_HELP}
            </p>
          </div>

          <fieldset className="flex flex-col gap-2" disabled={starting}>
            <legend className="mb-2 font-semibold">{EXAMPLE_KIND_LABEL}</legend>
            {/* the choices are chips: real radios, so the keyboard and assistive technology work as they always do, drawn as the chosen one filled */}
            <div className="flex flex-wrap gap-2">
              {EXAMPLE_KINDS.map((kind) => (
                <label
                  key={kind.value}
                  htmlFor={`example-kind-${kind.value || 'none'}`}
                  className="inline-flex min-h-11 cursor-pointer items-center rounded-full bg-page px-4 text-subhead transition-colors duration-(--duration-fast) ease-standard has-[:checked]:bg-action has-[:checked]:text-on-action has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-action"
                >
                  <input
                    id={`example-kind-${kind.value || 'none'}`}
                    type="radio"
                    name="example-kind"
                    value={kind.value}
                    checked={exampleKind === kind.value}
                    onChange={() => setExampleKind(kind.value)}
                    className="sr-only"
                  />
                  {kind.label}
                </label>
              ))}
            </div>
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
        </section>
        {/* pinned above the tab bar (Sprint 8E.5): the one filled button of the screen is never below the fold */}
        <div className="glass sticky bottom-(--shell-bottom) z-20 mt-auto -mx-4 border-t border-separator bg-page px-4 py-3 md:-mx-6 md:px-6">
          <div className="mx-auto max-w-content">
            <PrimaryButton type="submit" busy={starting} className="w-full">
              {starting ? STARTING : START}
            </PrimaryButton>
          </div>
        </div>
      </form>

      {progress !== null && progress.sessions > 0 && (
        <section aria-label={PROGRESS_HEADING} className="flex max-w-content flex-col gap-4">
          {progress.returning.length > 0 && (
            <div className="flex flex-col gap-2">
              <h2 className="text-footnote font-semibold text-text-secondary">{RETURNING}</h2>
              <p className="text-subhead text-text-secondary">{RETURNING_HELP}</p>
              <ul className="flex flex-wrap gap-2">
                {progress.returning.map((item) => (
                  <li key={item.requirement} className="rounded-full bg-grouped px-4 py-2 text-subhead">
                    {item.requirement} <span className="text-text-secondary">· {sessionsCount(item.sessions)}</span>
                    {item.directions?.length > 0 && (
                      <span className="text-text-secondary"> · {directionsFor(item.directions)}</span>
                    )}
                  </li>
                ))}
              </ul>
            </div>
          )}
          {progress.practised.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-footnote font-semibold text-text-secondary">{PRACTISED}</h3>
              <ul className="flex flex-wrap gap-2">
                {progress.practised.map((item) => (
                  <li key={item.requirement} className="rounded-full bg-grouped px-4 py-2 text-subhead">
                    {item.requirement} <span className="text-text-secondary">· {sessionsCount(item.sessions)}</span>
                    {item.directions?.length > 0 && (
                      <span className="text-text-secondary"> · {directionsFor(item.directions)}</span>
                    )}
                  </li>
                ))}
              </ul>
            </div>
          )}
        </section>
      )}
    </div>
  )
}
