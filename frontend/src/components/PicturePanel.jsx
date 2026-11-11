import { useCallback, useEffect, useState } from 'react'
import { ArrowLeftRight, Plus } from 'lucide-react'

import { addPictureEntry, changePictureEntry, getPicture, removePictureEntry } from '../api.js'
import { describe } from '../errors.js'
import {
  ADD_AVOID,
  ADD_AVOID_TITLE,
  ADD_WANT,
  ADD_WANT_TITLE,
  ALL_ADDED,
  AVOIDED_HEADING,
  BRINGS_HEADING,
  MOVED_TO_AVOID,
  MOVED_TO_WANT,
  MOVE_TO_AVOID,
  MOVE_TO_WANT,
  NOTHING_HERE,
  PICTURE_EMPTY,
  PICTURE_INTRO,
  PICTURE_LOADING,
  PICTURE_READING,
  PICTURE_TITLE,
  REMOVE,
  REMOVED,
  STRENGTH_LABEL,
  STRENGTH_OPTIONS,
  TAB_AVOID,
  TAB_WANT,
  WANTED_HEADING,
  sourceOf,
} from '../pictureText.js'
import { LoadFailed, Loading, SkeletonRows } from './states.jsx'
import { TrashIcon } from './AnimatedIcons.jsx'
import { Button, IconButton } from './controls.jsx'
import { SegmentedControl } from './SegmentedControl.jsx'
import { Sheet } from './Sheet.jsx'
import { ErrorMessage } from './ui.jsx'
import { UndoNotice, useUndo } from './UndoNotice.jsx'

const other = (direction) => (direction === 'for' ? 'against' : 'for')

/**
 * One kind of work in the picture, as a row (Sprint 8E.3): its name and two icon actions in the same place on every row (move to the
 * other list, remove), where it came from (and the words it came from), and a two-step control for how much, "A little" or "Strongly".
 */
function WorkEntry({ entry, direction, busy, onStrength, onMove, onRemove }) {
  return (
    <li className="flex flex-col gap-2 py-3">
      <div className="flex items-center gap-1">
        <span className="min-w-0 grow font-semibold wrap-anywhere">{entry.label}</span>
        <IconButton label={direction === 'for' ? MOVE_TO_AVOID : MOVE_TO_WANT} icon={ArrowLeftRight} disabled={busy} onClick={() => onMove(entry)} />
        <IconButton label={REMOVE} icon={TrashIcon} destructive disabled={busy} onClick={() => onRemove(entry.id)} />
      </div>
      <p className="text-subhead text-text-secondary">
        {sourceOf(entry.source, entry.origin)}
        {entry.words ? `: “${entry.words}”` : ''}
      </p>
      <SegmentedControl
        label={`${STRENGTH_LABEL}: ${entry.label}`}
        options={STRENGTH_OPTIONS}
        value={entry.strength}
        disabled={busy}
        onChange={(strength) => strength !== entry.strength && onStrength(entry, direction, strength)}
        className="max-w-[16rem]"
      />
    </li>
  )
}

/** The kinds of work the student has no entry for, in a sheet: a press adds one, as their own and strongly. Nothing is typed. */
function AddSheet({ direction, kinds, onPick, onClose, returnFocus }) {
  const [problem, setProblem] = useState(null)
  const [adding, setAdding] = useState(null)

  async function pick(kind) {
    setProblem(null)
    setAdding(kind.kind)
    try {
      await onPick(kind)
      onClose()
    } catch (failure) {
      setProblem(describe(failure))
      setAdding(null)
    }
  }

  return (
    <Sheet title={direction === 'for' ? ADD_WANT_TITLE : ADD_AVOID_TITLE} onClose={onClose} returnFocus={returnFocus} tall>
      <div className="flex flex-col gap-3">
        <ErrorMessage>{problem}</ErrorMessage>
        {kinds.length === 0 && <p className="text-text-secondary">{ALL_ADDED}</p>}
        <ul className="flex flex-col divide-y divide-separator">
          {kinds.map((kind) => (
            <li key={kind.kind}>
              <button
                type="button"
                disabled={adding !== null}
                aria-busy={adding === kind.kind || undefined}
                onClick={() => pick(kind)}
                className="flex min-h-11 w-full flex-col items-start gap-1 rounded-control px-1 py-3 text-left transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 disabled:cursor-not-allowed disabled:opacity-40"
              >
                <span className="font-semibold">{kind.label}</span>
                <span className="text-subhead text-text-secondary">{kind.sentence}</span>
              </button>
            </li>
          ))}
        </ul>
      </div>
    </Sheet>
  )
}

