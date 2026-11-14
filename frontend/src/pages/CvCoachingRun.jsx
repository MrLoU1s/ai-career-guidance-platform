import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router'

import { addCoachingProject, getCoachingRun, startConversation } from '../api.js'
import { ADDED_TO_CV, ADD_TO_CV, RECORD_LINK, addedToVersion } from '../recordText.js'
import { FROM_DIRECTION, MODEL_WRITTEN } from '../targetText.js'
import { LabelChip } from '../components/controls.jsx'
import { Disclosure } from '../components/Disclosure.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage, TextLink, noteClass, secondaryButtonClass } from '../components/ui.jsx'
import {
  ANALYSIS_NOTE,
  BUILDS_ON,
  CAREER_GAP,
  CV_LINE,
  DATA_FROM,
  DISCUSS,
  FIX,
  FROM_CAREER,
  HEADING,
  INTERRUPTED,
  LOADING_RUN,
  LOOK_AT_TITLE,
  MILESTONES,
  NOTHING_TO_FIX,
  NOTHING_TO_LOOK_AT,
  NO_GAPS,
  NO_REWRITES,
  ORDER_HELP,
  ORDER_TITLE,
  ORIGINAL,
  OUTSIDE_KENYA,
  PART_ABSENT,
  PART_FAILED,
  PART_ORDER,
  PART_PENDING,
  PART_RUNNING,
  PART_TITLES,
  PLACEHOLDER_NOTE,
  PREFERRED,
  PROJECT_FOR,
  PROJECT_NOTICE,
  REQUIRED,
  REWRITE,
  RUNNING,
  RUN_FOR,
  RUN_HEADING,
  RUN_POLL_MS,
  SCREENING_ABSENT,
  SCREENING_NOTE,
  SHOW_IT,
  SOURCES,
  SOURCES_AND_CREDITS,
  STACK,
  START_NEW,
  STATUS_WORDS,
  WEEKS,
  addsNote,
  evidenceCounts,
  evidenceLine,
  fixCount,
  formatWhen,
  fromGuidance,
  lookAtCount,
  lookAtText,
  partsReady,
  pointsCount,
  projectsCount,
  projectsLine,
  requirementsCount,
  rewritesCount,
  theJobSays,
  yourLine,
} from '../coachingText.js'
import { pollAfter } from '../attention.js'
import { describe } from '../errors.js'

// FR-13 rule 7: "Add to my CV" saves this project to the record as suggested (and to the job's CV when the run was for one), on the
// press only.
function AddToCv({ index }) {
  const { coachingRunId } = useParams()
  const [state, setState] = useState({ status: 'idle', message: null })
  async function add() {
    setState({ status: 'saving', message: null })
    try {
      const added = await addCoachingProject(Number(coachingRunId), index)
      setState({ status: 'added', message: added.version ? addedToVersion(added.version.name) : ADDED_TO_CV })
    } catch (error) {
      setState({ status: 'idle', message: describe(error) })
    }
  }
  return (
    <div className="flex flex-col gap-1">
      {state.status === 'added' ? (
        <p>
          {state.message} <TextLink inline to="/you/record">{RECORD_LINK}</TextLink>
        </p>
      ) : (
        <button type="button" className={`${secondaryButtonClass} self-start`} disabled={state.status === 'saving'} onClick={add}>
          {ADD_TO_CV}
        </button>
      )}
      {state.status !== 'added' && <ErrorMessage>{state.message}</ErrorMessage>}
    </div>
  )
}

