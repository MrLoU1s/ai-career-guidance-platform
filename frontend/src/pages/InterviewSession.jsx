import { useCallback, useEffect, useRef, useState } from 'react'
import { CircleStop, SendHorizontal } from 'lucide-react'
import { Link, useParams } from 'react-router'

import { actInInterview, getInterview, strengthenAnswer } from '../api.js'
import { Disclosure } from '../components/Disclosure.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { LoadFailed, Loading, SkeletonCard, SkeletonText } from '../components/states.jsx'
import { ConfirmSheet } from '../components/Sheet.jsx'
import { ErrorMessage, PrimaryButton, TextLink, inputClass, noteClass, secondaryButtonClass } from '../components/ui.jsx'
import { pollAfter } from '../attention.js'
import { describe } from '../errors.js'
import { useDraft } from '../drafts.js'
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
  END_TITLE,
  END_WARNING,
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
  BY_QUESTION,
  REPORT_HEADING,
  answeredOf,
  coveredCount,
  REPORT_NOT_ANSWERED,
  NEEDS_ANSWER,
  SEND_ANSWER,
  SENDING,
  SESSION_LOADING,
  SESSION_TITLE,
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

const panelClass = 'flex flex-col gap-3 rounded-card bg-grouped p-4 sm:p-6'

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
  // a count that reads the session again after a failed read ("Try again", T-32)
  const [reload, setReload] = useState(0)
  // the answer being written is kept on the device, one for each session, until it is sent (T-21)
  const [text, setText] = useDraft(`interview.${sessionId}`)
  const [busy, setBusy] = useState(null)
  const [alert, setAlert] = useState(null)
  // ending is final, so it asks first in a sheet (T-11)
  const [ending, setEnding] = useState(false)
  // "Send answer" says what it needs when pressed with the box empty (T-03)
  const toSend = useMissing([{ field: 'answer', missing: text.trim() === '', say: NEEDS_ANSWER }])
  const bottom = useRef(null)

  useEffect(() => {
    let current = true
    // a hidden tab does not read: it reads once, when it is shown again (T-23)
    let stopTimer = () => {}
    const later = (ms) => {
      stopTimer = pollAfter(ms, read)
    }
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
            later(PREPARE_POLL_MS)
          }
        })
        .catch((error) => {
          if (!current) {
            return
          }
          // A session already shown as being prepared stays on the screen; one read that failed is tried again a little later.
          if (preparing) {
            later(PREPARE_POLL_MS)
            return
          }
          setView((previous) => ({ state: error.status === 404 ? 'notfound' : 'failed', session: previous.session, error: describe(error) }))
        })
    setView((previous) => (previous.state === 'failed' ? { state: 'loading', session: previous.session, error: null } : previous))
    read()
    return () => {
      current = false
      stopTimer()
    }
  }, [sessionId, reload])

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
        <h1 className="text-title-1">{SESSION_TITLE}</h1>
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

  return (
    <div className="flex max-w-content flex-col gap-6">
      <div className="flex flex-col gap-2">
        <Link to="/interview" className="flex min-h-11 w-fit items-center rounded-control font-semibold text-text underline underline-offset-4 hover:bg-fill active:bg-fill active:duration-0">
          {BACK_TO_LIST}
        </Link>
        {/* the heading is drawn in every state, so the screen always has its one h1 (T-17); the route's own until the career arrives */}
        <h1 className="text-title-1">{session !== null ? sessionHeading(session.career.title) : SESSION_TITLE}</h1>
        {session !== null && (
          <>
            {session.jobTitle && <p className="text-text-secondary">{forJob(session.jobTitle)}</p>}
            {ready && currentQuestion !== null && (
              <p className="text-text-secondary">{progressLine(currentQuestion.number, session.planned)}</p>
            )}
          </>
        )}
      </div>

      {view.state === 'loading' && (
        <Loading what={SESSION_LOADING}>
          <SkeletonCard lines={2} />
          <SkeletonText lines={3} />
        </Loading>
      )}
      {view.state === 'failed' && (
        <LoadFailed what="This practice session" onRetry={() => setReload((count) => count + 1)}>
          {view.error}
        </LoadFailed>
      )}

      {session?.status === 'PREPARING' && (
        <div className={panelClass} role="status">
          <p className="font-semibold">{PREPARING_STAGES[session.stage] ?? PREPARING_STAGES.requirements}</p>
          <p className="text-text-secondary">{PREPARING_NOTE}</p>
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
            if (busy === null && !toSend.check()) {
              move('answer', text.trim())
            }
          }}
          className="flex flex-col gap-3"
        >
          <div aria-live="polite">
            <ErrorMessage>{alert}</ErrorMessage>
          </div>
          {followUp !== null && (
            <p className={noteClass}>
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
            {...toSend.field('answer', 'answer-count')}
            onChange={(event) => setText(event.target.value)}
            className={`${inputClass} resize-y`}
          />
          <MissingNote need={toSend} field="answer" />
          <p id="answer-count" className="text-subhead text-text-secondary">
            {charactersLeft(text.length, max)}
          </p>
          <div className="flex flex-wrap gap-3">
            <PrimaryButton type="submit" busy={busy === 'answer'} disabled={busy !== null && busy !== 'answer'}>
              {busy !== 'answer' && <SendHorizontal aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />}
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
            <button type="button" className={`${secondaryButtonClass} min-h-11`} disabled={busy !== null} onClick={() => setEnding(true)}>
              {END}
            </button>
          </div>
        </form>
      )}

      {session?.status === 'FINISHED' && session.report && <Report report={session.report} sources={sources} alert={alert} />}
      {ending && (
        <ConfirmSheet
          title={END_TITLE}
          confirm={END}
          icon={CircleStop}
          keep="Keep practising"
          onClose={() => setEnding(false)}
          onConfirm={async () => {
            // the move says any failure on the page itself, under the sheet, which then closes either way
            await move('end')
            setEnding(false)
          }}
        >
          <p>{END_WARNING}</p>
        </ConfirmSheet>
      )}
    </div>
  )
}

