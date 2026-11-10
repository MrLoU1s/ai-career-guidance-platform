import { Check, ChevronDown, Circle, Handshake, SkipForward } from 'lucide-react'

import { LogoMark } from '../LogoMark.jsx'
import { ActionChip } from '../controls.jsx'
import { PROJECT_NOT_BUILT, PROJECT_QUESTION } from '../../recordText.js'
import {
  COVERED,
  COVERED_BEFORE,
  DRAW_FROM,
  DRAW_ON,
  EXAMPLE_NOTE,
  HOW_FIELD,
  MISSED,
  MOVED_ON,
  NEXT_QUESTION,
  PLACEHOLDER_NOTE,
  SKIPPED,
  SOURCE_PREFIX,
  STRONG,
  STRONGER,
  STRONGER_WORKING,
  TESTS,
  TYPING,
  WHY_ASKED,
  WORDING_DROPPED,
  YOUR_ANSWER,
  exampleHeading,
  followUpLabel,
  methodHeading,
  questionHeading,
  sourceName,
  theJobSays,
  youSaid,
} from '../../interviewText.js'

// The pieces of a practice session read as a chat (the redesign, phase 2): the interviewer's question, the student's answer, the feedback as
// the next message. Every word still comes from the server or from interviewText.js; nothing here is a score. `data-bubble` and `data-avatar`
// are what Settings > Appearance's chat style (bubbles or flat, avatar on or off) reads.

/** The small round avatar at the head of a message from the interviewer (a handshake) or the coach (the mark). */
function Avatar({ kind }) {
  return (
    <span data-avatar className="mt-1 inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-action text-on-action" aria-hidden="true">
      {kind === 'coach' ? <LogoMark size={20} tile={false} /> : <Handshake strokeWidth={1.75} className="size-4" />}
    </span>
  )
}

function Message({ kind, children }) {
  return (
    <div className="flex items-start gap-3">
      <Avatar kind={kind} />
      <div className="flex min-w-0 grow flex-col gap-2">{children}</div>
    </div>
  )
}

/** The student's own words, on the right. */
export function AnswerBubble({ children }) {
  return (
    <div
      data-bubble="user"
      className="ml-auto max-w-[85%] whitespace-pre-wrap wrap-anywhere rounded-bubble rounded-br-control bg-fill px-4 py-3 lg:max-w-[75%]"
    >
      <p className="sr-only">{YOUR_ANSWER}</p>
      {children}
    </div>
  )
}

/** A line between messages: a skipped question, a follow-up moved on from. */
export function SystemPill({ children }) {
  return <p className="self-center rounded-full bg-grouped px-4 py-1 text-footnote text-text-secondary">{children}</p>
}

/** Three dots and the words beside them while the answer is read: dots are never the only sign that something is happening. */
export function Typing() {
  return (
    <Message kind="coach">
      <p role="status" aria-label={TYPING} className="inline-flex items-center gap-2 py-2 text-subhead text-text-secondary">
        <span aria-hidden="true" className="inline-flex gap-1">
          {[0, 1, 2].map((dot) => (
            <i key={dot} style={{ animationDelay: `${dot * 0.2}s` }} className="typing-dot size-[8px] rounded-full bg-text-secondary" />
          ))}
        </span>
        <span aria-hidden="true">{TYPING}…</span>
      </p>
    </Message>
  )
}

