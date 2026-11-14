import { useCallback, useEffect, useRef, useState } from 'react'
import { ChevronDown, CircleStop, Plus, SkipForward } from 'lucide-react'
import { Link, useParams } from 'react-router'

import { actInInterview, getInterview, strengthenAnswer } from '../api.js'
import { Composer } from '../components/Composer.jsx'
import { buttonClass } from '../components/controls.jsx'
import { AnswerBubble, FeedbackMessage, OutcomeIcon, Point, QuestionMessage, SourceList, SystemPill, TurnLines, Typing } from '../components/interview/Messages.jsx'
import { OverflowMenu } from '../components/OverflowMenu.jsx'
import { HeaderActions, usePageHeader, usePageTitle } from '../components/shell.jsx'
import { LoadFailed, Loading, SkeletonCard, SkeletonText } from '../components/states.jsx'
import { ConfirmSheet } from '../components/Sheet.jsx'
import { ErrorMessage, TextLink } from '../components/ui.jsx'
import { pollAfter } from '../attention.js'
import { describe } from '../errors.js'
import { useDraft } from '../drafts.js'
import { MODEL_WRITTEN } from '../targetText.js'
import {
  ANSWER_LABEL,
  ANSWER_PLACEHOLDER,
  BACK_TO_LIST,
  BY_QUESTION,
  END,
  END_TITLE,
  FINISHED_NOTE,
  FOLLOW_UP_LABEL,
  MISSED,
  MOVE_ON,
  MOVE_ON_SHORT,
  NEW_PRACTICE,
  NOTHING_TO_WORK_ON,
  PREPARE_POLL_MS,
  PREPARING_NOTE,
  PREPARING_STAGES,
  REPORT_HEADING,
  REPORT_NOT_ANSWERED,
  SEND_ANSWER,
  SESSION_LOADING,
  SESSION_TITLE,
  SKIP,
  SKIP_SHORT,
  START_ANOTHER,
  STRONG,
  TO_WORK_ON,
  answeredOf,
  charactersLeft,
  coveredCount,
  endWarning,
  followUpLabel,
  forJob,
  questionHeading,
  sessionHeading,
  storiesOffered,
} from '../interviewText.js'

const panelClass = 'flex flex-col gap-3 rounded-card bg-grouped p-4 sm:p-6'

/** How many questions the student has answered: a question counts once, however many follow-ups it had. */
const answeredQuestions = (turns) => new Set(turns.filter((turn) => turn.kind === 'answer').map((turn) => turn.question)).size

