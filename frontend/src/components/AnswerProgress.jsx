import { useEffect, useState } from 'react'

import { NEXT_IN_LINE, PROGRESS, SLOW } from '../chat/copy.js'
import { SLOW_AFTER_MS } from '../chat/timing.js'

/**
 * What the student sees while an answer is on its way (Decision 35(e); Decision 53, D4 and D5). It is a plain
 * request and response (NFR-10), so there is nothing to stream: an indicator that only says something is happening,
 * with no percentage and no countdown, and one honest sentence. After a minute it admits the answer is slow; while
 * the question is queued behind another student's it says so. The dots stand still under prefers-reduced-motion.
 *
 * @param startedAt when the question was sent (milliseconds), so the minute survives leaving and returning
 * @param waiting true while the server reports the question queued for the model
 */
export function AnswerProgress({ startedAt, waiting }) {
  const [slow, setSlow] = useState(() => Date.now() - startedAt >= SLOW_AFTER_MS)

  useEffect(() => {
    const remaining = SLOW_AFTER_MS - (Date.now() - startedAt)
    if (remaining <= 0) {
      setSlow(true)
      return undefined
    }
    setSlow(false)
    const timer = setTimeout(() => setSlow(true), remaining)
    return () => clearTimeout(timer)
  }, [startedAt])

  const text = waiting ? NEXT_IN_LINE : slow ? SLOW : PROGRESS
  return (
    <li className="flex justify-start">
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
    </li>
  )
}
