import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router'

import { askStreaming, getMessages, regenerateStreaming, startConversation, stopAnswer } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { notifyAttention } from '../attention.js'
import { FALLBACK_MESSAGE, NETWORK_MESSAGE, describe } from '../errors.js'
import { NO_ANSWER } from './copy.js'

const ChatContext = createContext(null)

/** The words for a question that got no answer, per Decision 53, D4: the server's own text whenever it sent one. */
function messageFor(error) {
  if (error?.kind === 'timeout' || error?.kind === 'stalled') {
    return NO_ANSWER
  }
  if (error?.kind === 'network') {
    return NETWORK_MESSAGE
  }
  return describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? FALLBACK_MESSAGE
}

// The server gives up on an answer 60 s after it starts (app.llm.chat-timeout); a stored answer is looked for until a little later.
export const ANSWER_LOOK_UNTIL_MS = 75_000
export const ANSWER_LOOK_EVERY_MS = 2_500

const same = (a, b) => String(a ?? '') === String(b ?? '')

/**
 * Where a question was asked (E3 plan §5.14): `anchor` is the message it follows (the last one shown, the parent of a message being
 * edited, or the question an answer is regenerated for; null at a conversation's start) and `newestId` the newest message id the
 * screen knew. The answer has arrived when the shown path holds a message newer than that whose parent is the anchor: found by its
 * parent, not by a count, which an edit early in a conversation makes shorter.
 */
export function arrivedIn(messages, { anchor = null, newestId = 0 } = {}) {
  return messages.some(
    (message) => Number(message.messageId) > Number(newestId ?? 0) && (message.parentId === undefined || same(message.parentId, anchor)),
  )
}

/** After a timeout or a lost connection the server may still have answered: the stored messages are the truth. */
async function answerArrived(conversationId, known) {
  try {
    return arrivedIn(await getMessages(conversationId), known)
  } catch {
    return false
  }
}

/**
 * A stalled or broken stream (ledger V-31): the answer is usually stored already, or will be within the server's own limit, so
 * the stored messages are read now and then until it is there or the server has certainly given up. At least one read is made.
 */
async function awaitStoredAnswer(conversationId, known, startedAt) {
  for (;;) {
    if (await answerArrived(conversationId, known)) {
      return true
    }
    if (Date.now() - startedAt + ANSWER_LOOK_EVERY_MS > ANSWER_LOOK_UNTIL_MS) {
      return false
    }
    await new Promise((resolve) => setTimeout(resolve, ANSWER_LOOK_EVERY_MS))
  }
}

/**
 * The one question a student may have in flight (NFR-11), held above the routes so that it survives moving between
 * screens: the request keeps running, and coming back to its conversation shows the progress again. A failure is
 * kept until its conversation is shown, so the question can be put back in the box (G-e point 6). Nothing here is
 * stored anywhere: after a reload the message list is the truth, and a question still being answered on the server
 * simply appears once it is stored.
 *
 * Since Sprint 8B (E3) the same question may be an edit of the student's own message (`editOf`) or a regeneration of an answer
 * (`regenerateOf`), and the answer being written can be stopped (`stop`), which the server ends with what it wrote.
 */