// FR-06 / UC-06, version 2 (Decision 99), drawn as a chat (the redesign, phase 2). One practice session. While it is being prepared the
// screen reads it every few seconds; leaving and coming back loses nothing. Then it is a transcript: the interviewer asks, the student
// answers in the composer, the feedback arrives as the next message. Skip sits in the composer; ending is in the header's More menu behind a
// sheet. Each answer comes back with the points it covered (with the student's own words), the points a strong answer would also cover
// (with their sources), a note on the method and, at most twice, a follow-up. The points are never shown before the answer: the server does
// not send them. An answer that gets no reply because the connection stalled is checked against the stored session before anything is
// sent again. There is no score, grade, readiness, voice or "ideal answer": the screen shows only what the server sent, as plain text
// through React's escaping.
export function InterviewSession() {
  const { sessionId } = useParams()
  const [view, setView] = useState({ state: 'loading', session: null, error: null })
  // a count that reads the session again after a failed read ("Try again", T-32)
  const [reload, setReload] = useState(0)
  // the answer being written is kept on the device, one for each session, until it is sent (T-21)
  const [text, setText] = useDraft(`interview.${sessionId}`)
  const [busy, setBusy] = useState(null)
  const [alert, setAlert] = useState(null)
  // the words just sent, shown as the student's message while the answer is being read
  const [sent, setSent] = useState(null)
  // ending is final, so it asks first in a sheet (T-11)
  const [ending, setEnding] = useState(false)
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
  const ready = session?.status === 'READY'
  const answered = answeredQuestions(turns)

  // The header says whose practice this is, how far it has got and offers End in its More menu (the redesign's pushed and live header).
  usePageTitle(session !== null ? sessionHeading(session.career.title) : null)
  usePageHeader({
    subtitle: session?.jobTitle ? forJob(session.jobTitle) : null,
    progress: ready ? { done: answered, total: session.planned } : null,
  })

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'end' })
  }, [turns.length, sent])

  // One move. A reply that never came (a stalled connection) may still have been stored: the session is read again, and if it moved
  // on, that is the answer; only otherwise is the reason shown and the words put back in the box.
  const move = useCallback(
    async (action, words) => {
      if (session === null || busy !== null) {
        return
      }
      setAlert(null)
      setBusy(action)
      if (action === 'answer') {
        setSent(words)
      }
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
        setSent(null)
      }
    },
    [session, busy, sessionId, setText],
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
  const followUp = session?.current?.followUp ?? null
  const currentQuestion = session?.questions?.find((q) => q.id === session?.current?.question) ?? null
  const lastTurn = turns[turns.length - 1] ?? null

  const transcript = (
    <ol aria-label="The practice so far" className="flex flex-col gap-4">
      {(session?.questions ?? []).map((question) => (
        <li key={question.id} aria-label={questionHeading(question.number, session.planned, question.formatName)} className="flex flex-col gap-4">
          <QuestionMessage question={question} planned={session.planned} current={ready && question.id === currentQuestion?.id} />
          {turns
            .filter((turn) => turn.question === question.id)
            .map((turn) => (
              <div key={turn.n} className="flex flex-col gap-4">
                <TurnLines turn={turn} />
                {turn.feedback && (
                  <FeedbackMessage
                    turn={turn}
                    sources={sources}
                    onStronger={() => strengthen(turn.n)}
                    strengthening={busy === `stronger-${turn.n}`}
                    disabled={busy !== null}
                    onNext={ready && followUp !== null && turn === lastTurn ? () => move('move-on') : null}
                  />
                )}
              </div>
            ))}
        </li>
      ))}
    </ol>
  )

  return (
    <div className="flex max-w-content flex-col gap-4">
      {/* the heading is drawn in every state, so the screen always has its one h1 (T-17); the header above carries it for the eye */}
      <h1 className="sr-only">{session !== null ? sessionHeading(session.career.title) : SESSION_TITLE}</h1>
      {/* Decision 149: a session for a direction outside the catalogue says, once at the top, whose data it is built on */}
      {session?.career?.kind === 'direction' && <p className="text-subhead text-text-secondary">{MODEL_WRITTEN}</p>}
      {ready && (
        <HeaderActions>
          <OverflowMenu label="More" items={[{ label: END, icon: CircleStop, destructive: true, onSelect: () => setEnding(true) }]} />
        </HeaderActions>
      )}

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

      {session?.status === 'FINISHED' && session.report ? (
        <Report report={session.report} sources={sources} alert={alert} planned={session.planned} transcript={transcript} />
      ) : (
        <>
          {transcript}
          {sent !== null && <AnswerBubble>{sent}</AnswerBubble>}
          {busy === 'answer' && <Typing />}
        </>
      )}
      <div ref={bottom} />

      {ready && (
        <Composer
          id="answer"
          label={followUp !== null ? FOLLOW_UP_LABEL : ANSWER_LABEL}
          value={text}
          onChange={setText}
          onSend={() => move('answer', text.trim())}
          placeholder={ANSWER_PLACEHOLDER}
          maxLength={max}
          sendLabel={SEND_ANSWER}
          sendBlocked={busy !== null}
          disabledWhenEmpty
          status={
            <>
              <div aria-live="polite">
                <ErrorMessage>{alert}</ErrorMessage>
              </div>
              {followUp !== null && (
                <p className="text-subhead text-text-secondary">
                  <span className="font-semibold">{followUpLabel(followUp.kind)}: </span>
                  {followUp.text}
                </p>
              )}
            </>
          }
          count={charactersLeft(text.length, max)}
          leading={
            <button
              type="button"
              aria-label={followUp !== null ? MOVE_ON : SKIP}
              title={followUp !== null ? MOVE_ON : SKIP}
              disabled={busy !== null}
              onClick={() => move(followUp !== null ? 'move-on' : 'skip')}
              className="inline-flex min-h-11 items-center gap-2 rounded-full px-3 text-subhead font-semibold text-text-secondary active:bg-fill disabled:opacity-40"
            >
              <SkipForward aria-hidden="true" strokeWidth={1.75} className="size-4" />
              {followUp !== null ? MOVE_ON_SHORT : SKIP_SHORT}
            </button>
          }
        />
      )}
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
          <p>{endWarning(answered, session?.planned ?? 0)}</p>
        </ConfirmSheet>
      )}
    </div>
  )
}

/** The summary's ring: the share of the planned questions answered. A picture of progress, not a score (FR-06): it has its count beside it. */
function Ring({ done, total }) {
  const circumference = 2 * Math.PI * 9
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true" className="size-12 shrink-0">
      <circle cx="12" cy="12" r="9" fill="none" stroke="var(--color-fill)" strokeWidth="3" />
      <circle
        cx="12"
        cy="12"
        r="9"
        fill="none"
        stroke="var(--color-action)"
        strokeWidth="3"
        strokeLinecap="round"
        strokeDasharray={circumference}
        strokeDashoffset={circumference * (1 - (total > 0 ? done / total : 0))}
        transform="rotate(-90 12 12)"
      />
    </svg>
  )
}