/** The interviewer's question: an eyebrow, the question, and "Why this is asked" closed on what it tests, what to draw on and how the field interviews. */
export function QuestionMessage({ question, planned, current }) {
  const hasWhy = question.requirement || (current && question.drawOn?.length > 0) || question.formatSources?.length > 0
  return (
    <Message kind="interviewer">
      <h2 className="text-footnote font-semibold text-text-secondary">{questionHeading(question.number, planned, question.formatName)}</h2>
      <p className="text-reading">{question.text}</p>
      {question.project && (
        <div className="flex flex-col gap-1 text-subhead">
          <p className="text-text-secondary">
            {PROJECT_QUESTION}
            {question.project.title}
          </p>
          {question.project.status !== 'built' && (
            <p role="note" className="rounded-card bg-grouped px-4 py-3">
              {PROJECT_NOT_BUILT}
            </p>
          )}
        </div>
      )}
      {hasWhy && (
        <details className="group">
          <summary className="inline-flex min-h-11 cursor-pointer list-none items-center gap-1 font-semibold text-action [&::-webkit-details-marker]:hidden">
            {WHY_ASKED}
            <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-4 transition-transform duration-(--duration-fast) group-open:rotate-180" />
          </summary>
          <div className="flex flex-col gap-3 border-l-2 border-separator py-1 pl-4 text-subhead">
            {question.requirement && (
              <p>
                <span className="font-semibold">{TESTS}:</span> {question.requirement}
                {question.requirementQuote ? `. ${theJobSays(question.requirementQuote)}` : ''}
              </p>
            )}
            {current && question.drawOn?.length > 0 && (
              <div className="flex flex-col gap-1">
                <p className="font-semibold">{DRAW_ON}</p>
                <ul className="flex flex-col gap-1">
                  {question.drawOn.map((item) => (
                    <li key={`${item.from}-${item.text}`}>
                      <span className="text-text-secondary">{DRAW_FROM[item.from] ?? item.from}: </span>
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
        </details>
      )}
    </Message>
  )
}

export function SourceList({ ids, sources }) {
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

/** ✓ for a point covered, ○ for one still missing: the same two marks in the session and in the report. */
export function Point({ done, children, quote = null }) {
  const Icon = done ? Check : Circle
  return (
    <li className="flex items-start gap-2">
      <Icon aria-hidden="true" strokeWidth={done ? 2 : 1.75} className={`mt-1 size-[1.125rem] shrink-0 ${done ? 'text-action' : 'text-clay'}`} />
      <span className="min-w-0">
        {children}
        {quote && <span className="block text-subhead text-text-secondary">{quote}</span>}
      </span>
    </li>
  )
}

/**
 * The feedback as the next message: ✓ covered (with the student's own line), ○ missing (with its sources), the method, what was strong,
 * an example, a stronger version if asked for; then the chips. The server decides what is shown; this only lays it out.
 */
export function FeedbackMessage({ turn, sources, onStronger, strengthening, disabled, onNext }) {
  const feedback = turn.feedback
  return (
    <Message kind="coach">
      <div data-bubble="feedback" className="flex flex-col gap-3 rounded-card bg-grouped px-4 py-3">
        {(feedback.covered.length > 0 || feedback.coveredBefore?.length > 0 || feedback.missed.length > 0) && (
          <ul className="flex flex-col gap-2">
            {feedback.covered.map((point) => (
              <Point key={point.point} done quote={youSaid(point.quote)}>
                <span className="sr-only">{COVERED}: </span>
                {point.text}
              </Point>
            ))}
            {feedback.coveredBefore?.map((point) => (
              <Point key={point.point} done>
                <span className="sr-only">{COVERED_BEFORE}: </span>
                {point.text}
              </Point>
            ))}
            {feedback.missed.map((point) => (
              <Point key={point.point}>
                <span className="sr-only">{MISSED}: </span>
                {point.text}
                <SourceList ids={point.sources} sources={sources} />
              </Point>
            ))}
          </ul>
        )}
        {feedback.method && (
          <div>
            <h3 className="font-semibold">{methodHeading(feedback.method.label)}</h3>
            {feedback.method.parts?.length > 0 && <p className="text-subhead text-text-secondary">{feedback.method.parts.join(' · ')}</p>}
            <p>{feedback.method.note}</p>
          </div>
        )}
        {feedback.strong && (
          <p>
            <span className="font-semibold">{STRONG}.</span> {feedback.strong}
          </p>
        )}
        {feedback.illustration && (
          <details>
            <summary className="min-h-11 cursor-pointer py-2 font-semibold">{exampleHeading(feedback.illustration.method)}</summary>
            <p>{feedback.illustration.text}</p>
            <p className="mt-1 text-subhead text-text-secondary">{EXAMPLE_NOTE}</p>
          </details>
        )}
        {feedback.wordingDropped && <p className="text-subhead text-text-secondary">{WORDING_DROPPED}</p>}
        {turn.stronger?.text && (
          <div className="rounded-card bg-page px-4 py-3">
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
      </div>
      {(turn.canStrengthen || onNext) && (
        <div className="flex flex-wrap gap-2">
          {turn.canStrengthen && (
            <ActionChip onClick={onStronger} disabled={disabled}>
              {strengthening ? STRONGER_WORKING : STRONGER}
            </ActionChip>
          )}
          {onNext && (
            <ActionChip onClick={onNext} disabled={disabled}>
              {NEXT_QUESTION}
            </ActionChip>
          )}
        </div>
      )}
    </Message>
  )
}

/** What a turn leaves in the transcript besides feedback: the follow-up asked, the student's answer, a skip, a distress reply. */
export function TurnLines({ turn }) {
  return (
    <>
      {turn.followUp && (
        <Message kind="interviewer">
          <p className="text-subhead text-text-secondary">
            {followUpLabel('dig')}: {turn.followUp}
          </p>
        </Message>
      )}
      {turn.kind === 'skip' && <SystemPill>{SKIPPED}</SystemPill>}
      {turn.kind === 'moved-on' && <SystemPill>{MOVED_ON}</SystemPill>}
      {(turn.kind === 'answer' || turn.kind === 'distress') && <AnswerBubble>{turn.text}</AnswerBubble>}
      {turn.kind === 'distress' && (
        <Message kind="coach">
          <p className="rounded-card bg-grouped px-4 py-3">{turn.reply}</p>
        </Message>
      )}
    </>
  )
}

/** The outcome icon of a report row: ✓ answered and covered, ○ answered with points to add, skip for a question not answered. */
export function OutcomeIcon({ row }) {
  if (!row.answered) {
    return <SkipForward aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
  }
  return row.missed.length === 0 ? (
    <Check aria-hidden="true" strokeWidth={2} className="size-5 shrink-0 text-action" />
  ) : (
    <Circle aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-clay" />
  )
}
