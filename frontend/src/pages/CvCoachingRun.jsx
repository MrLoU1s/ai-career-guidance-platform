import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router'

import { addCoachingProject, getCoachingRun, startConversation } from '../api.js'
import { ADDED_TO_CV, ADD_TO_CV, RECORD_LINK, addedToVersion } from '../recordText.js'
import { ErrorMessage, TextLink, secondaryButtonClass } from '../components/ui.jsx'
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
  formatWhen,
  fromGuidance,
  lookAtText,
  theJobSays,
  yourLine,
} from '../coachingText.js'
import { describe } from '../errors.js'

const panelClass = 'flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft'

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
          {state.message} <TextLink to="/cv-coaching/record">{RECORD_LINK}</TextLink>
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

  useEffect(() => {
    let current = true
    let timer = null
    const read = () =>
      getCoachingRun(coachingRunId)
        .then((run) => {
          if (!current) {
            return
          }
          setView({ state: 'ready', run, error: null })
          if (run.status === 'RUNNING') {
            timer = setTimeout(read, RUN_POLL_MS)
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
              : { state: 'failed', run: previous.run, error: describe(error) },
          )
          if (error?.status !== 404) {
            timer = setTimeout(read, RUN_POLL_MS * 2)
          }
        })
    setView({ state: 'loading', run: null, error: null })
    read()
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [coachingRunId])

  // Item G4: a conversation that starts about this run. The assistant explains it; it never writes new lines for the CV.
  async function discuss() {
    setDiscussError(null)
    try {
      const created = await startConversation({ flow: 'cv-coaching', coachingRunId: Number(coachingRunId) })
      navigate(`/guidance/${created.conversationId}`)
    } catch (error) {
      setDiscussError(describe(error))
    }
  }

  const run = view.run
  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-3xl">{HEADING}</h1>
      <p>
        <TextLink to="/cv-coaching">{START_NEW}</TextLink>
      </p>
      {view.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {LOADING_RUN}
        </p>
      )}
      {view.state === 'failed' && <ErrorMessage>{view.error}</ErrorMessage>}
      {run && (
        <section aria-labelledby="run-heading" className="flex max-w-3xl flex-col gap-6">
          <div className="flex flex-col gap-2">
            <h2 id="run-heading" className="text-xl">
              {RUN_HEADING(formatWhen(run.createdAt))}
            </h2>
            <p className="text-muted-ink">{RUN_FOR(run)}</p>
            {run.status === 'RUNNING' && (
              <p role="status" className="rounded-lg bg-tint px-4 py-2">
                {RUNNING}
              </p>
            )}
            {run.status === 'FAILED' && <p className="rounded-lg bg-tint px-4 py-2">{INTERRUPTED}</p>}
            {run.status !== 'RUNNING' && (
              <div className="flex flex-col items-start gap-2">
                <button type="button" onClick={discuss} className={`${secondaryButtonClass} min-h-11`}>
                  {DISCUSS}
                </button>
                <ErrorMessage>{discussError}</ErrorMessage>
              </div>
            )}
          </div>
          {PART_ORDER.map((name) => (
            <Part key={name} name={name} part={run.parts[name]} run={run} />
          ))}
          <p className="text-muted-ink">{OUTSIDE_KENYA}</p>
        </section>
      )}
    </div>
  )
}