/**
 * The session's report (T-09): a summary tile with its ring; what to work on, in the same ✓ and ○ language as the practice; then each
 * question as a row whose icon is its outcome, closed on a count of its points and opening on a tap into what it covered, what a strong
 * answer adds and what was strong. New practice leads on. There is no score anywhere (FR-06).
 */
function Report({ report, sources, alert, planned, transcript }) {
  const answered = report.questions.filter((row) => row.answered).length
  return (
    <section aria-label={REPORT_HEADING} className="flex flex-col gap-4">
      <ErrorMessage>{alert}</ErrorMessage>
      <div className="flex items-center gap-4 rounded-card bg-grouped p-4">
        <Ring done={answered} total={planned ?? report.questions.length} />
        <div className="flex min-w-0 flex-col">
          <h2 className="text-headline">{REPORT_HEADING}</h2>
          <p className="font-semibold">{answeredOf(answered, report.questions.length)}</p>
          <p className="text-subhead text-text-secondary">{FINISHED_NOTE}</p>
        </div>
      </div>
      <section aria-labelledby="report-work-on" className="flex flex-col gap-2">
        <h3 id="report-work-on" className="text-footnote font-semibold text-text-secondary">
          {TO_WORK_ON}
        </h3>
        <div className="rounded-card bg-grouped px-4 py-3">
          {report.toWorkOn.length === 0 ? (
            <p>{NOTHING_TO_WORK_ON}</p>
          ) : (
            <ul className="flex flex-col gap-2">
              {report.toWorkOn.map((item) => (
                <Point key={item}>{item}</Point>
              ))}
            </ul>
          )}
        </div>
      </section>
      <section className="flex flex-col gap-2">
        <h3 className="text-footnote font-semibold text-text-secondary">{BY_QUESTION}</h3>
        <ol className="overflow-hidden rounded-card bg-grouped">
          {report.questions.map((row, index) => (
            <li key={row.question} className={index > 0 ? 'border-t border-separator' : ''}>
              <details className="group">
                <summary className="flex min-h-14 cursor-pointer list-none items-center gap-3 px-4 py-2 active:bg-fill [&::-webkit-details-marker]:hidden">
                  <OutcomeIcon row={row} />
                  <span className="flex min-w-0 grow flex-col">
                    <h4 id={`report-question-${index}`} className="wrap-anywhere">
                      {row.text}
                    </h4>
                    <span className="text-subhead text-text-secondary">
                      {row.answered ? coveredCount(row.covered.length, row.missed.length) : REPORT_NOT_ANSWERED}
                    </span>
                  </span>
                  <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary transition-transform duration-(--duration-fast) group-open:rotate-180" />
                </summary>
                <div className="flex flex-col gap-2 px-4 pb-4 pl-12">
                  {row.answered && row.covered.length > 0 && (
                    <ul className="flex flex-col gap-1">
                      {row.covered.map((point) => (
                        <Point key={point.point} done>
                          {point.text}
                        </Point>
                      ))}
                    </ul>
                  )}
                  {row.answered && row.missed.length > 0 && (
                    <ul className="flex flex-col gap-1">
                      {row.missed.map((point) => (
                        <Point key={point.point}>
                          <span className="sr-only">{MISSED}: </span>
                          {point.text}
                          <SourceList ids={point.sources} sources={sources} />
                        </Point>
                      ))}
                    </ul>
                  )}
                  {row.answered && row.strong && (
                    <p className="text-text-secondary">
                      {STRONG}: {row.strong}
                    </p>
                  )}
                  {!row.answered && <p className="text-text-secondary">{REPORT_NOT_ANSWERED}</p>}
                </div>
              </details>
            </li>
          ))}
        </ol>
      </section>
      {report.storiesOffered > 0 && <p>{storiesOffered(report.storiesOffered)}</p>}
      <div className="flex flex-wrap gap-3">
        <Link to="/interview" className={buttonClass('primary', 'grow')}>
          <Plus aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          {NEW_PRACTICE}
        </Link>
      </div>
      <details className="group">
        <summary className="flex min-h-11 cursor-pointer list-none items-center gap-2 font-semibold text-action [&::-webkit-details-marker]:hidden">
          Read the whole practice
          <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-4 transition-transform duration-(--duration-fast) group-open:rotate-180" />
        </summary>
        <div className="pt-3">{transcript}</div>
      </details>
    </section>
  )
}
