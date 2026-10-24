import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'

import { deleteInterestResult, getInterestResult } from '../api.js'
import { describe } from '../errors.js'
import {
  PANEL_CANCEL,
  PANEL_DELETE,
  PANEL_DELETE_CONFIRM,
  PANEL_DELETE_WARNING,
  PANEL_EMPTY,
  PANEL_LOADING,
  PANEL_TAKE,
  PANEL_TASKS_NO,
  PANEL_TASKS_YES,
  PANEL_TITLE,
  TAKE_AGAIN,
  dayOf,
  takenOn,
} from '../interestText.js'
import { ErrorMessage, destructiveButtonClass, secondaryButtonClass } from './ui.jsx'

const linkClass =
  'rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg'

/** The tasks of one answer, under a small heading; nothing at all when the student gave none. */
function TaskList({ title, tasks }) {
  if (tasks.length === 0) {
    return null
  }
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{title}</h3>
      <ul aria-label={title} className="flex flex-col gap-2">
        {tasks.map((task) => (
          <li key={task.cardId} className="rounded-xl border border-border-tint bg-tint px-4 py-2">
            {task.text}
          </li>
        ))}
      </ul>
    </div>
  )
}

/**
 * The student's interest check result on the Profile screen (Decision 83(c), (g)(2); Decision 89(d)): the six scores, out of 20, and
 * the day they were taken, then the tasks they said they would enjoy and would not, with a link to take the check again and a control
 * that deletes the result and the tasks with it. The scores are the student's own and are shown to them here and nowhere else; the
 * lists the result makes show no score. Deleting asks once more on the panel itself, never in a browser dialog.
 */
export function InterestPanel() {
  const [result, setResult] = useState({ state: 'loading', data: null })
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  const load = useCallback(() => {
    getInterestResult()
      .then((found) => setResult({ state: 'ready', data: found ?? null }))
      .catch((failure) => {
        setResult({ state: 'failed', data: null })
        setError(describe(failure))
      })
  }, [])

  useEffect(load, [load])

  async function remove() {
    setBusy(true)
    setError(null)
    try {
      await deleteInterestResult()
      setConfirming(false)
      load()
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  const state = { back: '/profile', done: '/profile' }

  return (
    <section
      id="interest-check"
      aria-labelledby="interest-check-title"
      className="flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
    >
      <h2 id="interest-check-title" className="text-xl">
        {PANEL_TITLE}
      </h2>
      {result.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {PANEL_LOADING}
        </p>
      )}
      {result.state === 'ready' && result.data === null && (
        <>
          <p className="text-muted-ink">{PANEL_EMPTY}</p>
          <div>
            <Link to="/interests" state={state} className={linkClass}>
              {PANEL_TAKE}
            </Link>
          </div>
        </>
      )}
      {result.state === 'ready' && result.data !== null && (
        <>
          <p className="text-muted-ink">{takenOn(dayOf(result.data.takenAt))}</p>
          <ul aria-label={PANEL_TITLE} className="flex flex-col gap-2">
            {result.data.scores.map((score) => (
              <li
                key={score.type}
                className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-border-tint bg-tint px-4 py-2"
              >
                <span className="min-w-0 break-words">{score.label}</span>
                <span className="font-semibold">
                  {score.score} of {result.data.outOf}
                </span>
              </li>
            ))}
          </ul>
          {/* Decision 89(d): the tasks the student said they would, and would not, enjoy; their delete control below deletes both. */}
          <TaskList title={PANEL_TASKS_YES} tasks={result.data.tasks?.yes ?? []} />
          <TaskList title={PANEL_TASKS_NO} tasks={result.data.tasks?.no ?? []} />
          {!confirming && (
            <div className="flex flex-wrap items-center gap-4">
              <Link to="/interests" state={state} className={linkClass}>
                {TAKE_AGAIN}
              </Link>
              <button type="button" disabled={busy} onClick={() => setConfirming(true)} className={destructiveButtonClass}>
                {PANEL_DELETE}
              </button>
            </div>
          )}
          {confirming && (
            <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted-bg px-4 py-2">
              <p className="grow">{PANEL_DELETE_WARNING}</p>
              <button type="button" disabled={busy} onClick={remove} className={destructiveButtonClass}>
                {PANEL_DELETE_CONFIRM}
              </button>
              <button type="button" disabled={busy} onClick={() => setConfirming(false)} className={secondaryButtonClass}>
                {PANEL_CANCEL}
              </button>
            </div>
          )}
        </>
      )}
      <div aria-live="polite">
        <ErrorMessage>{error}</ErrorMessage>
      </div>
    </section>
  )
}