// One coaching run (v2 plan 6.11; Decision 98, C6). While it runs the screen reads it again every few seconds and shows each part the
// moment it is stored; leaving and coming back loses nothing. Everything shown is the server's, as sent, as plain text through React's
// escaping. There is no score, percentage, rating, readiness value or verdict anywhere (FR-05's non-outputs, kept).
export function CvCoachingRun() {
  const { coachingRunId } = useParams()
  const navigate = useNavigate()
  const [view, setView] = useState({ state: 'loading', run: null, error: null })
  const [discussError, setDiscussError] = useState(null)
  // a count that reads the run again after a failed read ("Try again", T-32)
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let current = true
    // a hidden tab does not read: it reads once, when it is shown again (T-23)
    let stopTimer = () => {}
    const later = (ms) => {
      stopTimer = pollAfter(ms, read)
    }
    const read = () =>
      getCoachingRun(coachingRunId)
        .then((run) => {
          if (!current) {
            return
          }
          setView({ state: 'ready', run, error: null })
          if (run.status === 'RUNNING') {
            later(RUN_POLL_MS)
          }
        })
        .catch((error) => {
          if (!current) {
            return
          }
          // A run already on the screen stays there; one read that failed is tried again a little later while it runs.
          setView((previous) =>
            previous.run && previous.run.status === 'RUNNING' && error?.status !== 404
              ? previous
              : { state: 'failed', run: previous.run, error: describe(error), status: error?.status ?? null },
          )
          if (error?.status !== 404) {
            later(RUN_POLL_MS * 2)
          }
        })
    setView({ state: 'loading', run: null, error: null })
    read()
    return () => {
      current = false
      stopTimer()
    }
  }, [coachingRunId, reload])

  // Item G4: a conversation that starts about this run. The assistant explains it; it never writes new lines for the CV.
  async function discuss() {
    setDiscussError(null)
    try {
      const created = await startConversation({ flow: 'cv-coaching', coachingRunId: Number(coachingRunId) })
      navigate(`/assistant/${created.conversationId}`)
    } catch (error) {
      setDiscussError(describe(error))
    }
  }

  const run = view.run
  return (
    <div className="flex flex-col gap-6">
      <h1 id="run-heading" className="text-title-1">
        {run ? RUN_HEADING(formatWhen(run.createdAt)) : HEADING}
      </h1>
      <p>
        <TextLink to="/cv">{START_NEW}</TextLink>
      </p>
      {view.state === 'loading' && (
        <Loading what={LOADING_RUN}>
          <SkeletonCard lines={2} />
          <SkeletonCard lines={1} />
          <SkeletonCard lines={1} />
        </Loading>
      )}
      {/* a run that is not there (404) cannot be read again; any other failure can */}
      {view.state === 'failed' &&
        (view.status === 404 ? (
          <ErrorMessage>{view.error}</ErrorMessage>
        ) : (
          <LoadFailed what="This coaching" onRetry={() => setReload((count) => count + 1)}>
            {view.error}
          </LoadFailed>
        ))}
      {run && (
        <section aria-labelledby="run-heading" className="flex max-w-content flex-col gap-6">
          <div className="flex flex-col gap-2">
            <p className="text-text-secondary">{RUN_FOR(run)}</p>
            {run.career?.kind === 'direction' && <p className="text-subhead text-text-secondary">{MODEL_WRITTEN}</p>}
            {run.status === 'RUNNING' && (
              <p role="status" className={noteClass}>
                {RUNNING}
              </p>
            )}
            {run.status === 'FAILED' && <p className={noteClass}>{INTERRUPTED}</p>}
            {run.status !== 'RUNNING' && (
              <div className="flex flex-col items-start gap-2">
                <button type="button" onClick={discuss} className={`${secondaryButtonClass} min-h-11`}>
                  {DISCUSS}
                </button>
                <ErrorMessage>{discussError}</ErrorMessage>
              </div>
            )}
          </div>
          <Summary run={run} />
          {PART_ORDER.map((name) => (
            <Part key={name} name={name} part={run.parts[name]} run={run} />
          ))}
          <p className="text-text-secondary">{OUTSIDE_KENYA}</p>
        </section>
      )}
    </div>
  )
}

/**
 * What a run opens on (T-09): how many of its parts are ready, what the CV shows of each requirement and how many projects were suggested,
 * as counts, so the student knows what is there before opening any part. It is read out politely as the parts arrive.
 */
function Summary({ run }) {
  const asked = PART_ORDER.filter((name) => run.parts[name]?.status !== 'absent')
  const ready = asked.filter((name) => run.parts[name]?.status === 'done')
  const evidence = run.parts.evidence?.status === 'done' ? run.parts.evidence.items : null
  const projects = run.parts.projects?.status === 'done' ? run.parts.projects.items : null
  const counts = evidence && {
    shown: evidence.filter((e) => e.status === 'shown').length,
    partly: evidence.filter((e) => e.status === 'partly').length,
    missing: evidence.filter((e) => e.status === 'missing').length,
  }
  return (
    <div aria-live="polite" className="flex flex-col gap-1">
      <p className="text-headline">{partsReady(ready.length, asked.length)}</p>
      {counts && <p className="text-text-secondary">{evidenceCounts(counts)}</p>}
      {projects && <p className="text-text-secondary">{projectsCount(projects.length)}</p>}
    </div>
  )
}

/** The line under a closed part's title: what is inside it, by count (T-09). */
function summaryOf(name, part) {
  if (part.status === 'failed') {
    return PART_FAILED
  }
  if (part.status === 'absent') {
    return PART_ABSENT
  }
  switch (name) {
    case 'requirements':
      return requirementsCount(part.items.length)
    case 'evidence':
      return evidenceLine(part.items.length)
    case 'projects':
      return projectsLine(part.items.length)
    case 'rewrites':
      return rewritesCount(part.items.length)
    case 'strongCv':
      return pointsCount(part.points.length)
    case 'analysis':
      return lookAtCount(part.analysis.lookAt.length)
    case 'screening':
      return fixCount(part.findings.length)
    default:
      return null
  }
}

