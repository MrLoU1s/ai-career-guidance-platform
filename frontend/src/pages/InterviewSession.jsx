import { useCallback, useEffect, useRef, useState } from 'react'
import { SendHorizontal } from 'lucide-react'
import { Link, useParams } from 'react-router'

import { getAnswerStatus, getInterview, getMessages } from '../api.js'
import { AnswerProgress } from '../components/AnswerProgress.jsx'
import { Message } from '../components/Message.jsx'
import { ErrorMessage, PrimaryButton, TextLink, inputClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { useChat } from '../chat/ChatContext.jsx'
import { OTHER_CONVERSATION, STEP_COPY } from '../chat/copy.js'
import { STATUS_POLL_MS } from '../chat/timing.js'
import {
  ANSWER_LABEL,
  ANSWER_PLACEHOLDER,
  BACK_TO_LIST,
  REWRITE_QUESTION,
  FINISHED_NOTE,
  SEND_ANSWER,
  SESSION_LOADING,
  START_ANOTHER,
  charactersLeft,
  progress,
  sessionHeading,
} from '../interviewText.js'

const same = (a, b) => String(a ?? '') === String(b ?? '')

// FR-06 / UC-06 (item G3). One practice interview: the assistant's fixed opening and first question, then the student's typed
// answers and the written guidance on each, with the next question, repeated as ordered turns. It is built from the chat's
// own parts: the same messages, the same sources line under the guidance, the same waiting and progress words, the same one-answer-
// at-a-time rule. Skip and end are the server's own buttons under the latest message. The box accepts no more than the server will
// (the count is shown), and a session that has finished takes no more answers. A turn that gets no reply is put back in the box
// with the reason, and every turn already kept stays as it was. There is no score, grade, readiness, voice, video or live
// analysis, and no "ideal answer": the screen shows only what the server sent.
export function InterviewSession() {
  const { conversationId } = useParams()
  const { pending, failure, version, send, clearFailure } = useChat()

  const [session, setSession] = useState({ state: 'loading', view: null, error: null })
  const [thread, setThread] = useState({ state: 'loading', messages: [], error: null })
  const [text, setText] = useState('')
  const [alert, setAlert] = useState(null)
  const [waiting, setWaiting] = useState(false)
  const bottom = useRef(null)

  const showingPending = pending !== null && same(pending.conversationId, conversationId)

  useEffect(() => {
    let current = true
    getInterview(conversationId)
      .then((view) => current && setSession({ state: 'ready', view, error: null }))
      .catch((error) => {
        if (current) {
          setSession((previous) => ({ state: error.status === 404 ? 'notfound' : 'failed', view: previous.view, error: describe(error) }))
        }
      })
    return () => {
      current = false
    }
  }, [conversationId, version])

  // The stored messages are the truth, so they are read again after every answer.
  useEffect(() => {
    let current = true
    getMessages(conversationId)
      .then((messages) => current && setThread({ state: 'ready', messages, error: null }))
      .catch((error) => current && setThread((previous) => ({ state: 'failed', messages: previous.messages, error: describe(error) })))
    return () => {
      current = false
    }
  }, [conversationId, version])

  // An answer that got no reply comes back into the box, with the reason above it.
  useEffect(() => {
    if (failure !== null && same(failure.conversationId, conversationId)) {
      // A button's words are not the student's answer to edit: a failed "Show me a stronger version" shows the reason and leaves the box alone.
      if (!failure.rewrite) {
        setText(failure.question)
      }
      setAlert(failure.message)
      clearFailure()
    }
  }, [failure, conversationId, clearFailure])

  // While this answer is in flight, ask now and then whether it is queued behind another student's (Decision 53, D5).
  useEffect(() => {
    if (!showingPending) {
      setWaiting(false)
      return undefined
    }
    let current = true
    const timer = setInterval(async () => {
      try {
        const status = await getAnswerStatus()
        if (current) {
          setWaiting(status.state === 'WAITING')
        }
      } catch {
        // A failed status call changes nothing: the progress text stays and the answer is unaffected.
      }
    }, STATUS_POLL_MS)
    return () => {
      current = false
      clearInterval(timer)
    }
  }, [showingPending])

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'end' })
  }, [thread.messages.length, showingPending])

  const view = session.view
  const finished = view?.finished === true
  const max = view?.maxAnswerChars ?? 1200
  const canSend = text.trim() !== '' && text.length <= max && pending === null && thread.state === 'ready' && !finished

  const submit = useCallback(
    (event) => {
      event?.preventDefault()
      const answer = text.trim()
      if (answer === '' || answer.length > max || pending !== null || finished) {
        return
      }
      setAlert(null)
      setText('')
      send({ conversationId, question: answer, knownMessages: thread.messages.length })
    },
    [text, max, pending, finished, send, conversationId, thread.messages.length],
  )

  // Skip and end are the server's buttons: their own words are the student's next message, as a choice in a flow is.
  const say = useCallback(
    (words) => {
      if (pending !== null) {
        return
      }
      setAlert(null)
      send({ conversationId, question: words, knownMessages: thread.messages.length })
    },
    [pending, send, conversationId, thread.messages.length],
  )

  // "Show me a stronger version" (Decision 83(e)): the server offers it under the guidance of a long enough answer and decides when; this
  // only sends the press. It adds no text to the box and uses no question.
  const rewrite = useCallback(() => {
    if (pending !== null) {
      return
    }
    setAlert(null)
    send({ conversationId, question: REWRITE_QUESTION, knownMessages: thread.messages.length, rewrite: true })
  }, [pending, send, conversationId, thread.messages.length])

  if (session.state === 'notfound') {
    return (
      <div className="flex flex-col gap-4">
        <ErrorMessage>{session.error}</ErrorMessage>
        <TextLink to="/interview">{BACK_TO_LIST}</TextLink>
      </div>
    )
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-2">
        <Link to="/interview" className="w-fit rounded font-semibold text-ink underline underline-offset-4 hover:bg-muted-bg">
          {BACK_TO_LIST}
        </Link>
        {view !== null && (
          <>
            <h1 className="text-3xl">{sessionHeading(view.careerTitle)}</h1>
            <p className="text-muted-ink">{progress(view.answered, view.planned)}</p>
          </>
        )}
      </div>

      {session.state === 'failed' && <ErrorMessage>{session.error}</ErrorMessage>}
      {thread.state === 'loading' && view === null && (
        <p role="status" className="text-muted-ink">
          {SESSION_LOADING}
        </p>
      )}
      {thread.state === 'failed' && <ErrorMessage>{thread.error}</ErrorMessage>}

      {(thread.state === 'ready' || thread.messages.length > 0) && (
        <>
          <ul aria-label="Messages" className="flex flex-col gap-4">
            {thread.messages.map((message, index) => (
              <Message
                key={message.messageId}
                messageId={message.messageId}
                sender={message.sender}
                content={message.content}
                retrievedFrom={message.retrievedFrom}
                citations={message.citations}
                // Skip and end belong to the latest message only: under an older one they would point at a moment that has passed. A finished
                // session keeps only the stronger-version button, which is still the student's to press once under the last guidance.
                actions={
                  index === thread.messages.length - 1 && !showingPending
                    ? finished
                      ? message.actions?.filter((action) => action.kind === 'REWRITE')
                      : message.actions
                    : undefined
                }
                onSay={say}
                onRewrite={rewrite}
                moreDisabled={pending !== null}
              />
            ))}
            {showingPending && <Message sender="STUDENT" content={pending.question} pending />}
            {showingPending && pending.text === '' && (
              <AnswerProgress startedAt={pending.startedAt} waiting={waiting} step={pending.step} />
            )}
            {showingPending && pending.text !== '' && (
              <>
                {/* The reply as it is written: plain text, shown as sent, and replaced by the stored message at the end. */}
                <Message sender="ASSISTANT" content={pending.text} pending />
                <li className="sr-only" role="status">
                  {STEP_COPY.writing}
                </li>
              </>
            )}
          </ul>
          <div ref={bottom} />
        </>
      )}

      {finished && !showingPending && (
        <div className="flex flex-col gap-2 rounded-2xl border border-border-tint bg-tint p-6">
          <p>{FINISHED_NOTE}</p>
          <TextLink to="/interview">{START_ANOTHER}</TextLink>
        </div>
      )}

      {!finished && view !== null && (
        <form onSubmit={submit} className="flex flex-col gap-4">
          <div aria-live="polite">
            <ErrorMessage>{alert}</ErrorMessage>
          </div>
          {pending !== null && !showingPending && <p className="text-muted-ink">{OTHER_CONVERSATION}</p>}
          <div className="flex items-end gap-4">
            <div className="flex grow flex-col gap-2">
              <label htmlFor="answer" className="font-semibold">
                {ANSWER_LABEL}
              </label>
              <textarea
                id="answer"
                rows={5}
                maxLength={max}
                value={text}
                disabled={pending !== null}
                placeholder={ANSWER_PLACEHOLDER}
                aria-describedby="answer-count"
                onChange={(event) => setText(event.target.value)}
                onKeyDown={(event) => {
                  // Enter sends and Shift+Enter starts a new line; a key that is composing text is left alone.
                  if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                    event.preventDefault()
                    submit()
                  }
                }}
                className={`${inputClass} resize-y`}
              />
              <p id="answer-count" className="text-sm text-muted-ink">
                {charactersLeft(text.length, max)}
              </p>
            </div>
            <PrimaryButton type="submit" disabled={!canSend} className="flex items-center gap-2">
              <SendHorizontal aria-hidden="true" className="size-5" />
              {SEND_ANSWER}
            </PrimaryButton>
          </div>
        </form>
      )}
    </div>
  )
}