function QuestionCard({ question, planned, current }) {
  return (
    <div className={panelClass}>
      <h2 className="text-subhead font-semibold text-text-secondary">
        {questionHeading(question.number, planned, question.formatName)}
      </h2>
      <p className="text-title-3">{question.text}</p>
      {question.project && (
        <div className="flex flex-col gap-1 text-subhead">
          <p className="text-text-secondary">
            {PROJECT_QUESTION}
            {question.project.title}
          </p>
          {question.project.status !== 'built' && (
            <p role="note" className={noteClass}>
              {PROJECT_NOT_BUILT}
            </p>
          )}
        </div>
      )}
      {question.requirement && (
        <p className="text-subhead text-text-secondary">
          {TESTS}: {question.requirement}
          {question.requirementQuote ? `. ${theJobSays(question.requirementQuote)}` : ''}
        </p>
      )}
      {current && question.drawOn?.length > 0 && (
        <div className={`flex flex-col gap-1 ${noteClass}`}>
          <p className="font-semibold">{DRAW_ON}</p>
          <ul className="flex flex-col gap-1">
            {question.drawOn.map((item) => (
              <li key={`${item.from}-${item.text}`}>
                <span className="text-subhead text-text-secondary">{DRAW_FROM[item.from] ?? item.from}: </span>
                {item.text}
              </li>
            ))}
          </ul>
        </div>
      )}
      {question.formatSources?.length > 0 && (
        <p className="text-footnote text-text-secondary">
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
    <span className="text-subhead text-text-secondary">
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
        <p className="text-subhead text-text-secondary">
          {followUpLabel('dig')}: {turn.followUp}
        </p>
      )}
      {turn.kind === 'skip' && <p className="text-text-secondary">{SKIPPED}</p>}
      {turn.kind === 'moved-on' && <p className="text-text-secondary">{MOVED_ON}</p>}
      {(turn.kind === 'answer' || turn.kind === 'distress') && (
        <div className="ml-auto max-w-[85%] whitespace-pre-wrap break-words rounded-card bg-grouped px-4 py-3 in-[.bg-grouped]:bg-page lg:max-w-[75%]">
          <p className="sr-only">{YOUR_ANSWER}</p>
          {turn.text}
        </div>
      )}
      {turn.kind === 'distress' && <p className={noteClass}>{turn.reply}</p>}
      {feedback && (
        <div className={panelClass}>
          {feedback.covered.length > 0 && (
            <div>
              <h3 className="font-semibold">{COVERED}</h3>
              <ul className="list-disc pl-6">
                {feedback.covered.map((point) => (
                  <li key={point.point}>
                    {point.text}
                    <span className="block text-subhead text-text-secondary">{youSaid(point.quote)}</span>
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
              {feedback.method.parts?.length > 0 && <p className="text-subhead text-text-secondary">{feedback.method.parts.join(' · ')}</p>}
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
            <details className={noteClass}>
              <summary className="min-h-11 cursor-pointer font-semibold">{exampleHeading(feedback.illustration.method)}</summary>
              <p className="mt-2">{feedback.illustration.text}</p>
              <p className="mt-1 text-subhead text-text-secondary">{EXAMPLE_NOTE}</p>
            </details>
          )}
          {feedback.wordingDropped && <p className="text-subhead text-text-secondary">{WORDING_DROPPED}</p>}
          {turn.stronger?.text && (
            <div className={noteClass}>
              <h3 className="font-semibold">{turn.stronger.heading}</h3>
              <p className="whitespace-pre-wrap">{turn.stronger.text}</p>
              {/* Decision 100(e): a version that goes beyond the answer says so, in the server's words */}
              {turn.stronger.notice && (
                <p role="note" className="mt-2 font-semibold">
                  {turn.stronger.notice}
                </p>
              )}
              <p className="mt-1 text-subhead text-text-secondary">{PLACEHOLDER_NOTE}</p>
            </div>
          )}
          {turn.stronger?.refused && <p className="text-text-secondary">{turn.stronger.refused}</p>}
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

/**
 * The session's report, in sections (T-09): what to work on first, since that is what the student comes for; then each question, closed on
 * its text and a count of what the answer covered, opening on a tap into what it covered, what a strong answer adds and what was strong.
 * There is no score anywhere (FR-06).
 */
function Report({ report, sources, alert }) {
  return (
    <section aria-label={REPORT_HEADING} className={panelClass}>
      <ErrorMessage>{alert}</ErrorMessage>
      <h2 className="text-title-2">{REPORT_HEADING}</h2>
      <p>{FINISHED_NOTE}</p>
      <p className="text-headline">{answeredOf(report.questions.filter((row) => row.answered).length, report.questions.length)}</p>
      <section aria-labelledby="report-work-on" className="flex flex-col gap-2 rounded-card bg-page p-4">
        <h3 id="report-work-on" className="font-semibold">
          {TO_WORK_ON}
        </h3>
        {report.toWorkOn.length === 0 ? (
          <p>{NOTHING_TO_WORK_ON}</p>
        ) : (
          <ul className="list-disc pl-6">
            {report.toWorkOn.map((item) => (
              <li key={item}>{item}</li>
            ))}
          </ul>
        )}
      </section>
      <h3 className="text-title-3">{BY_QUESTION}</h3>
      <ol className="flex list-decimal flex-col gap-2 pl-6">
        {report.questions.map((row, index) => (
          <li key={row.question}>
            <Disclosure
              titleId={`report-question-${index}`}
              title={row.text}
              level="h4"
              titleClass="text-headline"
              status={row.answered ? coveredCount(row.covered.length, row.missed.length) : REPORT_NOT_ANSWERED}
              className="bg-page"
            >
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
                <p className="text-text-secondary">
                  {STRONG}: {row.strong}
                </p>
              )}
              {!row.answered && <p className="text-text-secondary">{REPORT_NOT_ANSWERED}</p>}
            </Disclosure>
          </li>
        ))}
      </ol>
      {report.storiesOffered > 0 && <p>{storiesOffered(report.storiesOffered)}</p>}
      <TextLink to="/interview">{START_ANOTHER}</TextLink>
    </section>
  )
}