function Part({ name, part, run }) {
  const id = `part-${name}`
  const status = part?.status ?? 'pending'
  return (
    <section aria-labelledby={id} aria-busy={status === 'running'} className={panelClass}>
      <h3 id={id} className="text-xl">
        {PART_TITLES[name]}
      </h3>
      {status === 'pending' && <p className="text-muted-ink">{PART_PENDING}</p>}
      {status === 'running' && <p className="text-muted-ink">{PART_RUNNING}</p>}
      {status === 'failed' && <p className="rounded-lg bg-tint px-4 py-2">{part.message}</p>}
      {status === 'absent' && <p className="text-muted-ink">{SCREENING_ABSENT}</p>}
      {status === 'done' && <PartBody name={name} part={part} run={run} />}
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
          {part.from === 'career' && <p className="text-muted-ink">{FROM_CAREER}</p>}
          <ul className="flex flex-col gap-3">
            {part.items.map((r) => (
              <li key={r.id} className="flex flex-col gap-1 break-words">
                <span>
                  <span className="font-semibold">{r.text}</span>{' '}
                  <span className="text-muted-ink">· {r.need === 'preferred' ? PREFERRED : REQUIRED}</span>
                </span>
                {r.quote && <span className="text-muted-ink">{theJobSays(r.quote)}</span>}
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
                <span className={e.status === 'missing' ? 'text-ink' : 'text-primary'}>· {STATUS_WORDS[e.status]}</span>
              </span>
              {e.quotes.map((quote) => (
                <span key={quote} className="text-muted-ink">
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
          {part.items.length === 0 && <p className="text-muted-ink">{NO_GAPS}</p>}
          <ul className="flex flex-col gap-6">
            {part.items.map((p, index) => (
              <li key={p.requirement} className="flex flex-col gap-2 break-words">
                <h4 className="text-lg font-semibold">{p.title}</h4>
                <p className="text-muted-ink">{PROJECT_FOR(textOf(p.requirement))}</p>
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
                <p className="text-muted-ink">{WEEKS(p.weeks)}</p>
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
                    <p role="note" className="rounded-lg bg-tint px-4 py-2">
                      {PROJECT_NOTICE}
                    </p>
                  </div>
                )}
                <AddToCv index={index} />
                {p.data && (
                  <p>
                    <span className="font-semibold">{DATA_FROM}:</span>{' '}
                    <a href={p.data.url} target="_blank" rel="noreferrer noopener" className="text-primary underline">
                      {p.data.name}
                    </a>{' '}
                    <span className="text-muted-ink">({p.data.publisher})</span>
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
                  <li key={skill} className="rounded-full bg-muted-bg px-4 py-2 text-ink">
                    {skill}
                  </li>
                ))}
              </ul>
            </div>
          )}
        </>
      )
    case 'rewrites':
      return (
        <>
          {part.items.length === 0 && <p className="text-muted-ink">{NO_REWRITES}</p>}
          <ul className="flex flex-col gap-4">
            {part.items.map((w) => (
              <li key={w.original} className="flex flex-col gap-1 break-words">
                <span className="text-muted-ink">
                  {ORIGINAL}: {w.original}
                </span>
                <span>
                  <span className="font-semibold">{REWRITE}:</span> {w.rewrite}
                </span>
                {w.why && <span className="text-muted-ink">{w.why}</span>}
                {w.adds?.length > 0 && (
                  <span role="note" className="rounded-lg bg-tint px-4 py-2">
                    {addsNote(w.adds)}
                  </span>
                )}
              </li>
            ))}
          </ul>
          {part.items.length > 0 && <p className="text-muted-ink">{PLACEHOLDER_NOTE}</p>}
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
          <div className="flex flex-col gap-1 text-muted-ink">
            <p className="font-semibold text-ink">{SOURCES}</p>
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
          <p className="text-muted-ink">{ANALYSIS_NOTE}</p>
          <ul className="flex flex-col gap-2">
            {part.analysis.shows.map((statement) => (
              <li key={statement} className="break-words">
                {statement}
              </li>
            ))}
          </ul>
          <h4 className="text-lg font-semibold">{LOOK_AT_TITLE}</h4>
          {part.analysis.lookAt.length === 0 ? (
            <p className="text-muted-ink">{NOTHING_TO_LOOK_AT}</p>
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
          <p className="text-muted-ink">{SCREENING_NOTE}</p>
          {part.findings.length === 0 ? (
            <p className="text-muted-ink">{NOTHING_TO_FIX}</p>
          ) : (
            <ul className="flex flex-col gap-4">
              {part.findings.map((f) => (
                <li key={f.kind} className="flex flex-col gap-1 break-words">
                  <span>{f.finding}</span>
                  {f.quotes.map((quote) => (
                    <span key={quote} className="text-muted-ink">
                      {yourLine(quote)}
                    </span>
                  ))}
                  <span>
                    <span className="font-semibold">{FIX}:</span> {f.fix}
                  </span>
                  <span className="text-muted-ink">{fromGuidance(f.sources.map((s) => s.title))}</span>
                </li>
              ))}
            </ul>
          )}
          <details className="flex flex-col gap-2">
            <summary className="min-h-11 cursor-pointer py-2 font-semibold">{ORDER_TITLE}</summary>
            <p className="text-muted-ink">{ORDER_HELP}</p>
            <ol className="flex flex-col gap-1 rounded-lg bg-muted-bg p-4 font-mono text-sm">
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
