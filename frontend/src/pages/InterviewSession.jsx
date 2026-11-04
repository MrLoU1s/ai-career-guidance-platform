import { useCallback, useEffect, useRef, useState } from 'react'
import { SendHorizontal } from 'lucide-react'
import { Link, useParams } from 'react-router'

import { actInInterview, getInterview, strengthenAnswer } from '../api.js'
import { ErrorMessage, PrimaryButton, TextLink, inputClass, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { PROJECT_NOT_BUILT, PROJECT_QUESTION } from '../recordText.js'
import {
  ANSWER_LABEL,
  ANSWER_PLACEHOLDER,
  BACK_TO_LIST,
  COVERED,
  COVERED_BEFORE,
  DRAW_FROM,
  DRAW_ON,
  END,
  EXAMPLE_NOTE,
  FINISHED_NOTE,
  FOLLOW_UP_LABEL,
  HOW_FIELD,
  MISSED,
  MOVED_ON,
  MOVE_ON,
  NOTHING_TO_WORK_ON,
  PLACEHOLDER_NOTE,
  PREPARE_POLL_MS,
  PREPARING_NOTE,
  PREPARING_STAGES,
  REPORT_HEADING,
  REPORT_NOT_ANSWERED,
  SEND_ANSWER,
  SENDING,
  SESSION_LOADING,
  SKIP,
  SKIPPED,
  SOURCE_PREFIX,
  START_ANOTHER,
  STRONG,
  STRONGER,
  STRONGER_WORKING,
  TESTS,
  TO_WORK_ON,
  WORDING_DROPPED,
  YOUR_ANSWER,
  charactersLeft,
  exampleHeading,
  followUpLabel,
  forJob,
  methodHeading,
  progressLine,
  questionHeading,
  sessionHeading,
  sourceName,
  storiesOffered,
  theJobSays,
  youSaid,
} from '../interviewText.js'

const panelClass = 'flex flex-col gap-3 rounded-2xl border border-border-tint bg-surface p-4 shadow-soft sm:p-6'

// FR-06 / UC-06, version 2 (Decision 99). One practice session. While it is being prepared the screen reads it every few seconds;
// leaving and coming back loses nothing. Then each question is shown in turn, with the requirement it tests and how the field
// interviews; the student answers, skips, moves on from a follow-up or ends. Each answer comes back with the points it covered (with
// the student's own words), the points a strong answer would also cover (with their sources), a note on the method and, at most twice,
// a follow-up. The points are never shown before the answer: the server does not send them. An answer that gets no reply because the
// connection stalled is checked against the stored session before anything is sent again. There is no score, grade, readiness,
// voice or "ideal answer": the screen shows only what the server sent, as plain text through React's escaping.
export function InterviewSession() {
  const { sessionId } = useParams()
  const [view, setView] = useState({ state: 'loading', session: null, error: null })
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(null)
  const [alert, setAlert] = useState(null)
  const bottom = useRef(null)

  useEffect(() => {
    let current = true
    let timer = null
    let preparing = false
    const read = () =>
      getInterview(sessionId)
        .then((session) => {
          if (!current) {
            return
          }
          setView({ state: 'ready', session, error: null })
          preparing = session.status === 'PREPARING'
          if (preparing) {
            timer = setTimeout(read, PREPARE_POLL_MS)
          }
        })
        .catch((error) => {
          if (!current) {
            return
          }
          // A session already shown as being prepared stays on the screen; one read that failed is tried again a little later.
          if (preparing) {
            timer = setTimeout(read, PREPARE_POLL_MS)
            return
          }
          setView((previous) => ({ state: error.status === 404 ? 'notfound' : 'failed', session: previous.session, error: describe(error) }))
        })
    read()
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [sessionId])

  const session = view.session
  const turns = session?.turns ?? []

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'end' })
  }, [turns.length])

  // One move. A reply that never came (a stalled connection) may still have been stored: the session is read again, and if it moved
  // on, that is the answer; only otherwise is the reason shown and the words put back in the box.
  const move = useCallback(
    async (action, words) => {
      if (session === null || busy !== null) {
        return
      }
      setAlert(null)
      setBusy(action)
      const seen = session.turns.length
      try {
        const next = await actInInterview(sessionId, { seen, action, text: words })
        setView({ state: 'ready', session: next, error: null })
        if (action === 'answer') {
          setText('')
        }
      } catch (error) {
        try {
          const stored = await getInterview(sessionId)
          setView({ state: 'ready', session: stored, error: null })
          if (stored.turns.length > seen) {
            if (action === 'answer') {
              setText('')
            }
            return
          }
        } catch {
          // the read failed too: the reason of the first failure is the one to show
        }
        setAlert(describe(error))
      } finally {
        setBusy(null)
      }
    },
    [session, busy, sessionId],
  )

  const strengthen = useCallback(
    async (n) => {
      if (busy !== null) {
        return
      }
      setAlert(null)
      setBusy(`stronger-${n}`)
      try {
        setView({ state: 'ready', session: await strengthenAnswer(sessionId, n), error: null })
      } catch (error) {
        setAlert(describe(error))
      } finally {
        setBusy(null)
      }
    },
    [busy, sessionId],
  )

  if (view.state === 'notfound') {
    return (
      <div className="flex flex-col gap-4">
        <ErrorMessage>{view.error}</ErrorMessage>
        <TextLink to="/interview">{BACK_TO_LIST}</TextLink>
      </div>
    )
  }

  const sources = new Map((session?.sources ?? []).map((source) => [source.id, source]))
  const max = session?.maxAnswerChars ?? 6000
  const ready = session?.status === 'READY'
  const followUp = session?.current?.followUp ?? null
  const currentQuestion = session?.questions?.find((q) => q.id === session?.current?.question) ?? null
  const canSend = ready && busy === null && text.trim() !== '' && text.length <= max

  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <div className="flex flex-col gap-2">
        <Link to="/interview" className="flex min-h-11 w-fit items-center rounded font-semibold text-ink underline underline-offset-4 hover:bg-muted-bg">
          {BACK_TO_LIST}
        </Link>
        {session !== null && (
          <>
            <h1 className="text-3xl">{sessionHeading(session.career.title)}</h1>
            {session.jobTitle && <p className="text-muted-ink">{forJob(session.jobTitle)}</p>}
            {ready && currentQuestion !== null && (
              <p className="text-muted-ink">{progressLine(currentQuestion.number, session.planned)}</p>
            )}
          </>
        )}
      </div>

      {view.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {SESSION_LOADING}
        </p>
      )}
      {view.state === 'failed' && <ErrorMessage>{view.error}</ErrorMessage>}

      {session?.status === 'PREPARING' && (
        <div className={panelClass} role="status">
          <p className="font-semibold">{PREPARING_STAGES[session.stage] ?? PREPARING_STAGES.requirements}</p>
          <p className="text-muted-ink">{PREPARING_NOTE}</p>
        </div>
      )}
      {session?.status === 'FAILED' && (
        <div className="flex flex-col gap-2">
          <ErrorMessage>{session.failure}</ErrorMessage>
          <TextLink to="/interview">{START_ANOTHER}</TextLink>
        </div>
      )}

      {(session?.questions ?? []).map((question) => (
        <section key={question.id} aria-label={questionHeading(question.number, session.planned, question.formatName)} className="flex flex-col gap-3">
          <QuestionCard question={question} planned={session.planned} current={ready && question.id === currentQuestion?.id} />
          {turns
            .filter((turn) => turn.question === question.id)
            .map((turn) => (
              <Turn
                key={turn.n}
                turn={turn}
                sources={sources}
                onStronger={() => strengthen(turn.n)}
                strengthening={busy === `stronger-${turn.n}`}
                disabled={busy !== null}
              />
            ))}
        </section>
      ))}
      <div ref={bottom} />

      {ready && (
        <form
          onSubmit={(event) => {
            event.preventDefault()
            if (canSend) {
              move('answer', text.trim())
            }
          }}
          className="flex flex-col gap-3"
        >
          <div aria-live="polite">
            <ErrorMessage>{alert}</ErrorMessage>
          </div>
          {followUp !== null && (
            <p className="rounded-xl border-l-4 border-primary bg-tint p-3">
              <span className="font-semibold">{followUpLabel(followUp.kind)}: </span>
              {followUp.text}
            </p>
          )}
          <label htmlFor="answer" className="font-semibold">
            {followUp !== null ? FOLLOW_UP_LABEL : ANSWER_LABEL}
          </label>
          <textarea
            id="answer"
            rows={6}
            maxLength={max}
            value={text}
            disabled={busy !== null}
            placeholder={ANSWER_PLACEHOLDER}
            aria-describedby="answer-count"
            onChange={(event) => setText(event.target.value)}
            className={`${inputClass} resize-y`}
          />
          <p id="answer-count" className="text-sm text-muted-ink">
            {charactersLeft(text.length, max)}
          </p>
          <div className="flex flex-wrap gap-3">
            <PrimaryButton type="submit" disabled={!canSend} className="flex min-h-11 items-center gap-2">
              <SendHorizontal aria-hidden="true" className="size-5" />
              {busy === 'answer' ? SENDING : SEND_ANSWER}
            </PrimaryButton>
            <button
              type="button"
              className={`${secondaryButtonClass} min-h-11`}
              disabled={busy !== null}
              onClick={() => move(followUp !== null ? 'move-on' : 'skip')}
            >
              {followUp !== null ? MOVE_ON : SKIP}
            </button>
            <button type="button" className={`${secondaryButtonClass} min-h-11`} disabled={busy !== null} onClick={() => move('end')}>
              {END}
            </button>
          </div>
        </form>
      )}

      {session?.status === 'FINISHED' && session.report && <Report report={session.report} sources={sources} alert={alert} />}
    </div>
  )
}

