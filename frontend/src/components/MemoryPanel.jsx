import { useCallback, useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router'

import { clearNotes, deleteNote, editNote, getMemory, keepNote, setMemorySwitch } from '../api.js'
import { describe } from '../errors.js'
import {
  KINDS,
  MEMORY_CANCEL,
  MEMORY_CLEAR,
  MEMORY_CLEAR_CONFIRM,
  MEMORY_CLEAR_TITLE,
  MEMORY_CLEAR_WARNING,
  MEMORY_DELETE,
  MEMORY_DELETED,
  MEMORY_EDIT,
  MEMORY_EDIT_LABEL,
  MEMORY_EMPTY,
  MEMORY_INTRO,
  MEMORY_KEEP,
  MEMORY_LOADING,
  MEMORY_NEEDS_TEXT,
  MEMORY_OFF_CONFIRM,
  MEMORY_OFF_EMPTY,
  MEMORY_OFF_TITLE,
  MEMORY_OFF_WARNING,
  MEMORY_PENDING_HEADING,
  MEMORY_PENDING_INTRO,
  MEMORY_RETIRED_HEADING,
  MEMORY_RETIRED_INTRO,
  MEMORY_SAVE,
  MEMORY_SWITCH,
  MEMORY_TITLE,
  MEMORY_UNAVAILABLE,
  MEMORY_UNAVAILABLE_KEPT,
  sourceLabel,
} from '../memoryText.js'
import { ErrorMessage, destructiveButtonClass, inputClass, secondaryButtonClass } from './ui.jsx'
import { Button, Switch } from './controls.jsx'
import { MissingNote, useMissing } from './missing.jsx'
import { ConfirmSheet } from './Sheet.jsx'
import { LoadFailed, Loading, SkeletonRows } from './states.jsx'
import { UndoNotice, useUndo } from './UndoNotice.jsx'

/**
 * "What I remember about you" (v2 plan 6.9, item 3.5; Decision 93), on the Profile screen and linked from the chat as
 * /profile#memory. It lists the student's own items: suggestions waiting to be kept first, then the kept ones by kind, then those
 * no longer current. Each can be edited (a kept one then counts as the student's own words) and deleted; a suggestion can be
 * kept; everything can be deleted at once, and memory switched off, which deletes it. One item deleted goes at once with five seconds
 * to undo it; deleting everything and switching off ask first in a sheet, never in a browser dialog (T-11). With memory off on the server, the switch is hidden but what was kept before stays
 * listed and deletable, as the consent statement promises.
 */
export function MemoryPanel() {
  const location = useLocation()
  const section = useRef(null)
  const [memory, setMemory] = useState({ state: 'loading', available: true, enabled: false, notes: [] })
  const [confirming, setConfirming] = useState(null)
  const [editing, setEditing] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  // one item deleted goes at once and can be brought back for five seconds (T-11)
  const undo = useUndo({ returnFocus: () => document.getElementById('memory-title') })
  // Save on a changed note says what it needs when pressed with the box empty (T-03)
  const editField = `memory-edit-${editing?.id}`
  const toSave = useMissing([{ field: editField, missing: editing !== null && editing.text.trim() === '', say: MEMORY_NEEDS_TEXT }])

  const load = useCallback(() => {
    getMemory()
      .then((found) =>
        setMemory({
          state: 'ready',
          available: found?.available !== false,
          enabled: Boolean(found?.enabled),
          notes: Array.isArray(found?.notes) ? found.notes : [],
        }),
      )
      .catch((failure) => {
        setMemory((previous) => ({ ...previous, state: 'failed' }))
        setError(describe(failure))
      })
  }, [])

  useEffect(load, [load])

  // "Try again" on a failed read (T-32): back to loading, with the old reason gone
  function retry() {
    setError(null)
    setMemory((previous) => ({ ...previous, state: 'loading' }))
    load()
  }

  useEffect(() => {
    if (location.hash === '#memory' && memory.state !== 'loading') {
      section.current?.scrollIntoView?.({ block: 'start' })
    }
  }, [location.hash, memory.state])

  async function act(step) {
    setBusy(true)
    setError(null)
    try {
      await step()
      setConfirming(null)
      setEditing(null)
      load()
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  function toggle(on) {
    if (on) {
      act(() => setMemorySwitch(true))
    } else {
      setConfirming('off')
    }
  }

  // what the sheets do: a failure is said inside the sheet, which stays open
  async function confirmed(step) {
    await undo.flush()
    await step()
    setConfirming(null)
    setEditing(null)
    load()
  }

  function remove(note) {
    setError(null)
    if (editing?.id === note.id) {
      setEditing(null)
    }
    undo.remove({ key: note.id, words: MEMORY_DELETED, commit: () => deleteNote(note.id), onFailed: (failure) => setError(describe(failure)) })
  }

  const notes = memory.notes.filter((note) => !undo.hides(note.id))
  const pending = notes.filter((note) => note.pending)
  const retired = notes.filter((note) => note.status === 'RETIRED')
  const kept = notes.filter((note) => !note.pending && note.status !== 'RETIRED')

  function row(note) {
    const isEditing = editing?.id === note.id
    return (
      <li key={note.id} className="flex flex-col gap-2 py-3">
        {isEditing ? (
          <form
            className="flex flex-col gap-2"
            onSubmit={(event) => {
              event.preventDefault()
              if (busy || toSave.check()) {
                return
              }
              act(() => editNote(note.id, editing.text))
            }}
          >
            <label htmlFor={`memory-edit-${note.id}`} className="text-subhead text-text-secondary">
              {MEMORY_EDIT_LABEL}
            </label>
            <textarea
              id={`memory-edit-${note.id}`}
              value={editing.text}
              maxLength={400}
              rows={2}
              onChange={(event) => setEditing({ id: note.id, text: event.target.value })}
              {...toSave.field(editField)}
              className={inputClass}
            />
            <MissingNote need={toSave} field={editField} />
            <div className="flex flex-wrap gap-2">
              <Button type="submit" busy={busy}>
                {MEMORY_SAVE}
              </Button>
              <button type="button" disabled={busy} onClick={() => setEditing(null)} className={secondaryButtonClass}>
                {MEMORY_CANCEL}
              </button>
            </div>
          </form>
        ) : (
          <div className="flex min-w-0 flex-col">
            <span className="break-words">{note.content}</span>
            <span className="text-subhead text-text-secondary">{sourceLabel(note)}</span>
          </div>
        )}
        {!isEditing && (
          <div className="flex flex-wrap gap-2">
            {note.pending && (
              <button type="button" disabled={busy} onClick={() => act(() => keepNote(note.id))} className={secondaryButtonClass}>
                {MEMORY_KEEP}
              </button>
            )}
            {note.status !== 'RETIRED' && (
              <button
                type="button"
                disabled={busy}
                aria-label={`${MEMORY_EDIT}: ${note.content}`}
                onClick={() => setEditing({ id: note.id, text: note.content })}
                className={secondaryButtonClass}
              >
                {MEMORY_EDIT}
              </button>
            )}
            <button
              type="button"
              disabled={busy}
              aria-label={`${MEMORY_DELETE}: ${note.content}`}
              onClick={() => remove(note)}
              className={destructiveButtonClass}
            >
              {MEMORY_DELETE}
            </button>
          </div>
        )}
      </li>
    )
  }

  return (
    <section
      id="memory"
      ref={section}
      aria-labelledby="memory-title"
      className="flex flex-col gap-4 rounded-card bg-grouped p-4 sm:p-6"
    >
      <h2 id="memory-title" tabIndex={-1} className="text-title-2">
        {MEMORY_TITLE}
      </h2>
      <p className="text-text-secondary">{MEMORY_INTRO}</p>
      {memory.state === 'loading' && (
        <Loading what={MEMORY_LOADING}>
          <SkeletonRows rows={3} />
        </Loading>
      )}
      {memory.state === 'failed' && (
        <LoadFailed what="What I remember about you" onRetry={retry}>
          {error}
        </LoadFailed>
      )}
      {memory.state === 'ready' && !memory.available && (
        <p>
          {MEMORY_UNAVAILABLE}
          {memory.notes.length > 0 && ` ${MEMORY_UNAVAILABLE_KEPT}`}
        </p>
      )}
      {memory.state === 'ready' && (
        <>
          {memory.available && (
            <Switch id="memory-switch" checked={memory.enabled} disabled={busy} onChange={toggle} className="font-semibold">
              {MEMORY_SWITCH}
            </Switch>
          )}
          {memory.available && confirming === 'off' && (
            <ConfirmSheet
              title={MEMORY_OFF_TITLE}
              confirm={MEMORY_OFF_CONFIRM}
              onConfirm={() => confirmed(() => setMemorySwitch(false))}
              onClose={() => setConfirming(null)}
              returnFocus={() => document.getElementById('memory-switch')}
            >
              <p>{MEMORY_OFF_WARNING}</p>
            </ConfirmSheet>
          )}
          {memory.available && notes.length === 0 && (
            <p className="text-text-secondary">{memory.enabled ? MEMORY_EMPTY : MEMORY_OFF_EMPTY}</p>
          )}
          {pending.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-title-3">{MEMORY_PENDING_HEADING}</h3>
              <p className="text-subhead text-text-secondary">{MEMORY_PENDING_INTRO}</p>
              <ul aria-label={MEMORY_PENDING_HEADING} className="flex flex-col divide-y divide-separator">
                {pending.map(row)}
              </ul>
            </div>
          )}
          {KINDS.map(([kind, heading]) => {
            const items = kept.filter((note) => note.kind === kind)
            return (
              items.length > 0 && (
                <div key={kind} className="flex flex-col gap-2">
                  <h3 className="text-title-3">{heading}</h3>
                  <ul aria-label={heading} className="flex flex-col divide-y divide-separator">
                    {items.map(row)}
                  </ul>
                </div>
              )
            )
          })}
          {retired.length > 0 && (
            <details className="flex flex-col gap-2">
              <summary className="cursor-pointer text-headline">{MEMORY_RETIRED_HEADING}</summary>
              <p className="text-subhead text-text-secondary">{MEMORY_RETIRED_INTRO}</p>
              <ul aria-label={MEMORY_RETIRED_HEADING} className="mt-2 flex flex-col divide-y divide-separator">
                {retired.map(row)}
              </ul>
            </details>
          )}
          {notes.length > 0 && (
            <div>
              <button type="button" disabled={busy} onClick={() => setConfirming('clear')} className={destructiveButtonClass}>
                {MEMORY_CLEAR}
              </button>
            </div>
          )}
          {confirming === 'clear' && (
            <ConfirmSheet
              title={MEMORY_CLEAR_TITLE}
              confirm={MEMORY_CLEAR_CONFIRM}
              onConfirm={() => confirmed(clearNotes)}
              onClose={() => setConfirming(null)}
              returnFocus={() => document.getElementById('memory-title')}
            >
              <p>{MEMORY_CLEAR_WARNING}</p>
            </ConfirmSheet>
          )}
        </>
      )}
      <div aria-live="polite">
        <ErrorMessage>{memory.state === 'failed' ? null : error}</ErrorMessage>
      </div>
      <UndoNotice undo={undo} />
    </section>
  )
}
