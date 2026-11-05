import { useState } from 'react'

import { deleteNote, keepNote } from '../api.js'
import { describe } from '../errors.js'
import { KEEP_INTRO, KEEP_NO, KEPT, MEMORY_KEEP, NOT_KEPT, keepHeading, sourceLabel } from '../memoryText.js'
import { ErrorMessage, secondaryButtonClass } from './ui.jsx'

/**
 * The keep card on an empty conversation (v2 plan 6.9, item 3.2; Decision 80(d)): what the memory job suggested after the
 * student's last conversation, one item at a time. Keep makes it used from the next conversation; No deletes it. Nothing is used
 * before the student's press, and the panel on the Profile screen offers the same choices.
 */
export function KeepCard({ items = [] }) {
  const [answers, setAnswers] = useState({})
  const [busy, setBusy] = useState(null)
  const [error, setError] = useState(null)

  if (items.length === 0) {
    return null
  }

  async function answer(item, keep) {
    setBusy(item.id)
    setError(null)
    try {
      await (keep ? keepNote(item.id) : deleteNote(item.id))
      setAnswers((previous) => ({ ...previous, [item.id]: keep ? 'kept' : 'not' }))
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(null)
    }
  }

  const heading = keepHeading(items.length)
  return (
    <section aria-label={heading} className="flex flex-col gap-2 rounded-card bg-grouped p-4">
      <p className="font-semibold">{heading}</p>
      <p className="text-subhead text-text-secondary">{KEEP_INTRO}</p>
      <ul className="flex flex-col divide-y divide-separator">
        {items.map((item) => (
          <li key={item.id} className="flex flex-col gap-2 py-3">
            <span className="break-words">{item.content}</span>
            {item.proposal !== 'ADD' && <span className="text-subhead text-text-secondary">{sourceLabel({ ...item, pending: true })}</span>}
            {answers[item.id] ? (
              <p aria-live="polite" className="text-subhead text-text-secondary">
                {answers[item.id] === 'kept' ? KEPT : NOT_KEPT}
              </p>
            ) : (
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  disabled={busy !== null}
                  aria-label={`${MEMORY_KEEP}: ${item.content}`}
                  onClick={() => answer(item, true)}
                  className={secondaryButtonClass}
                >
                  {MEMORY_KEEP}
                </button>
                <button
                  type="button"
                  disabled={busy !== null}
                  aria-label={`${KEEP_NO}: ${item.content}`}
                  onClick={() => answer(item, false)}
                  className={secondaryButtonClass}
                >
                  {KEEP_NO}
                </button>
              </div>
            )}
          </li>
        ))}
      </ul>
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
    </section>
  )
}
