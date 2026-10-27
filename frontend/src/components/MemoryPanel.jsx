import { useCallback, useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router'

import { clearNotes, deleteNote, editNote, getMemory, keepNote, setMemorySwitch } from '../api.js'
import { describe } from '../errors.js'
import {
  KINDS,
  MEMORY_CANCEL,
  MEMORY_CLEAR,
  MEMORY_CLEAR_CONFIRM,
  MEMORY_CLEAR_WARNING,
  MEMORY_DELETE,
  MEMORY_EDIT,
  MEMORY_EDIT_LABEL,
  MEMORY_EMPTY,
  MEMORY_INTRO,
  MEMORY_KEEP,
  MEMORY_LOADING,
  MEMORY_OFF_CONFIRM,
  MEMORY_OFF_EMPTY,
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
import { ErrorMessage, destructiveButtonClass, secondaryButtonClass } from './ui.jsx'

/**
 * "What I remember about you" (v2 plan 6.9, item 3.5; Decision 93), on the Profile screen and linked from the chat as
 * /profile#memory. It lists the student's own items: suggestions waiting to be kept first, then the kept ones by kind, then those
 * no longer current. Each can be edited (a kept one then counts as the student's own words) and deleted; a suggestion can be
 * kept; everything can be deleted at once, and memory switched off, which deletes it. Each permanent step asks once more on the
 * panel itself, never in a browser dialog. With memory off on the server, the switch is hidden but what was kept before stays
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

  const pending = memory.notes.filter((note) => note.pending)
  const retired = memory.notes.filter((note) => note.status === 'RETIRED')
  const kept = memory.notes.filter((note) => !note.pending && note.status !== 'RETIRED')

  function row(note) {
    const isEditing = editing?.id === note.id
    return (
      <li key={note.id} className="flex flex-col gap-2 rounded-xl border border-border-tint bg-tint px-4 py-2">
        {isEditing ? (
          <form
            className="flex flex-col gap-2"
            onSubmit={(event) => {
              event.preventDefault()
              act(() => editNote(note.id, editing.text))
            }}
          >
            <label htmlFor={`memory-edit-${note.id}`} className="text-sm text-muted-ink">
              {MEMORY_EDIT_LABEL}
            </label>
            <textarea
              id={`memory-edit-${note.id}`}
              value={editing.text}
              maxLength={400}
              rows={2}
              onChange={(event) => setEditing({ id: note.id, text: event.target.value })}
              className="w-full rounded-lg border border-border-tint bg-surface px-3 py-2"
            />
            <div className="flex flex-wrap gap-2">
              <button type="submit" disabled={busy || editing.text.trim() === ''} className={secondaryButtonClass}>
                {MEMORY_SAVE}
              </button>
              <button type="button" disabled={busy} onClick={() => setEditing(null)} className={secondaryButtonClass}>
                {MEMORY_CANCEL}
              </button>
            </div>
          </form>
        ) : (
          <div className="flex min-w-0 flex-col">
            <span className="break-words">{note.content}</span>
            <span className="text-sm text-muted-ink">{sourceLabel(note)}</span>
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
              onClick={() => act(() => deleteNote(note.id))}
              className={secondaryButtonClass}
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
      className="flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-4 shadow-soft sm:p-6"
    >
      <h2 id="memory-title" className="text-xl">
        {MEMORY_TITLE}
      </h2>
      <p className="text-muted-ink">{MEMORY_INTRO}</p>
      {memory.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {MEMORY_LOADING}
        </p>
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
            <label htmlFor="memory-switch" className="flex items-start gap-2 font-semibold">
              <input
                id="memory-switch"
                type="checkbox"
                checked={memory.enabled}
                disabled={busy}
                onChange={(event) => toggle(event.target.checked)}
                className="mt-1 size-4 shrink-0 accent-primary"
              />
              {MEMORY_SWITCH}
            </label>
          )}
          {memory.available && confirming === 'off' && (
            <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted-bg px-4 py-2">
              <p className="grow">{MEMORY_OFF_WARNING}</p>
              <button type="button" disabled={busy} onClick={() => act(() => setMemorySwitch(false))} className={destructiveButtonClass}>
                {MEMORY_OFF_CONFIRM}
              </button>
              <button type="button" disabled={busy} onClick={() => setConfirming(null)} className={secondaryButtonClass}>
                {MEMORY_CANCEL}
              </button>
            </div>
          )}
          {memory.available && memory.notes.length === 0 && (
            <p className="text-muted-ink">{memory.enabled ? MEMORY_EMPTY : MEMORY_OFF_EMPTY}</p>
          )}
          {pending.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-lg">{MEMORY_PENDING_HEADING}</h3>
              <p className="text-sm text-muted-ink">{MEMORY_PENDING_INTRO}</p>
              <ul aria-label={MEMORY_PENDING_HEADING} className="flex flex-col gap-2">
                {pending.map(row)}
              </ul>
            </div>
          )}
          {KINDS.map(([kind, heading]) => {
            const items = kept.filter((note) => note.kind === kind)
            return (
              items.length > 0 && (
                <div key={kind} className="flex flex-col gap-2">
                  <h3 className="text-lg">{heading}</h3>
                  <ul aria-label={heading} className="flex flex-col gap-2">
                    {items.map(row)}
                  </ul>
                </div>
              )
            )
          })}
          {retired.length > 0 && (
            <details className="flex flex-col gap-2">
              <summary className="cursor-pointer text-lg">{MEMORY_RETIRED_HEADING}</summary>
              <p className="text-sm text-muted-ink">{MEMORY_RETIRED_INTRO}</p>
              <ul aria-label={MEMORY_RETIRED_HEADING} className="mt-2 flex flex-col gap-2">
                {retired.map(row)}
              </ul>
            </details>
          )}
          {memory.notes.length > 0 && confirming !== 'clear' && (
            <div>
              <button type="button" disabled={busy} onClick={() => setConfirming('clear')} className={destructiveButtonClass}>
                {MEMORY_CLEAR}
              </button>
            </div>
          )}
          {confirming === 'clear' && (
            <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted-bg px-4 py-2">
              <p className="grow">{MEMORY_CLEAR_WARNING}</p>
              <button type="button" disabled={busy} onClick={() => act(clearNotes)} className={destructiveButtonClass}>
                {MEMORY_CLEAR_CONFIRM}
              </button>
              <button type="button" disabled={busy} onClick={() => setConfirming(null)} className={secondaryButtonClass}>
                {MEMORY_CANCEL}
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
