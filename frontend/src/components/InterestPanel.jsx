import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'

import { deleteInterestFacet, deleteInterestResult, getInterestFacets, getInterestResult } from '../api.js'
import { describe } from '../errors.js'
import {
  PANEL_CANCEL,
  PANEL_DELETE,
  PANEL_DELETE_CONFIRM,
  PANEL_DELETE_WARNING,
  PANEL_EMPTY,
  PANEL_FACETS,
  PANEL_FACETS_NOTE,
  PANEL_FACET_DELETE,
  PANEL_LEANED,
  PANEL_LEANED_NONE,
  PANEL_LOADING,
  PANEL_MINI_IP,
  PANEL_TAKE,
  PANEL_TITLE,
  TAKE_AGAIN,
  dayOf,
  takenOn,
} from '../interestText.js'
import { ErrorMessage, destructiveButtonClass, secondaryButtonClass } from './ui.jsx'

const linkClass =
  'rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg'

/** What the student kept about the work they enjoy (Decision 95(c)), each line with its own delete; nothing when there is none. */
function FacetList({ facets, busy, onDelete }) {
  if (facets.length === 0) {
    return null
  }
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{PANEL_FACETS}</h3>
      <ul aria-label={PANEL_FACETS} className="flex flex-col gap-2">
        {facets.map((facet) => (
          <li
            key={facet.id}
            className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-border-tint bg-tint px-4 py-2"
          >
            <span className="min-w-0 break-words">{facet.content}</span>
            <button type="button" disabled={busy} onClick={() => onDelete(facet.id)} className={secondaryButtonClass}>
              {PANEL_FACET_DELETE}
            </button>
          </li>
        ))}
      </ul>
      <p className="text-sm text-muted-ink">{PANEL_FACETS_NOTE}</p>
    </div>
  )
}

/**
 * The student's interest check result on the Profile screen (Decision 83(c), (g)(2); Decision 95(c); Decision 102(f)): what the
 * adaptive check's answers leaned towards, with no number, or, for a result saved from the Mini-IP before Sprint 6C, its six scores out
 * of 20 with a line saying it counts only a little until the new check replaces it; the day it was taken, then what they kept about the work they enjoy, each line deletable on its own, with a link to take the
 * check again and a control that deletes the result and the lines with it. The scores are the student's own and are shown to them here and nowhere else; the
 * lists the result makes show no score. Deleting asks once more on the panel itself, never in a browser dialog.
 */
export function InterestPanel() {
  const [result, setResult] = useState({ state: 'loading', data: null })
  const [facets, setFacets] = useState([])
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  const load = useCallback(() => {
    Promise.all([getInterestResult(), getInterestFacets()])
      .then(([found, kept]) => {
        setResult({ state: 'ready', data: found ?? null })
        setFacets(Array.isArray(kept) ? kept : [])
      })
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

  async function removeFacet(id) {
    setBusy(true)
    setError(null)
    try {
      await deleteInterestFacet(id)
      setFacets((current) => current.filter((facet) => facet.id !== id))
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
          <FacetList facets={facets} busy={busy} onDelete={removeFacet} />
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
          {result.data.check === 'mini-ip' ? (
            <>
              <p className="text-muted-ink">{PANEL_MINI_IP}</p>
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
            </>
          ) : result.data.leaning.length > 0 ? (
            <div className="flex flex-col gap-2">
              <p>{PANEL_LEANED}</p>
              <ul aria-label={PANEL_TITLE} className="list-disc pl-6">
                {result.data.leaning.map((kind) => (
                  <li key={kind}>{kind}</li>
                ))}
              </ul>
            </div>
          ) : (
            <p>{PANEL_LEANED_NONE}</p>
          )}
          {/* Decision 95(c): what the student kept; the delete control below deletes it with the scores. */}
          <FacetList facets={facets} busy={busy} onDelete={removeFacet} />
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