function QuestionCard({ question, planned, current }) {
  return (
    <div className={`${panelClass} ${current ? 'border-primary' : ''}`}>
      <h2 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">
        {questionHeading(question.number, planned, question.formatName)}
      </h2>
      <p className="text-lg">{question.text}</p>
      {question.project && (
        <div className="flex flex-col gap-1 text-sm">
          <p className="text-muted-ink">
            {PROJECT_QUESTION}
            {question.project.title}
          </p>
          {question.project.status !== 'built' && (
            <p role="note" className="rounded-lg bg-tint px-4 py-2">
              {PROJECT_NOT_BUILT}
            </p>
          )}
        </div>
      )}
      {question.requirement && (
        <p className="text-sm text-muted-ink">
          {TESTS}: {question.requirement}
          {question.requirementQuote ? `. ${theJobSays(question.requirementQuote)}` : ''}
        </p>
      )}
      {current && question.drawOn?.length > 0 && (
        <div className="flex flex-col gap-1 rounded-xl bg-tint p-3">
          <p className="font-semibold">{DRAW_ON}</p>
          <ul className="flex flex-col gap-1">
            {question.drawOn.map((item) => (
              <li key={`${item.from}-${item.text}`}>
                <span className="text-sm text-muted-ink">{DRAW_FROM[item.from] ?? item.from}: </span>
                {item.text}
              </li>
            ))}
          </ul>
        </div>
      )}
      {question.formatSources?.length > 0 && (
        <p className="text-xs text-muted-ink">
          {HOW_FIELD}:{' '}
          {question.formatSources.map((source, i) => (
            <span key={source.url}>
              {i > 0 ? '; ' : ''}
              <a href={source.url} target="_blank" rel="noreferrer" className="underline underline-offset-2">
                {source.publisher}
              </a>
            </span>
          ))}
        </p>
      )}
    </div>
  )
}

