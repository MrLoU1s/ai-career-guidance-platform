import { useCallback, useEffect, useRef, useState } from 'react'
import { Plus, SendHorizontal } from 'lucide-react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'

import {
  getAnswerStatus,
  getMessages,
  getProfile,
  getStarters,
  listConversations,
  rememberNote,
  saveProfile,
  startConversation,
} from '../api.js'
import { AnswerProgress } from '../components/AnswerProgress.jsx'
import { Message } from '../components/Message.jsx'
import { ErrorMessage, PrimaryButton, TextLink, inputClass } from '../components/ui.jsx'
import { MEMORY_LINK } from '../memoryText.js'
import { describe } from '../errors.js'
import { useChat } from '../chat/ChatContext.jsx'
import { FLOWS } from '../chat/flows.js'
import { applyChange } from '../chat/profileChange.js'
import {
  EMPTY_THREAD,
  MORE_QUESTION,
  NO_CONVERSATIONS,
  OTHER_CONVERSATION,
  PLACEHOLDER_FIRST,
  PLACEHOLDER_FOLLOW_UP,
  STARTERS_HEADING,
  STEP_COPY,
} from '../chat/copy.js'
import { STATUS_POLL_MS } from '../chat/timing.js'

/** A question can be at most this long (AskRequest.MAX_LENGTH, 2000 characters). */
const MAX_QUESTION_LENGTH = 2000

const started = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})

/** The title the server computed from the first question; a conversation with none yet is labelled by its start. */
function labelOf(conversation) {
  return conversation.title ?? `Conversation of ${started.format(new Date(conversation.startedAt))}`
}

const same = (a, b) => String(a ?? '') === String(b ?? '')

