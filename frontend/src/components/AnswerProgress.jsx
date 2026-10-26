import { useEffect, useState } from 'react'

import { NEXT_IN_LINE, PROGRESS, SLOW, STEP_COPY } from '../chat/copy.js'
import { SLOW_AFTER_MS } from '../chat/timing.js'

const CHAT_WORDS = { progress: PROGRESS, slow: SLOW, nextInLine: NEXT_IN_LINE }

/**
 * What the student sees while a request to the model is on its way (Decision 35(e); Decision 53, D4 and D5). It is a
 * plain request and response (NFR-10), so there is nothing to stream: an indicator that only says something is
 * happening, with no percentage and no countdown, and one honest sentence. After a while it admits the wait is long;
 * while the request is queued behind another student's it says so. The dots stand still under prefers-reduced-motion.
 *
 * @param startedAt when the request was sent (milliseconds), so the wait survives leaving and returning
 * @param waiting true while the server reports the request queued for the model
 * @param slowAfterMs how long before the text admits the wait is long (a CV review: 90 s), or null for never (the chat, whose steps
 *        say what is happening: plan M-22)
 * @param words the three sentences: while it runs, when it is slow, and while it is queued
 * @param step the step the server last reported (item B4), or null; it replaces the general sentence while the wait is
 *        not yet long, and "queued" is the same thing as waiting
 * @param steps the sentence for each step; a CV review reports none
 */
export function ProgressIndicator({
  startedAt,
  waiting,
  slowAfterMs = SLOW_AFTER_MS,
  words = CHAT_WORDS,
  step = null,
  steps = {},
}) {
  const [slow, setSlow] = useState(() => slowAfterMs !== null && Date.now() - startedAt >= slowAfterMs)

  useEffect(() => {
    if (slowAfterMs === null) {
      setSlow(false)
      return undefined
    }
    const remaining = slowAfterMs - (Date.now() - startedAt)
    if (remaining <= 0) {
      setSlow(true)
      return undefined
    }
    setSlow(false)
    const timer = setTimeout(() => setSlow(true), remaining)
    return () => clearTimeout(timer)
  }, [startedAt, slowAfterMs])

  const text = waiting || step === 'queued' ? words.nextInLine : slow ? words.slow : (steps[step] ?? words.progress)
  return (
    <div
      role="status"
      className="flex max-w-full items-center gap-4 rounded-2xl border border-border-tint bg-surface px-6 py-4 lg:max-w-3xl"
    >
      <span aria-hidden="true" className="flex shrink-0 gap-1">
        {[0, 1, 2].map((dot) => (
          <span
            key={dot}
            className="size-2 animate-pulse rounded-full bg-primary"
            style={{ animationDelay: `${dot * 200}ms` }}
          />
        ))}
      </span>
      <span>{text}</span>
    </div>
  )
}

/** The chat's own: a message in the thread, in the chat's words, saying the step the server reports and nothing about time. */
export function AnswerProgress({ startedAt, waiting = false, step }) {
  return (
    <li className="flex justify-start">
      <ProgressIndicator startedAt={startedAt} waiting={waiting} step={step} steps={STEP_COPY} slowAfterMs={null} />
    </li>
  )
}