// One part of a run. A part still being made is its title and what it is doing; a part that is made is closed on its title and a count
// of what it holds, and opens on a tap (T-09); a part that could not be made opens, so its words are seen.
function Part({ name, part, run }) {
  const id = `part-${name}`
  const status = part?.status ?? 'pending'
  return (
    <section aria-labelledby={id} aria-busy={status === 'running'}>
      {status === 'pending' || status === 'running' ? (
        <div className="flex min-h-11 flex-col rounded-card bg-grouped px-6 py-3">
          <h3 id={id} className="text-title-3">
            {PART_TITLES[name]}
          </h3>
          <p className="text-subhead text-text-secondary">{status === 'running' ? PART_RUNNING : PART_PENDING}</p>
        </div>
      ) : (
        <Disclosure titleId={id} title={PART_TITLES[name]} status={summaryOf(name, part)} open={status === 'failed'}>
          {status === 'failed' && <p className={noteClass}>{part.message}</p>}
          {status === 'absent' && <p className="text-text-secondary">{SCREENING_ABSENT}</p>}
          {status === 'done' && <PartBody name={name} part={part} run={run} />}
        </Disclosure>
      )}
    </section>
  )
}

function PartBody({ name, part, run }) {
  const requirements = run.parts.requirements?.items ?? []
  const textOf = (id) => requirements.find((r) => r.id === id)?.text ?? id
  switch (name) {
    case 'requirements':
      return (
        <>
          {part.from === 'career' && <p className="text-text-secondary">{FROM_CAREER}</p>}
          {part.from === 'direction' && <p className="text-text-secondary">{FROM_DIRECTION}</p>}
          <ul className="flex flex-col gap-3">
            {part.items.map((r) => (
              <li key={r.id} className="flex flex-col gap-1 break-words">
                <span>
                  <span className="font-semibold">{r.text}</span>{' '}
                  <span className="text-text-secondary">· {r.need === 'preferred' ? PREFERRED : REQUIRED}</span>
                </span>
                {r.quote && <span className="text-text-secondary">{theJobSays(r.quote)}</span>}
              </li>
            ))}
          </ul>
        </>
      )
    case 'evidence':
      return (
        <ul className="flex flex-col gap-4">
          {part.items.map((e) => (
            <li key={e.requirement} className="flex flex-col gap-1 break-words">
              <span>
                <span className="font-semibold">{textOf(e.requirement)}</span>{' '}
                <span className={e.status === 'missing' ? 'text-text' : 'text-text-secondary'}>· {STATUS_WORDS[e.status]}</span>
              </span>
              {e.quotes.map((quote) => (
                <span key={quote} className="text-text-secondary">
                  {yourLine(quote)}
                </span>
              ))}
              {e.note && <span>{e.note}</span>}
            </li>
          ))}
        </ul>
      )
    case 'projects':
      return (
        <>
          {part.items.length === 0 && <p className="text-text-secondary">{NO_GAPS}</p>}
          <ul className="flex flex-col gap-6">
            {part.items.map((p, index) => (
              <li key={p.requirement} className="flex flex-col gap-2 break-words">
                <h4 className="text-headline">{p.title}</h4>
                <p className="text-text-secondary">{PROJECT_FOR(textOf(p.requirement))}</p>
                {p.link && (
                  <p>
                    <span className="font-semibold">{BUILDS_ON}:</span> {p.link}
                  </p>
                )}
                <p>{p.build}</p>
                <p>{p.proves}</p>
                {p.stack.length > 0 && (
                  <p>
                    <span className="font-semibold">{STACK}:</span> {p.stack.join(', ')}
                  </p>
                )}
                <p className="text-text-secondary">{WEEKS(p.weeks)}</p>
                <div>
                  <p className="font-semibold">{MILESTONES}</p>
                  <ol className="list-decimal pl-6">
                    {p.milestones.map((m) => (
                      <li key={m}>{m}</li>
                    ))}
                  </ol>
                </div>
                <p>
                  <span className="font-semibold">{SHOW_IT}:</span> {p.show}
                </p>
                {p.cvLine && (
                  <div className="flex flex-col gap-1">
                    <p>
                      <span className="font-semibold">{CV_LINE}:</span> {p.cvLine}
                    </p>
                    <p role="note" className={noteClass}>
                      {PROJECT_NOTICE}
                    </p>
                  </div>
                )}
                <AddToCv index={index} />
                {p.data && (
                  // the link is a row of its own, 44 px tall (the look pass's open point, Decision 125), the publisher beside it
                  <p className="flex flex-wrap items-center gap-x-1">
                    <span className="font-semibold">{DATA_FROM}:</span>
                    <a
                      href={p.data.url}
                      target="_blank"
                      rel="noreferrer noopener"
                      className="inline-flex min-h-11 items-center rounded-control text-action underline underline-offset-4 active:bg-fill active:duration-0"
                    >
                      {p.data.name}
                    </a>
                    <span className="text-text-secondary">({p.data.publisher})</span>
                  </p>
                )}
              </li>
            ))}
          </ul>
          {part.careerGap?.skills?.length > 0 && (
            <div className="flex flex-col gap-2">
              <p>{CAREER_GAP(part.careerGap.career)}</p>
              <ul className="flex flex-wrap gap-2">
                {part.careerGap.skills.map((skill) => (
                  <LabelChip as="li" key={skill}>
                    {skill}
                  </LabelChip>
                ))}
              </ul>
            </div>
          )}
        </>
      )
    case 'rewrites':
      return (
        <>
          {part.items.length === 0 && <p className="text-text-secondary">{NO_REWRITES}</p>}
          <ul className="flex flex-col gap-4">
            {part.items.map((w) => (
              <li key={w.original} className="flex flex-col gap-1 break-words">
                <span className="text-text-secondary">
                  {ORIGINAL}: {w.original}
                </span>
                <span>
                  <span className="font-semibold">{REWRITE}:</span> {w.rewrite}
                </span>
                {w.why && <span className="text-text-secondary">{w.why}</span>}
                {w.adds?.length > 0 && (
                  <span role="note" className={noteClass}>
                    {addsNote(w.adds)}
                  </span>
                )}
              </li>
            ))}
          </ul>
          {part.items.length > 0 && <p className="text-text-secondary">{PLACEHOLDER_NOTE}</p>}
        </>
      )
    case 'strongCv':
      return (
        <>
          <ul className="flex flex-col gap-3">
            {part.points.map((p) => (
              <li key={p.point} className="break-words">
                {p.point} {p.sources.map((n) => `[${n}]`).join(' ')}
              </li>
            ))}
          </ul>
          <div className="flex flex-col gap-1 text-text-secondary">
            <p className="font-semibold text-text">{SOURCES}</p>
            <ol className="flex flex-col gap-1">
              {part.sources.map((s) => (
                <li key={s.documentId}>
                  {s.numbers.map((n) => `[${n}]`).join(' ')} {s.title}
                </li>
              ))}
            </ol>
            <TextLink to="/sources">{SOURCES_AND_CREDITS}</TextLink>
          </div>
        </>
      )
    case 'analysis':
      return (
        <>
          <p className="text-text-secondary">{ANALYSIS_NOTE}</p>
          <ul className="flex flex-col gap-2">
            {part.analysis.shows.map((statement) => (
              <li key={statement} className="break-words">
                {statement}
              </li>
            ))}
          </ul>
          <h4 className="text-headline">{LOOK_AT_TITLE}</h4>
          {part.analysis.lookAt.length === 0 ? (
            <p className="text-text-secondary">{NOTHING_TO_LOOK_AT}</p>
          ) : (
            <ul className="flex flex-col gap-4">
              {part.analysis.lookAt.map((check, index) => (
                <li key={index} className="break-words">
                  {lookAtText(check)}
                </li>
              ))}
            </ul>
          )}
        </>
      )
    case 'screening':
      return (
        <>
          <p className="text-text-secondary">{SCREENING_NOTE}</p>
          {part.findings.length === 0 ? (
            <p className="text-text-secondary">{NOTHING_TO_FIX}</p>
          ) : (
            <ul className="flex flex-col gap-4">
              {part.findings.map((f) => (
                <li key={f.kind} className="flex flex-col gap-1 break-words">
                  <span>{f.finding}</span>
                  {f.quotes.map((quote) => (
                    <span key={quote} className="text-text-secondary">
                      {yourLine(quote)}
                    </span>
                  ))}
                  <span>
                    <span className="font-semibold">{FIX}:</span> {f.fix}
                  </span>
                  <span className="text-text-secondary">{fromGuidance(f.sources.map((s) => s.title))}</span>
                </li>
              ))}
            </ul>
          )}
          <details className="flex flex-col gap-2">
            <summary className="min-h-11 cursor-pointer py-2 font-semibold">{ORDER_TITLE}</summary>
            <p className="text-text-secondary">{ORDER_HELP}</p>
            <ol className="flex flex-col gap-1 rounded-card bg-grouped p-4 font-mono text-subhead in-[.bg-grouped]:bg-page">
              {part.order.map((line, index) => (
                <li key={index} className="break-words">
                  {line || '\u00a0'}
                </li>
              ))}
            </ol>
          </details>
        </>
      )
    default:
      return null
  }
}