// FR-03 / UC-03, screens S9 (Figure 4.11). The list of the student's conversations, the thread with each answer's
// "Retrieved from:" line, and the question box. Everything the server says is shown as sent; the words this screen
// adds are in chat/copy.js. An answer is shown as it is written (item B4, Decision 64) and replaced by the stored message
// at the end. There is no copy, rename or delete control; feedback arrives with item X3.
export function Guidance() {
  const { conversationId: param } = useParams()
  const conversationId = param ?? null
  const { pending, failure, version, send, clearFailure } = useChat()
  const location = useLocation()
  const navigate = useNavigate()

  const [list, setList] = useState({ state: 'loading', items: [], error: null })
  const [thread, setThread] = useState({ state: conversationId ? 'loading' : 'ready', messages: [], error: null })
  // "Ask in chat" on the Recommendations screen arrives with an editable question for the box. It is only a draft:
  // nothing is sent until the student presses Send, and it is not kept, so the history entry that carried it is
  // cleared at once and a reload or a later visit starts with an empty box (G-c acceptance test 8).
  const [text, setText] = useState(() => location.state?.draft ?? '')
  const [alert, setAlert] = useState(null)
  const [waiting, setWaiting] = useState(false)
  // Three questions for a new conversation (item P3), from the student's own profile and recommendations. A failure
  // shows none: they are a convenience and nothing depends on them.
  const [starters, setStarters] = useState([])
  // "Welcome back" (item M3): fixed text from the student's latest note, shown on an empty conversation; none when memory is off.
  const [welcome, setWelcome] = useState(null)
  const loadedFor = useRef(conversationId)
  const bottom = useRef(null)

  const showingPending = pending !== null && same(pending.conversationId, conversationId)

  useEffect(() => {
    if (location.state?.draft !== undefined) {
      navigate(location.pathname, { replace: true, state: null })
    }
  }, [location.state, location.pathname, navigate])

  // The student's conversations, again whenever a question has been asked or has failed.
  useEffect(() => {
    let current = true
    listConversations()
      .then((items) => current && setList({ state: 'ready', items, error: null }))
      .catch((error) => current && setList((previous) => ({ ...previous, state: 'failed', error: describe(error) })))
    return () => {
      current = false
    }
  }, [version])

  // The open conversation's messages: the stored messages are the truth, so they are read again after every question.
  useEffect(() => {
    if (conversationId === null) {
      loadedFor.current = null
      setThread({ state: 'ready', messages: [], error: null })
      return undefined
    }
    if (!same(loadedFor.current, conversationId)) {
      loadedFor.current = conversationId
      setThread({ state: 'loading', messages: [], error: null })
    }
    let current = true
    getMessages(conversationId)
      .then((messages) => current && setThread({ state: 'ready', messages, error: null }))
      .catch((error) => {
        if (current) {
          const gone = error.status === 404
          setThread((previous) => ({ state: gone ? 'notfound' : 'failed', messages: gone ? [] : previous.messages, error: describe(error) }))
        }
      })
    return () => {
      current = false
    }
  }, [conversationId, version])

  useEffect(() => {
    if (conversationId !== null) {
      setStarters([])
      setWelcome(null)
      return undefined
    }
    let current = true
    getStarters()
      .then((found) => {
        if (current) {
          setStarters(Array.isArray(found?.questions) ? found.questions : [])
          setWelcome(typeof found?.welcome === 'string' && found.welcome !== '' ? found.welcome : null)
        }
      })
      .catch(() => current && setStarters([]))
    return () => {
      current = false
    }
  }, [conversationId])

  // A question that got no answer comes back into the box, with the reason above it (G-e point 6).
  useEffect(() => {
    if (failure !== null && same(failure.conversationId, conversationId)) {
      // A button's words are not the student's to edit: a failed "Tell me more" shows the reason and leaves the box alone.
      if (!failure.more) {
        setText(failure.question)
      }
      setAlert(failure.message)
      clearFailure()
    }
  }, [failure, conversationId, clearFailure])

  useEffect(() => {
    setAlert(null)
  }, [conversationId])

  // While this conversation's question is in flight, ask now and then whether it is queued (D5). Never otherwise.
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
        // A failed status call changes nothing: the progress text stays and the question is unaffected.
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

  const canSend = text.trim() !== '' && pending === null && thread.state === 'ready'

  const submit = useCallback(
    (event) => {
      event?.preventDefault()
      const question = text.trim()
      if (question === '' || pending !== null) {
        return
      }
      setAlert(null)
      setText('')
      send({ conversationId, question, knownMessages: thread.messages.length })
    },
    [text, pending, send, conversationId, thread.messages.length],
  )

  // "Tell me more" (item X2): the server decides where the button goes; this only sends the click. It adds no text to the box.
  const tellMore = useCallback(() => {
    if (pending !== null) {
      return
    }
    setAlert(null)
    send({ conversationId, question: MORE_QUESTION, knownMessages: thread.messages.length, more: true })
  }, [pending, send, conversationId, thread.messages.length])

  // A question that could mean several careers (item U4): the button asks the student's last question again, about the career
  // chosen. The words are the student's own question with the career's title added, so the assistant finds the career in them.
  const choose = useCallback(
    (action) => {
      if (pending !== null) {
        return
      }
      const asked = [...thread.messages].reverse().find((message) => message.sender === 'STUDENT')
      const question = `${(asked?.content ?? '').slice(0, MAX_QUESTION_LENGTH - 200)} (about ${action.label})`.trim()
      setAlert(null)
      send({ conversationId, question, knownMessages: thread.messages.length })
    },
    [pending, send, conversationId, thread.messages],
  )

  // A profile change the assistant offered (item A1e). It is made only here, on the student's press, through the Profile
  // screen's own endpoint, so FR-02's caps and messages apply; the assistant itself never saves anything.
  const confirmChange = useCallback(async (card) => {
    // "Remember that ..." (item M3): the note is kept only now, on the student's press, through the memory endpoint
    if (card?.action === 'REMEMBER') {
      await rememberNote(card.note)
      return 'added'
    }
    const { changed, request } = applyChange(await getProfile(), card)
    if (!changed) {
      return 'already'
    }
    await saveProfile(request)
    return 'added'
  }, [])

  // A choice in a flow (item G1): the button's own words are the student's next message.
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

  // A button that begins a flow opens a new conversation that starts in it, with the assistant's first message already there.
  const start = useCallback(
    async (action) => {
      if (!Object.hasOwn(FLOWS, action.target)) {
        return
      }
      try {
        const created = await startConversation({ flow: FLOWS[action.target] })
        navigate(`/guidance/${created.conversationId}`)
      } catch (error) {
        setAlert(describe(error))
      }
    },
    [navigate],
  )

  const hasMessages = thread.messages.length > 0 || showingPending
  // A conversation created by this very question is shown at once, not after a needless "loading".
  const view = thread.state === 'loading' && showingPending ? 'ready' : thread.state

  return (
    <div className="grid gap-6 lg:grid-cols-4">
      <aside aria-label="Conversations" className="flex flex-col gap-6 lg:col-span-1">
        <Link
          to="/guidance"
          className="flex items-center justify-center gap-2 rounded-lg border border-primary bg-surface px-4 py-2 font-semibold text-ink transition duration-150 hover:bg-muted-bg"
        >
          <Plus aria-hidden="true" className="size-5 text-primary" />
          New conversation
        </Link>
        <div className="flex flex-col gap-2">
          <h2 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">Your conversations</h2>
          {list.state === 'failed' && <ErrorMessage>{list.error}</ErrorMessage>}
          {list.state === 'ready' && list.items.length === 0 && <p className="text-muted-ink">{NO_CONVERSATIONS}</p>}
          <ul className="flex flex-col gap-1">
            {list.items.map((conversation) => {
              const active = same(conversation.conversationId, conversationId)
              return (
                <li key={conversation.conversationId}>
                  <Link
                    to={`/guidance/${conversation.conversationId}`}
                    aria-current={active ? 'page' : undefined}
                    className={`block break-words rounded-lg px-4 py-2 transition duration-150 hover:bg-muted-bg ${
                      active ? 'bg-muted-bg font-semibold shadow-[inset_4px_0_0_var(--color-primary)]' : ''
                    }`}
                  >
                    {labelOf(conversation)}
                  </Link>
                </li>
              )
            })}
          </ul>
        </div>
        <TextLink to="/profile#memory">{MEMORY_LINK}</TextLink>
      </aside>

      <section aria-label="Conversation" className="flex flex-col gap-6 lg:col-span-3">
        {view === 'loading' && (
          <p role="status" className="text-muted-ink">
            Loading the conversation…
          </p>
        )}
        {view === 'notfound' && <ErrorMessage>{thread.error}</ErrorMessage>}
        {view === 'failed' && <ErrorMessage>{thread.error}</ErrorMessage>}
        {view === 'ready' && (
          <>
            {!hasMessages && welcome && <p className="text-lg">{welcome}</p>}
            {!hasMessages && <p className="text-muted-ink">{EMPTY_THREAD}</p>}
            {!hasMessages && starters.length > 0 && (
              <div className="flex flex-col gap-2">
                <h2 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{STARTERS_HEADING}</h2>
                <ul aria-label={STARTERS_HEADING} className="flex flex-wrap gap-2">
                  {starters.map((question) => (
                    <li key={question}>
                      {/* Only fills the box: nothing is sent until the student presses Send, as with "Ask in chat". */}
                      <button
                        type="button"
                        onClick={() => {
                          setText(question)
                          document.getElementById('question')?.focus()
                        }}
                        className="rounded-full border border-primary bg-surface px-4 py-1 text-left text-ink transition duration-150 hover:bg-muted-bg"
                      >
                        {question}
                      </button>
                    </li>
                  ))}
                </ul>
              </div>
            )}
            <ul aria-label="Messages" className="flex flex-col gap-4">
              {thread.messages.map((message, index) => (
                <Message
                  key={message.messageId}
                  messageId={message.messageId}
                  sender={message.sender}
                  content={message.content}
                  retrievedFrom={message.retrievedFrom}
                  citations={message.citations}
                  cards={message.cards}
                  afterActions={message.afterActions}
                  helpful={message.helpful}
                  conversationId={conversationId}
                  // Next steps belong to the latest answer only: under an older one they would point at a moment that has passed.
                  actions={index === thread.messages.length - 1 && !showingPending ? message.actions : undefined}
                  onMore={tellMore}
                  onChoose={choose}
                  onConfirm={confirmChange}
                  onSay={say}
                  onStart={start}
                  moreDisabled={pending !== null}
                />
              ))}
              {showingPending && <Message sender="STUDENT" content={pending.question} pending />}
              {showingPending && pending.text === '' && (
                <AnswerProgress startedAt={pending.startedAt} waiting={waiting} step={pending.step} />
              )}
              {showingPending && pending.text !== '' && (
                <>
                  {/* The answer as it is written: plain text, shown as sent, and replaced by the stored message at the end. */}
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

        {view !== 'notfound' && (
          <form onSubmit={submit} className="flex flex-col gap-4">
            <div aria-live="polite">
              <ErrorMessage>{alert}</ErrorMessage>
            </div>
            {pending !== null && !showingPending && <p className="text-muted-ink">{OTHER_CONVERSATION}</p>}
            <div className="flex items-end gap-4">
              <div className="flex grow flex-col gap-2">
                <label htmlFor="question" className="sr-only">
                  Your question
                </label>
                <textarea
                  id="question"
                  rows={3}
                  maxLength={MAX_QUESTION_LENGTH}
                  value={text}
                  disabled={pending !== null}
                  placeholder={hasMessages ? PLACEHOLDER_FOLLOW_UP : PLACEHOLDER_FIRST}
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
              </div>
              <PrimaryButton type="submit" disabled={!canSend} className="flex items-center gap-2">
                <SendHorizontal aria-hidden="true" className="size-5" />
                Send
              </PrimaryButton>
            </div>
          </form>
        )}
      </section>
    </div>
  )
}