function SourceList({ ids, sources }) {
  const named = (ids ?? []).map((id) => sources.get(id)).filter(Boolean)
  if (named.length === 0) {
    return null
  }
  return (
    <span className="text-sm text-muted-ink">
      {' '}
      ({SOURCE_PREFIX}{' '}
      {named.map((source, i) => (
        <span key={source.id}>
          {i > 0 ? '; ' : ''}
          {source.url ? (
            <a href={source.url} target="_blank" rel="noreferrer" className="underline underline-offset-2">
              {sourceName(source)}
            </a>
          ) : (
            sourceName(source)
          )}
        </span>
      ))}
      )
    </span>
  )
}

function Turn({ turn, sources, onStronger, strengthening, disabled }) {
  const feedback = turn.feedback
  return (
    <div className="flex flex-col gap-3">
      {turn.followUp && (
        <p className="text-sm text-muted-ink">
          {followUpLabel('dig')}: {turn.followUp}
        </p>
      )}
      {turn.kind === 'skip' && <p className="text-muted-ink">{SKIPPED}</p>}
      {turn.kind === 'moved-on' && <p className="text-muted-ink">{MOVED_ON}</p>}
      {(turn.kind === 'answer' || turn.kind === 'distress') && (
        <div className="ml-auto max-w-[90%] whitespace-pre-wrap break-words rounded-2xl bg-muted-bg p-4">
          <p className="sr-only">{YOUR_ANSWER}</p>
          {turn.text}
        </div>
      )}
      {turn.kind === 'distress' && <p className="rounded-2xl border border-border-tint bg-tint p-4">{turn.reply}</p>}
      {feedback && (
        <div className={panelClass}>
          {feedback.covered.length > 0 && (
            <div>
              <h3 className="font-semibold">{COVERED}</h3>
              <ul className="list-disc pl-6">
                {feedback.covered.map((point) => (
                  <li key={point.point}>
                    {point.text}
                    <span className="block text-sm text-muted-ink">{youSaid(point.quote)}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}
          {feedback.coveredBefore?.length > 0 && (
            <div>
              <h3 className="font-semibold">{COVERED_BEFORE}</h3>
              <ul className="list-disc pl-6">
                {feedback.coveredBefore.map((point) => (
                  <li key={point.point}>{point.text}</li>
                ))}
              </ul>
            </div>
          )}
          {feedback.missed.length > 0 && (
            <div>
              <h3 className="font-semibold">{MISSED}</h3>
              <ul className="list-disc pl-6">
                {feedback.missed.map((point) => (
                  <li key={point.point}>
                    {point.text}
                    <SourceList ids={point.sources} sources={sources} />
                  </li>
                ))}
              </ul>
            </div>
          )}
          {feedback.method && (
            <div>
              <h3 className="font-semibold">{methodHeading(feedback.method.label)}</h3>
              {feedback.method.parts?.length > 0 && <p className="text-sm text-muted-ink">{feedback.method.parts.join(' · ')}</p>}
              <p>{feedback.method.note}</p>
            </div>
          )}
          {feedback.strong && (
            <div>
              <h3 className="font-semibold">{STRONG}</h3>
              <p>{feedback.strong}</p>
            </div>
          )}
          {feedback.illustration && (
            <details className="rounded-xl bg-tint p-3">
              <summary className="min-h-11 cursor-pointer font-semibold">{exampleHeading(feedback.illustration.method)}</summary>
              <p className="mt-2">{feedback.illustration.text}</p>
              <p className="mt-1 text-sm text-muted-ink">{EXAMPLE_NOTE}</p>
            </details>
          )}
          {feedback.wordingDropped && <p className="text-sm text-muted-ink">{WORDING_DROPPED}</p>}
          {turn.stronger?.text && (
            <div className="rounded-xl bg-tint p-3">
              <h3 className="font-semibold">{turn.stronger.heading}</h3>
              <p className="whitespace-pre-wrap">{turn.stronger.text}</p>
              {/* Decision 100(e): a version that goes beyond the answer says so, in the server's words */}
              {turn.stronger.notice && (
                <p role="note" className="mt-2 font-semibold">
                  {turn.stronger.notice}
                </p>
              )}
              <p className="mt-1 text-sm text-muted-ink">{PLACEHOLDER_NOTE}</p>
            </div>
          )}
          {turn.stronger?.refused && <p className="text-muted-ink">{turn.stronger.refused}</p>}
          {turn.canStrengthen && (
            <button type="button" className={`${secondaryButtonClass} min-h-11 w-fit`} onClick={onStronger} disabled={disabled}>
              {strengthening ? STRONGER_WORKING : STRONGER}
            </button>
          )}
        </div>
      )}
    </div>
  )
}

function Report({ report, sources, alert }) {
  return (
    <section aria-label={REPORT_HEADING} className={panelClass}>
      <ErrorMessage>{alert}</ErrorMessage>
      <h2 className="text-xl">{REPORT_HEADING}</h2>
      <p>{FINISHED_NOTE}</p>
      <ol className="flex list-decimal flex-col gap-3 pl-6">
        {report.questions.map((row) => (
          <li key={row.question}>
            <p className="font-semibold">{row.text}</p>
            {!row.answered && <p className="text-muted-ink">{REPORT_NOT_ANSWERED}</p>}
            {row.answered && row.covered.length > 0 && (
              <p>
                {COVERED}: {row.covered.map((point) => point.text).join('; ')}
              </p>
            )}
            {row.answered && row.missed.length > 0 && (
              <p>
                {MISSED}:{' '}
                {row.missed.map((point, i) => (
                  <span key={point.point}>
                    {i > 0 ? '; ' : ''}
                    {point.text}
                    <SourceList ids={point.sources} sources={sources} />
                  </span>
                ))}
              </p>
            )}
            {row.answered && row.strong && (
              <p className="text-muted-ink">
                {STRONG}: {row.strong}
              </p>
            )}
          </li>
        ))}
      </ol>
      <div>
        <h3 className="font-semibold">{TO_WORK_ON}</h3>
        {report.toWorkOn.length === 0 ? (
          <p>{NOTHING_TO_WORK_ON}</p>
        ) : (
          <ul className="list-disc pl-6">
            {report.toWorkOn.map((item) => (
              <li key={item}>{item}</li>
            ))}
          </ul>
        )}
      </div>
      {report.storiesOffered > 0 && <p>{storiesOffered(report.storiesOffered)}</p>}
      <TextLink to="/interview">{START_ANOTHER}</TextLink>
    </section>
  )
}
