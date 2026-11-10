import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'

import { deleteInterestFacet, deleteInterestResult, getInterestFacets, getInterestResult } from '../api.js'
import { describe } from '../errors.js'
import {
  PANEL_DELETE,
  PANEL_DELETE_CONFIRM,
  PANEL_DELETE_TITLE,
  PANEL_DELETE_WARNING,
  PANEL_EMPTY,
  PANEL_FACETS,
  PANEL_FACETS_NOTE,
  PANEL_FACET_DELETE,
  PANEL_FACET_DELETED,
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
import { TrashIcon } from './AnimatedIcons.jsx'
import { IconButton, buttonClass } from './controls.jsx'
import { ConfirmSheet } from './Sheet.jsx'
import { LoadFailed, Loading, SkeletonText } from './states.jsx'
import { ErrorMessage, destructiveButtonClass } from './ui.jsx'
import { UndoNotice, useUndo } from './UndoNotice.jsx'

const linkClass = buttonClass('secondary')

/** What the student kept about the work they enjoy (Decision 95(c)), each line with its own delete; nothing when there is none. */
function FacetList({ facets, onDelete }) {
  if (facets.length === 0) {
    return null
  }
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-subhead font-semibold text-text-secondary">{PANEL_FACETS}</h3>
      <ul aria-label={PANEL_FACETS} className="flex flex-col divide-y divide-separator">
        {facets.map((facet) => (
          <li
            key={facet.id}
            className="flex flex-wrap items-center justify-between gap-4 py-3"
          >
            <span className="min-w-0 break-words">{facet.content}</span>
            <IconButton label={PANEL_FACET_DELETE} icon={TrashIcon} destructive onClick={() => onDelete(facet.id)} />
          </li>
        ))}
      </ul>
      <p className="text-subhead text-text-secondary">{PANEL_FACETS_NOTE}</p>
    </div>
  )
}

/**
 * The student's interest check result on the Profile screen (Decision 83(c), (g)(2); Decision 95(c); Decision 102(f)): what the
 * adaptive check's answers leaned towards, with no number, or, for a result saved from the Mini-IP before Sprint 6C, its six scores out
 * of 20 with a line saying it counts only a little until the new check replaces it; the day it was taken, then what they kept about the work they enjoy, each line deletable on its own, with a link to take the
 * check again and a control that deletes the result and the lines with it. The scores are the student's own and are shown to them here and nowhere else; the
 * lists the result makes show no score. Deleting the result asks first in a sheet, never in a browser dialog; one kept line goes at once
 * with five seconds to undo it (T-11).
 */
export function InterestPanel() {
  const [result, setResult] = useState({ state: 'loading', data: null })
  const [facets, setFacets] = useState([])
  const [confirming, setConfirming] = useState(false)
  const [error, setError] = useState(null)
  // one kept line deleted goes at once and can be brought back for five seconds (T-11)
  const undo = useUndo({ returnFocus: () => document.getElementById('interest-check-title') })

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

  // "Try again" on a failed read (T-32): back to loading, with the old reason gone
  function retry() {
    setError(null)
    setResult({ state: 'loading', data: null })
    load()
  }

  // the sheet says a failure itself and stays open; a line held back is sent first, so the two requests go in order
  async function remove() {
    await undo.flush()
    await deleteInterestResult()
    setConfirming(false)
    load()
  }

  function removeFacet(id) {
    setError(null)
    undo.remove({
      key: id,
      words: PANEL_FACET_DELETED,
      commit: () => deleteInterestFacet(id),
      onFailed: (failure) => setError(describe(failure)),
    })
  }
  const shownFacets = facets.filter((facet) => !undo.hides(facet.id))

  const state = { back: '/you/interests', done: '/you/interests' }

  return (
    <section
      id="interest-check"
      aria-labelledby="interest-check-title"
      className="flex flex-col gap-4 rounded-card bg-grouped p-6"
    >
      <h2 id="interest-check-title" tabIndex={-1} className="text-title-2">
        {PANEL_TITLE}
      </h2>
      {result.state === 'loading' && (
        <Loading what={PANEL_LOADING}>
          <SkeletonText lines={2} />
        </Loading>
      )}
      {result.state === 'failed' && (
        <LoadFailed what="Your interest check" onRetry={retry}>
          {error}
        </LoadFailed>
      )}
      {result.state === 'ready' && result.data === null && (
        <>
          <p className="text-text-secondary">{PANEL_EMPTY}</p>
          <FacetList facets={shownFacets} onDelete={removeFacet} />
          <div>
            <Link to="/careers/interests" state={state} className={linkClass}>
              {PANEL_TAKE}
            </Link>
          </div>
        </>
      )}
      {result.state === 'ready' && result.data !== null && (
        <>
          <p className="text-text-secondary">{takenOn(dayOf(result.data.takenAt))}</p>
          {result.data.check === 'mini-ip' ? (
            <>
              <p className="text-text-secondary">{PANEL_MINI_IP}</p>
              <ul aria-label={PANEL_TITLE} className="flex flex-col divide-y divide-separator">
                {result.data.scores.map((score) => (
                  <li
                    key={score.type}
                    className="flex flex-wrap items-center justify-between gap-4 py-3"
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
          <FacetList facets={shownFacets} onDelete={removeFacet} />
          <div className="flex flex-wrap items-center gap-4">
            <Link to="/careers/interests" state={state} className={linkClass}>
              {TAKE_AGAIN}
            </Link>
            <button type="button" onClick={() => setConfirming(true)} className={destructiveButtonClass}>
              {PANEL_DELETE}
            </button>
          </div>
          {confirming && (
            <ConfirmSheet
              title={PANEL_DELETE_TITLE}
              confirm={PANEL_DELETE_CONFIRM}
              onConfirm={remove}
              onClose={() => setConfirming(false)}
              returnFocus={() => document.getElementById('interest-check-title')}
            >
              <p>{PANEL_DELETE_WARNING}</p>
            </ConfirmSheet>
          )}
        </>
      )}
      <div aria-live="polite">
        <ErrorMessage>{result.state === 'failed' ? null : error}</ErrorMessage>
      </div>
      <UndoNotice undo={undo} />
    </section>
  )
}