/**
 * "The work I want" (Decision 102(c), R-3; item 6B.3; redrawn in Sprint 8E.3): the kinds of work the student wants and would rather avoid,
 * on two tabs, "I want" and "I would avoid". Each row shows where it came from, a two-step control for "A little" and "Strongly", and two
 * icon actions in the same place on every row: move to the other list, remove. Move and remove go at once and can be brought back for
 * five seconds (T-11). "Add" opens a sheet of the kinds of work the student has no entry for yet; a press adds one as their own, strongly,
 * and nothing is typed. What they bring, read from their own words, can be removed. No score, number or fit label is shown.
 */
export function PicturePanel() {
  const [picture, setPicture] = useState({ state: 'loading', data: null })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [tab, setTab] = useState('want')
  const [adding, setAdding] = useState(false)
  // where each entry the student moved is going while the request is held, so it shows in the other list from the press and Undo
  // puts it back (T-11)
  const [moves, setMoves] = useState({})
  const undo = useUndo({ returnFocus: () => document.getElementById('the-work-i-want-title') })

  const load = useCallback(() => {
    getPicture()
      .then((data) => setPicture({ state: 'ready', data }))
      .catch((failure) => {
        setPicture({ state: 'failed', data: null })
        setError(describe(failure))
      })
  }, [])

  useEffect(load, [load])

  // "Try again" on a failed read (T-32): back to loading, with the old reason gone
  function retry() {
    setError(null)
    setPicture({ state: 'loading', data: null })
    load()
  }

  async function act(work) {
    setBusy(true)
    setError(null)
    try {
      await work()
      load()
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  const changeStrength = (entry, direction, strength) => act(() => changePictureEntry(entry.id, direction, strength))
  function remove(id) {
    setError(null)
    undo.remove({ key: id, words: REMOVED, commit: () => removePictureEntry(id), onFailed: (failure) => setError(describe(failure)) })
  }
  function move(entry, from) {
    setError(null)
    const to = other(from)
    setMoves((current) => ({ ...current, [entry.id]: to }))
    undo.remove({
      key: `move-${entry.id}`,
      words: to === 'against' ? MOVED_TO_AVOID : MOVED_TO_WANT,
      commit: () => changePictureEntry(entry.id, to, entry.strength).then(load),
      onFailed: (failure) => setError(describe(failure)),
    })
  }
  async function add(kind) {
    const created = await addPictureEntry(kind.kind, tab === 'want' ? 'for' : 'against')
    setPicture((current) => (current.data ? { ...current, data: addedTo(current.data, created, tab === 'want') } : current))
    load()
  }

  // The lists as they now stand: what was removed is hidden, what was moved is in the other list
  const data = picture.data
  const entries = data && [...data.wanted.map((e) => ({ ...e, was: 'for' })), ...data.avoided.map((e) => ({ ...e, was: 'against' }))]
  const placed = entries?.filter((e) => !undo.hides(e.id)).map((e) => ({ ...e, now: undo.hides(`move-${e.id}`) && moves[e.id] ? moves[e.id] : e.was }))
  const wanted = placed?.filter((e) => e.now === 'for') ?? []
  const avoided = placed?.filter((e) => e.now === 'against') ?? []
  const brings = data?.brings.filter((fact) => !undo.hides(fact.id)) ?? []
  const empty = data && wanted.length === 0 && avoided.length === 0 && brings.length === 0
  const available = data?.available ?? []
  const direction = tab === 'want' ? 'for' : 'against'
  const shown = tab === 'want' ? wanted : avoided

  const tabs = [
    { value: 'want', label: TAB_WANT },
    { value: 'avoid', label: TAB_AVOID },
  ]

  return (
    <section id="the-work-i-want" aria-labelledby="the-work-i-want-title" className="flex flex-col gap-4">
      <div className="flex flex-col gap-2">
        <h2 id="the-work-i-want-title" tabIndex={-1} className="sr-only">
          {PICTURE_TITLE}
        </h2>
        <p className="text-text-secondary">{PICTURE_INTRO}</p>
      </div>
      {picture.state === 'loading' && (
        <Loading what={PICTURE_LOADING}>
          <SkeletonRows rows={3} />
        </Loading>
      )}
      {picture.state === 'failed' && (
        <LoadFailed what="What you want from your work" onRetry={retry}>
          {error}
        </LoadFailed>
      )}
      {picture.state === 'ready' && (
        <>
          {empty && <p>{PICTURE_EMPTY}</p>}
          {data.reading && <p role="status">{PICTURE_READING}</p>}
          <SegmentedControl kind="views" label={PICTURE_TITLE} options={tabs} value={tab} onChange={setTab} idPrefix="work" panelId={() => 'work-panel'} />
          <div id="work-panel" role="tabpanel" aria-labelledby={`work-tab-${tab}`} className="flex flex-col gap-3 rounded-card bg-grouped px-4 py-2">
            <div className="flex items-center justify-between gap-2 py-1">
              <h3 className="text-subhead font-semibold text-text-secondary">{tab === 'want' ? WANTED_HEADING : AVOIDED_HEADING}</h3>
              <Button onClick={() => setAdding(true)} className="shrink-0">
                <Plus aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                {tab === 'want' ? ADD_WANT : ADD_AVOID}
              </Button>
            </div>
            {shown.length === 0 && <p className="pb-3 text-text-secondary">{NOTHING_HERE}</p>}
            {shown.length > 0 && (
              <ul aria-label={tab === 'want' ? WANTED_HEADING : AVOIDED_HEADING} className="flex flex-col divide-y divide-separator">
                {shown.map((entry) => (
                  <WorkEntry key={entry.id} entry={entry} direction={direction} busy={busy} onStrength={changeStrength} onMove={(e) => move(e, direction)} onRemove={remove} />
                ))}
              </ul>
            )}
          </div>
          {brings.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-subhead font-semibold text-text-secondary">{BRINGS_HEADING}</h3>
              <ul aria-label={BRINGS_HEADING} className="flex flex-col divide-y divide-separator rounded-card bg-grouped px-4">
                {brings.map((fact) => (
                  <li key={fact.id} className="flex flex-wrap items-center justify-between gap-4 py-3">
                    <span className="min-w-0 break-words">{fact.content}</span>
                    <IconButton label={REMOVE} icon={TrashIcon} destructive disabled={busy} onClick={() => remove(fact.id)} />
                  </li>
                ))}
              </ul>
            </div>
          )}
        </>
      )}
      <ErrorMessage>{picture.state === 'failed' ? null : error}</ErrorMessage>
      {adding && (
        <AddSheet
          direction={direction}
          kinds={available.filter((kind) => !entries?.some((e) => e.kind === kind.kind))}
          onPick={add}
          onClose={() => setAdding(false)}
          returnFocus={() => document.getElementById('the-work-i-want-title')}
        />
      )}
      <UndoNotice undo={undo} />
    </section>
  )
}

/** The picture with one entry added to the list it was added to, so it shows before the list is read again. */
function addedTo(data, created, wanted) {
  const list = wanted ? 'wanted' : 'avoided'
  return {
    ...data,
    [list]: [...data[list], created],
    available: (data.available ?? []).filter((kind) => kind.kind !== created.kind),
  }
}
