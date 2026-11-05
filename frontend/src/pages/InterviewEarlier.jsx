import { useCallback, useEffect, useState } from 'react'
import { useParams } from 'react-router'

import { getMessages } from '../api.js'
import { Message } from '../components/Message.jsx'
import { LoadFailed, Loading, SkeletonThread } from '../components/states.jsx'
import { TextLink, noteClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { BACK_TO_LIST, EARLIER_TITLE, SESSION_LOADING } from '../interviewText.js'

export const EARLIER_NOTE =
  'This practice session was made by an earlier version of the platform. You can read it here; to practise again, start a new session.'

// A practice session of version 1 (Decision 99): a conversation of kind INTERVIEW, kept for the student to read. It takes no answers
// (the server refuses them), so the screen shows its messages and no box, and none of the buttons stored with them.
export function InterviewEarlier() {
  const { conversationId } = useParams()
  const [thread, setThread] = useState({ state: 'loading', messages: [], error: null })

  // read again after a failure ("Try again", T-32); a read that arrives after the student has left changes nothing
  const load = useCallback(() => {
    let current = true
    setThread({ state: 'loading', messages: [], error: null })
    getMessages(conversationId)
      .then((messages) => current && setThread({ state: 'ready', messages, error: null }))
      .catch((error) => current && setThread({ state: 'failed', messages: [], error: describe(error) }))
    return () => {
      current = false
    }
  }, [conversationId])

  useEffect(() => load(), [load])

  return (
    <div className="flex max-w-content flex-col gap-4">
      <TextLink to="/interview">{BACK_TO_LIST}</TextLink>
      <h1 className="text-title-1">{EARLIER_TITLE}</h1>
      <p className={noteClass}>{EARLIER_NOTE}</p>
      {thread.state === 'loading' && (
        <Loading what={SESSION_LOADING}>
          <SkeletonThread />
        </Loading>
      )}
      {thread.state === 'failed' && (
        <LoadFailed what="This practice session" onRetry={load}>
          {thread.error}
        </LoadFailed>
      )}
      <ul aria-label="Messages" className="flex flex-col gap-4">
        {thread.messages.map((message) => (
          <Message
            key={message.messageId}
            messageId={message.messageId}
            sender={message.sender}
            content={message.content}
            retrievedFrom={message.retrievedFrom}
            citations={message.citations}
          />
        ))}
      </ul>
    </div>
  )
}
