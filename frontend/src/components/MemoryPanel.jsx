import { useCallback, useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router'

import { clearNotes, deleteNote, getMemory, keepNote, setMemorySwitch } from '../api.js'
import { describe } from '../errors.js'
import {
  MEMORY_CANCEL,
  MEMORY_CLEAR,
  MEMORY_CLEAR_CONFIRM,
  MEMORY_CLEAR_WARNING,
  MEMORY_DELETE,
  MEMORY_EMPTY,
  MEMORY_INTRO,
  MEMORY_KEEP,
  MEMORY_LOADING,
  MEMORY_OFF_CONFIRM,
  MEMORY_OFF_EMPTY,
  MEMORY_OFF_WARNING,
  MEMORY_SWITCH,
  MEMORY_TITLE,
  MEMORY_UNAVAILABLE,
  MEMORY_UNAVAILABLE_KEPT,
  kindLabel,
} from '../memoryText.js'
import { ErrorMessage, destructiveButtonClass, secondaryButtonClass } from './ui.jsx'

/**
 * "What I remember about you" (item M3; Decision 80), on the Profile screen and linked from the chat as /profile#memory. It
 * lists the student's own notes, deletes one, keeps a pending suggestion, deletes them all, and switches memory off, which
 * deletes them. Each permanent step asks once more on the panel itself, never in a browser dialog. With memory off on the
 * server, the switch is hidden but the notes kept before stay listed and deletable, as the consent statement promises (S1).
 */
export function MemoryPanel() {
  const location = useLocation()
  const section = useRef(null)
  const [memory, setMemory] = useState({ state: 'loading', available: true, enabled: false, notes: [] })
  const [confirming, setConfirming] = useState(null)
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

  return (
    <section
      id="memory"
      ref={section}
      aria-labelledby="memory-title"
      className="flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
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
          {memory.notes.length > 0 && (
            <ul aria-label={MEMORY_TITLE} className="flex flex-col gap-2">
              {memory.notes.map((note) => (
                <li
                  key={note.id}
                  className="flex flex-wrap items-center gap-4 rounded-xl border border-border-tint bg-tint px-4 py-2"
                >
                  <div className="flex min-w-0 grow flex-col">
                    <span className="break-words">{note.content}</span>
                    <span className="text-sm text-muted-ink">{kindLabel(note)}</span>
                  </div>
                  {note.pending && (
                    <button type="button" disabled={busy} onClick={() => act(() => keepNote(note.id))} className={secondaryButtonClass}>
                      {MEMORY_KEEP}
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
                </li>
              ))}
            </ul>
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
