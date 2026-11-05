import { useCallback, useEffect, useRef, useState } from 'react'
import { ArrowDown, ArrowUp, Plus, Square } from 'lucide-react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'

import {
  deleteConversation,
  getMessages,
  getProfile,
  getStarters,
  keepInterestFacets,
  saveRecordEntry,
  setProjectStatus,
  listConversations,
  rememberNote,
  renameConversation,
  saveProfile,
  startConversation,
  switchVersion,
} from '../api.js'
import { KeepCard } from '../components/KeepCard.jsx'
import { FailedTurn, Message } from '../components/Message.jsx'
import { ErrorMessage, TextLink, inputClass } from '../components/ui.jsx'
import { MEMORY_LINK } from '../memoryText.js'
import { describe } from '../errors.js'
import { arrivedIn, useChat } from '../chat/ChatContext.jsx'
import { FLOWS } from '../chat/flows.js'
import { applyChange } from '../chat/profileChange.js'
import {
  ANSWER_READY,
  CANCEL,
  CONVERSATION_NAME,
  DELETE,
  DELETE_CONFIRM,
  DELETE_CONVERSATION,
  EMPTY_THREAD,
  JUMP_TO_LATEST,
  NO_CONVERSATIONS,
  OTHER_CONVERSATION,
  PLACEHOLDER_FIRST,
  PLACEHOLDER_FOLLOW_UP,
  RENAME,
  SAVE_NAME,
  STARTERS_HEADING,
  STOP,
  STOPPING,
} from '../chat/copy.js'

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
// "Retrieved from:" line and, since Decision 92, its web sources, and the question box. Everything the server says is shown as
// sent; the words this screen adds are in chat/copy.js. An answer is shown as it is written (item B4, Decision 64) and replaced by
// the stored message at the end; the step the stream reports says what the assistant is doing, so the screen no longer polls for
// it. Follow-up questions arrive as buttons that send their words. Since Sprint 8B (E3; Decision 100(i)) the student can edit any
// message they sent, regenerate the latest answer, switch between versions with the arrows and stop an answer being written; and
// rename or delete a conversation (Decision 112(f)). Plain controls: Sprint 8C styles them. There is no copy control.
export function Guidance() {
  const { conversationId: param } = useParams()
  const conversationId = param ?? null
  const { pending, failure, version, send, stop, clearFailure } = useChat()
  const location = useLocation()
  const navigate = useNavigate()

  const [list, setList] = useState({ state: 'loading', items: [], error: null })
  const [thread, setThread] = useState({ state: conversationId ? 'loading' : 'ready', messages: [], error: null })
  // "Ask in chat" on the Recommendations screen arrives with an editable question for the box. It is only a draft:
  // nothing is sent until the student presses Send, and it is not kept, so the history entry that carried it is
  // cleared at once and a reload or a later visit starts with an empty box (G-c acceptance test 8).
  const [text, setText] = useState(() => location.state?.draft ?? '')
  const [alert, setAlert] = useState(null)
  // Three questions for a new conversation (item P3), from the student's own profile and recommendations. A failure
  // shows none: they are a convenience and nothing depends on them.
  const [starters, setStarters] = useState([])
  // "Welcome back" (v2 plan 6.9): the model's greeting from the student's kept items and last conversation, or the fixed one from
  // their latest event, shown on an empty conversation; none when memory is off. With it, the suggestions waiting to be kept.
  const [welcome, setWelcome] = useState(null)
  const [suggested, setSuggested] = useState([])
  const loadedFor = useRef(conversationId)
  const bottom = useRef(null)
  // Rename and delete (Decision 112(f)): which of the two is open, the name being typed, and a count that reloads the list.
  const [managing, setManaging] = useState(null)
  const [name, setName] = useState('')
  const [listVersion, setListVersion] = useState(0)
  // A question that got no answer (T-08): kept in the thread with its reason and "Try again", until it is asked again, answered after
  // all (read again when the browser is back online), or the student moves to another conversation.
  const [failedTurn, setFailedTurn] = useState(null)
  // "Answer ready" in a polite live region when an answer is stored (T-17); the words themselves are not read out as they stream.
  const [announce, setAnnounce] = useState('')
  // Scrolling follows the answer only while the student is at the bottom (T-06; design-system.md §8.4).
  const [atBottom, setAtBottom] = useState(true)
  const following = useRef(true)
  const openedAt = useRef(null)
  const wasPending = useRef(false)

  // A question asked in a new conversation is shown here from the press, while the address moves to the conversation it created.
  // `askedHere` is this screen's own: a student who leaves and opens a new, empty assistant is told the question is elsewhere instead.
  const askedHere = useRef(false)
  if (conversationId !== null) {
    askedHere.current = false
  }
  const showingPending =
    pending !== null && (same(pending.conversationId, conversationId) || (conversationId === null && askedHere.current && pending.fromNew))
  // When an answer has been written, the stored conversation is read again; until it arrives the finished words stay drawn where they
  // are (T-06), so the thread never empties for a moment and the page never collapses under the student's eyes.
  const [settling, setSettling] = useState(null)
  // Held in the render that sees the answer end, not in an effect, so that no frame is ever drawn without it (React's pattern for state
  // that follows a change: react.dev, "storing information from previous renders").
  const [previousPending, setPreviousPending] = useState(pending)
  if (pending !== previousPending) {
    setPreviousPending(pending)
    if (pending === null && previousPending !== null && failure === null) {
      const newestId = thread.messages.reduce((highest, message) => Math.max(highest, Number(message.messageId) || 0), 0)
      setSettling({ ...previousPending, newestId })
    }
  }
  const drawn = showingPending ? pending : settling !== null && same(settling.conversationId, conversationId) ? settling : null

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
  }, [version, listVersion])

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
      .then((messages) => {
        if (current) {
          setThread({ state: 'ready', messages, error: null })
          // a read that began before the answer was stored does not hold it yet: the finished words stay until one does
          setSettling((held) => (held !== null && arrivedIn(messages, { anchor: held.anchor, newestId: held.newestId }) ? null : held))
        }
      })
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
      setSuggested([])
      return undefined
    }
    let current = true
    getStarters()
      .then((found) => {
        if (current) {
          setStarters(Array.isArray(found?.questions) ? found.questions : [])
          setWelcome(typeof found?.welcome === 'string' && found.welcome !== '' ? found.welcome : null)
          setSuggested(Array.isArray(found?.pending) ? found.pending : [])
        }
      })
      .catch(() => current && setStarters([]))
    return () => {
      current = false
    }
  }, [conversationId])

  // A question that got no answer stays in the thread under its question, with the reason and "Try again" (T-08), in one place only:
  // never also above the box.
  useEffect(() => {
    if (failure !== null && same(failure.conversationId, conversationId)) {
      setFailedTurn(failure)
      clearFailure()
    }
  }, [failure, conversationId, clearFailure])

  useEffect(() => {
    setAlert(null)
    setManaging(null)
    setFailedTurn(null)
  }, [conversationId])

  // Back online (T-08): the stored conversation is read again, and an answer the server finished meanwhile replaces the failed turn.
  useEffect(() => {
    if (failedTurn === null || conversationId === null) {
      return undefined
    }
    const reread = () =>
      getMessages(conversationId)
        .then((messages) => {
          if (arrivedIn(messages, failedTurn.known)) {
            setThread({ state: 'ready', messages, error: null })
            setFailedTurn(null)
          }
        })
        .catch(() => {})
    window.addEventListener('online', reread)
    return () => window.removeEventListener('online', reread)
  }, [failedTurn, conversationId])

  // Whether the student is at the bottom of the page: only then does the view follow the words (T-06).
  useEffect(() => {
    const measure = () => {
      // the end of the thread, not of the page: what lies below it (the box) is not the conversation
      const end = bottom.current?.getBoundingClientRect().bottom ?? 0
      const near = end - window.innerHeight < 96
      following.current = near
      setAtBottom(near)
    }
    window.addEventListener('scroll', measure, { passive: true })
    return () => window.removeEventListener('scroll', measure)
  }, [])

  // While this conversation's answer is written: the student's own question takes them to the bottom once, then the view follows the
  // words only while they stay there. Nothing moves when the answer is stored; "Answer ready" is announced instead.
  const streamed = showingPending ? pending.text : null
  useEffect(() => {
    if (showingPending && !wasPending.current) {
      following.current = true
      // a conversation asked in is already open where the student is: its answer arriving is not a reason to move the view
      openedAt.current = conversationId
      setAnnounce('')
      bottom.current?.scrollIntoView?.({ block: 'end' })
    }
    if (!showingPending && wasPending.current && pending === null && failure === null) {
      setAnnounce(ANSWER_READY)
    }
    wasPending.current = showingPending
  }, [showingPending, pending, failure, conversationId])
  useEffect(() => {
    if (streamed !== null && following.current) {
      bottom.current?.scrollIntoView?.({ block: 'end' })
    }
  }, [streamed])

  // A conversation opened (or reopened) lands at the start of its last answer, not on its last line.
  useEffect(() => {
    if (showingPending) {
      // a conversation created by the question being answered is already where the student is
      openedAt.current = conversationId
      return
    }
    if (thread.state !== 'ready' || settling !== null || conversationId === null || same(openedAt.current, conversationId)) {
      return
    }
    openedAt.current = conversationId
    const answers = document.querySelectorAll('[data-turn="answer"]')
    answers[answers.length - 1]?.scrollIntoView?.({ block: 'start' })
  }, [thread.state, showingPending, settling, conversationId])

  const canSend = text.trim() !== '' && pending === null && thread.state === 'ready'
  // Where the next question sits (E3 plan §5.14): after the last message shown, and newer than any the screen knows.
  const lastId = thread.messages.length > 0 ? (thread.messages[thread.messages.length - 1].messageId ?? null) : null
  const newestId = thread.messages.reduce((highest, message) => Math.max(highest, Number(message.messageId) || 0), 0)

  const submit = useCallback(
    (event) => {
      event?.preventDefault()
      const question = text.trim()
      if (question === '' || pending !== null) {
        return
      }
      setAlert(null)
      setFailedTurn(null)
      setText('')
      askedHere.current = conversationId === null
      send({ conversationId, question, known: { anchor: lastId, newestId } })
    },
    [text, pending, send, conversationId, lastId, newestId],
  )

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
      send({ conversationId, question, known: { anchor: lastId, newestId } })
    },
    [pending, send, conversationId, thread.messages, lastId, newestId],
  )

  // A profile change the assistant offered (item A1e). It is made only here, on the student's press, through the Profile
  // screen's own endpoint, so FR-02's caps and messages apply; the assistant itself never saves anything.
  const confirmChange = useCallback(async (card) => {
    // "Remember that ..." (item M3): the note is kept only now, on the student's press, through the memory endpoint
    if (card?.action === 'REMEMBER') {
      await rememberNote(card.note, card.kind, {
        rulesOut: (card.rulesOut ?? []).map((career) => career.careerId),
        rulesIn: (card.rulesIn ?? []).map((career) => career.careerId),
      })
      return 'added'
    }
    // a line about the work the student enjoys (Decision 95(f)): kept on the profile, and in memory when memory is on
    if (card?.action === 'KEEP_FACET') {
      await keepInterestFacets([card.facet])
      return 'added'
    }
    // FR-13: an entry for the record, or a project's status, saved through the record's own endpoints with their limits
    if (card?.action === 'ADD_RECORD_ENTRY') {
      await saveRecordEntry(card.entry, 'conversation')
      return 'added'
    }
    if (card?.action === 'SET_PROJECT_STATUS') {
      await setProjectStatus(card.entryId, card.status)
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
      send({ conversationId, question: words, known: { anchor: lastId, newestId } })
    },
    [pending, send, conversationId, lastId, newestId],
  )

  // E3 (plan §4): an edit asks the new words from the edited message's place; the earlier version and all after it are kept.
  const edit = useCallback(
    (messageId, words) => {
      if (pending !== null) {
        return
      }
      const edited = thread.messages.find((message) => same(message.messageId, messageId))
      setAlert(null)
      send({ conversationId, question: words, editOf: messageId, known: { anchor: edited?.parentId ?? null, newestId } })
    },
    [pending, send, conversationId, thread.messages, newestId],
  )

  // E3: the latest answer written again, from the same question.
  const regenerate = useCallback(
    (messageId) => {
      if (pending !== null) {
        return
      }
      const answer = thread.messages.find((message) => same(message.messageId, messageId))
      setAlert(null)
      send({ conversationId, question: '', regenerateOf: messageId, known: { anchor: answer?.parentId ?? null, newestId } })
    },
    [pending, send, conversationId, thread.messages, newestId],
  )

  // "Try again" (T-08): the same question, asked again from the same place, as it was first asked.
  const retry = useCallback(() => {
    if (pending !== null || failedTurn === null) {
      return
    }
    const again = failedTurn
    setFailedTurn(null)
    send({
      conversationId,
      question: again.question,
      known: again.known ?? { anchor: lastId, newestId },
      more: again.more,
      rewrite: again.rewrite,
      editOf: again.editOf,
      regenerateOf: again.regenerateOf,
    })
  }, [pending, failedTurn, send, conversationId, lastId, newestId])

  // E3: the arrows show the branch under another version, as the student left it; the server answers with the path then shown.
  const switchTo = useCallback(
    async (messageId) => {
      if (pending !== null || messageId == null) {
        return
      }
      try {
        const messages = await switchVersion(conversationId, messageId)
        setThread({ state: 'ready', messages, error: null })
        setListVersion((current) => current + 1)
      } catch (error) {
        setAlert(describe(error))
      }
    },
    [pending, conversationId],
  )

  // Decision 112(f): the conversation's own name, and its deletion after the question in the page.
  const saveName = useCallback(
    async (event) => {
      event?.preventDefault()
      try {
        await renameConversation(conversationId, name.trim())
        setManaging(null)
        setListVersion((current) => current + 1)
      } catch (error) {
        setAlert(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0])
      }
    },
    [conversationId, name],
  )
  const confirmDelete = useCallback(async () => {
    try {
      await deleteConversation(conversationId)
      setManaging(null)
      setListVersion((current) => current + 1)
      navigate('/guidance', { replace: true })
    } catch (error) {
      setAlert(describe(error))
    }
  }, [conversationId, navigate])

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

  const hasMessages = thread.messages.length > 0 || drawn !== null
  // While an edit or a regeneration is answered, the conversation is shown up to the place it is asked from (E3 plan §5.17).
  const anchorAt = drawn !== null && drawn.branching ? thread.messages.findIndex((message) => same(message.messageId, drawn.anchor)) : -1
  const shownMessages = drawn !== null && drawn.branching ? thread.messages.slice(0, anchorAt + 1) : thread.messages
  const current = list.items.find((item) => same(item.conversationId, conversationId))
  // A conversation created by this very question is shown at once, not after a needless "loading".
  const view = thread.state === 'loading' && drawn !== null ? 'ready' : thread.state

  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-4">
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
        {view === 'ready' && conversationId !== null && (
          <div className="flex flex-col gap-2">
            {managing === null && (
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  disabled={pending !== null}
                  onClick={() => {
                    setName(current?.title ?? '')
                    setManaging('rename')
                  }}
                  className="min-h-11 rounded-lg border px-4 py-2 disabled:opacity-60"
                >
                  {RENAME}
                </button>
                <button
                  type="button"
                  disabled={pending !== null}
                  onClick={() => setManaging('delete')}
                  className="min-h-11 rounded-lg border px-4 py-2 disabled:opacity-60"
                >
                  {DELETE_CONVERSATION}
                </button>
              </div>
            )}
            {managing === 'rename' && (
              <form onSubmit={saveName} className="flex flex-wrap items-end gap-2">
                <label htmlFor="conversation-name" className="flex flex-col gap-1">
                  {CONVERSATION_NAME}
                  <input
                    id="conversation-name"
                    value={name}
                    maxLength={60}
                    onChange={(event) => setName(event.target.value)}
                    className={inputClass}
                  />
                </label>
                <button type="submit" className="min-h-11 rounded-lg border px-4 py-2">
                  {SAVE_NAME}
                </button>
                <button type="button" onClick={() => setManaging(null)} className="min-h-11 rounded-lg border px-4 py-2">
                  {CANCEL}
                </button>
              </form>
            )}
            {managing === 'delete' && (
              <div className="flex flex-col gap-2">
                <p>{DELETE_CONFIRM}</p>
                <div className="flex flex-wrap gap-2">
                  <button type="button" onClick={confirmDelete} className="min-h-11 rounded-lg border px-4 py-2">
                    {DELETE}
                  </button>
                  <button type="button" onClick={() => setManaging(null)} className="min-h-11 rounded-lg border px-4 py-2">
                    {CANCEL}
                  </button>
                </div>
              </div>
            )}
          </div>
        )}
        {view === 'ready' && (
          <>
            {!hasMessages && welcome && <p className="text-lg">{welcome}</p>}
            {!hasMessages && <KeepCard items={suggested} />}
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
              {shownMessages.map((message, index) => (
                <Message
                  key={message.messageId}
                  messageId={message.messageId}
                  sender={message.sender}
                  content={message.content}
                  retrievedFrom={message.retrievedFrom}
                  citations={message.citations}
                  webSources={message.webSources}
                  rateable={message.rateable}
                  cards={message.cards}
                  afterActions={message.afterActions}
                  helpful={message.helpful}
                  conversationId={conversationId}
                  // Next steps belong to the latest answer only: under an older one they would point at a moment that has passed.
                  actions={index === shownMessages.length - 1 && !showingPending ? message.actions : undefined}
                  version={message.version}
                  versions={message.versions}
                  previousVersionId={message.previousVersionId}
                  nextVersionId={message.nextVersionId}
                  stopped={message.stopped}
                  regenerable={message.regenerable}
                  // Regenerate sits under the latest answer only (E3 plan §5.17)
                  showRegenerate={index === shownMessages.length - 1 && !showingPending}
                  onEdit={edit}
                  onSwitch={switchTo}
                  onRegenerate={regenerate}
                  onChoose={choose}
                  onConfirm={confirmChange}
                  onSay={say}
                  onStart={start}
                  moreDisabled={pending !== null}
                />
              ))}
              {drawn !== null && drawn.showQuestion && <Message sender="STUDENT" content={drawn.question} pending />}
              {drawn !== null && (
                // The answer as it is written, in its final style; the stored message takes its place at the end (T-06).
                <Message
                  sender="ASSISTANT"
                  content={drawn.text}
                  step={drawn.step}
                  recovering={drawn.recovering}
                  expectSources={drawn.step === 'searching' || drawn.step === 'searching-web' || drawn.text.includes('[')}
                  pending
                />
              )}
              {!showingPending && failedTurn !== null && (
                <FailedTurn
                  question={failedTurn.more || failedTurn.regenerateOf != null ? null : failedTurn.question}
                  message={failedTurn.message}
                  onRetry={retry}
                  disabled={pending !== null}
                />
              )}
            </ul>
            <div ref={bottom} />
            <p role="status" className="sr-only">
              {announce}
            </p>
            {!atBottom && hasMessages && (
              <button
                type="button"
                data-design="v2"
                onClick={() => {
                  following.current = true
                  bottom.current?.scrollIntoView?.({ block: 'end' })
                }}
                className="fixed bottom-4 left-1/2 z-40 inline-flex min-h-11 -translate-x-1/2 items-center gap-2 rounded-full bg-page px-4 text-subhead font-semibold text-action shadow-float active:bg-fill"
              >
                <ArrowDown aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                {JUMP_TO_LATEST}
              </button>
            )}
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
              {/* Send and Stop in one place, as icons (design-system.md §6.1): Stop takes Send's place while this conversation's answer is
                  written (E3 plan §6), and the stream ends with what it wrote. The composer itself is rebuilt at 8C.4's conversation layer. */}
              {showingPending ? (
                <button
                  type="button"
                  data-design="v2"
                  onClick={stop}
                  disabled={pending.stopping}
                  aria-label={pending.stopping ? STOPPING : STOP}
                  title={pending.stopping ? STOPPING : STOP}
                  className="inline-flex size-11 shrink-0 items-center justify-center rounded-full bg-text text-on-action active:bg-text-secondary disabled:opacity-40"
                >
                  <Square aria-hidden="true" strokeWidth={1.75} fill="currentColor" className="size-[0.875em]" />
                </button>
              ) : (
                <button
                  type="submit"
                  data-design="v2"
                  disabled={!canSend}
                  aria-label="Send"
                  title="Send"
                  className="inline-flex size-11 shrink-0 items-center justify-center rounded-full bg-action text-on-action active:bg-action-pressed disabled:cursor-not-allowed disabled:opacity-40"
                >
                  <ArrowUp aria-hidden="true" strokeWidth={2} className="size-[1.25em]" />
                </button>
              )}
            </div>
          </form>
        )}
      </section>
    </div>
  )
}