export function ChatProvider({ children }) {
  const { session } = useAuth()
  const navigate = useNavigate()
  const [pending, setPending] = useState(null)
  const [failure, setFailure] = useState(null)
  const [version, setVersion] = useState(0)
  const busy = useRef(false)

  // Signing out, or a session that ended, leaves nothing of the chat behind.
  useEffect(() => {
    if (session === null) {
      busy.current = false
      setPending(null)
      setFailure(null)
    }
  }, [session])

  const send = useCallback(
    async ({ conversationId, question, known = {}, more = false, rewrite = false, editOf = null, regenerateOf = null }) => {
      if (busy.current) {
        return
      }
      busy.current = true
      const startedAt = Date.now()
      let id = conversationId
      setFailure(null)
      // `step` is the last step the server reported and `text` the answer so far (item B4). Both belong to this question
      // only, and both are dropped with it: when the answer is done the stored messages are what is shown. `anchor` is where the
      // question sits, so the screen shows the conversation up to it while an edit or a regeneration is answered.
      const asking = {
        conversationId: id,
        question,
        startedAt,
        step: null,
        text: '',
        anchor: known.anchor ?? null,
        branching: editOf != null || regenerateOf != null,
        // asked from the empty assistant: the conversation is created by this question, and its screen shows it from the press
        fromNew: conversationId == null,
        showQuestion: regenerateOf == null,
        stopping: false,
        // true while a broken or stalled stream is followed by reading the stored answer (T-08): the screen says so in the thread
        recovering: false,
      }
      setPending(asking)
      const handlers = {
        onStatus: (step) => {
          asking.step = step
          setPending((current) => (current === null ? null : { ...current, step }))
        },
        onDelta: (piece) => {
          asking.text += piece
          setPending((current) => (current === null ? null : { ...current, text: asking.text }))
        },
        // what was written before a tool call is not the answer (Decision 92): the screen drops it and waits for the next words
        onReset: () => {
          asking.text = ''
          setPending((current) => (current === null ? null : { ...current, text: '' }))
        },
      }
      try {
        if (id == null) {
          id = (await startConversation()).conversationId
          asking.conversationId = id
          setPending({ ...asking })
          navigate(`/assistant/${id}`)
          setVersion((current) => current + 1)
        }
        if (regenerateOf != null) {
          await regenerateStreaming(id, regenerateOf, handlers)
        } else {
          await askStreaming(id, question, { ...handlers, more, rewrite, editOf })
        }
      } catch (error) {
        if (error?.status === 401) {
          // The session is over; the api module has already sent the student back to sign-in.
          busy.current = false
          setPending(null)
          return
        }
        // A stall is a connection that stopped carrying the answer, not a server that failed: the answer is looked for until the
        // server has certainly given up. After a timeout or a lost connection one look is enough, as before.
        const where = { anchor: known.anchor ?? null, newestId: known.newestId ?? 0 }
        if (id != null && ['stalled', 'timeout', 'network'].includes(error?.kind)) {
          setPending((current) => (current === null ? null : { ...current, recovering: true }))
        }
        const stored =
          id == null
            ? false
            : error?.kind === 'stalled'
              ? await awaitStoredAnswer(id, where, startedAt)
              : (error?.kind === 'timeout' || error?.kind === 'network') && (await answerArrived(id, where))
        if (stored) {
          // The answer was stored after all; there is nothing to apologise for.
        } else {
          setFailure({
            conversationId: id,
            question,
            message: messageFor(error),
            more,
            rewrite,
            editOf,
            regenerateOf,
            // where it was asked, so that "Try again" asks from the same place and a re-read can tell whether it was answered after all
            known: where,
          })
        }
      }
      busy.current = false
      setPending(null)
      setVersion((current) => current + 1)
      // an answer that finishes while the tab is hidden marks the tab's title until the student is back (T-23, IX-31)
      notifyAttention()
    },
    [navigate],
  )

  // Stop (E3 plan §6): a request of its own, since a dropped connection is not a stop. The stream then ends with the stored answer.
  const stop = useCallback(async () => {
    const current = pending
    if (current === null || current.conversationId == null || current.stopping) {
      return
    }
    setPending((now) => (now === null ? null : { ...now, stopping: true }))
    try {
      await stopAnswer(current.conversationId)
    } catch {
      setPending((now) => (now === null ? null : { ...now, stopping: false }))
    }
  }, [pending])

  const clearFailure = useCallback(() => setFailure(null), [])

  const value = useMemo(
    () => ({ pending, failure, version, send, stop, clearFailure }),
    [pending, failure, version, send, stop, clearFailure],
  )
  return <ChatContext.Provider value={value}>{children}</ChatContext.Provider>
}

export function useChat() {
  const value = useContext(ChatContext)
  if (value === null) {
    throw new Error('useChat must be used inside <ChatProvider>')
  }
  return value
}
