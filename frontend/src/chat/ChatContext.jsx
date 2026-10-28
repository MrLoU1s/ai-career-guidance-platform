import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router'

import { askStreaming, getMessages, startConversation } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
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

/** After a timeout or a lost connection the server may still have answered: the stored messages are the truth. */
async function answerArrived(conversationId, knownMessages) {
  try {
    return (await getMessages(conversationId)).length > knownMessages
  } catch {
    return false
  }
}

/**
 * A stalled or broken stream (ledger V-31): the answer is usually stored already, or will be within the server's own limit, so
 * the stored messages are read now and then until it is there or the server has certainly given up. At least one read is made.
 */
async function awaitStoredAnswer(conversationId, knownMessages, startedAt) {
  for (;;) {
    if (await answerArrived(conversationId, knownMessages)) {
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
    async ({ conversationId, question, knownMessages, more = false, rewrite = false }) => {
      if (busy.current) {
        return
      }
      busy.current = true
      const startedAt = Date.now()
      let id = conversationId
      setFailure(null)
      // `step` is the last step the server reported and `text` the answer so far (item B4). Both belong to this question
      // only, and both are dropped with it: when the answer is done the stored messages are what is shown.
      const asking = { conversationId: id, question, startedAt, step: null, text: '' }
      setPending(asking)
      try {
        if (id == null) {
          id = (await startConversation()).conversationId
          asking.conversationId = id
          setPending({ ...asking })
          navigate(`/guidance/${id}`)
          setVersion((current) => current + 1)
        }
        await askStreaming(id, question, {
          more,
          rewrite,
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
        })
      } catch (error) {
        if (error?.status === 401) {
          // The session is over; the api module has already sent the student back to sign-in.
          busy.current = false
          setPending(null)
          return
        }
        // A stall is a connection that stopped carrying the answer, not a server that failed: the answer is looked for until the
        // server has certainly given up. After a timeout or a lost connection one look is enough, as before.
        const stored =
          id == null
            ? false
            : error?.kind === 'stalled'
              ? await awaitStoredAnswer(id, knownMessages, startedAt)
              : (error?.kind === 'timeout' || error?.kind === 'network') && (await answerArrived(id, knownMessages))
        if (stored) {
          // The answer was stored after all; there is nothing to apologise for.
        } else {
          setFailure({ conversationId: id, question, message: messageFor(error), more, rewrite })
        }
      }
      busy.current = false
      setPending(null)
      setVersion((current) => current + 1)
    },
    [navigate],
  )

  const clearFailure = useCallback(() => setFailure(null), [])

  const value = useMemo(
    () => ({ pending, failure, version, send, clearFailure }),
    [pending, failure, version, send, clearFailure],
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
