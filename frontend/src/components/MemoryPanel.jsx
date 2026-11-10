import { useCallback, useEffect, useState } from 'react'
import { Archive, Check, Download, Ellipsis, PowerOff, X } from 'lucide-react'

import { clearNotes, deleteNote, editNote, getMemory, keepNote, retireNote, setMemorySwitch } from '../api.js'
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
  MEMORY_DOWNLOAD,
  MEMORY_EDIT,
  MEMORY_EDIT_LABEL,
  MEMORY_EMPTY,
  MEMORY_INTRO,
  MEMORY_KEEP,
  MEMORY_LOADING,
  MEMORY_NEEDS_TEXT,
  MEMORY_NO_LONGER_CURRENT,
  MEMORY_NO_LONGER_CURRENT_NOTE,
  MEMORY_OFF_CONFIRM,
  MEMORY_OFF_EMPTY,
  MEMORY_OFF_TITLE,
  MEMORY_OFF_WARNING,
  MEMORY_PENDING_HEADING,
  MEMORY_PENDING_INTRO,
  MEMORY_DISMISS,
  MEMORY_RETIRED_INTRO,
  MEMORY_SAVE,
  MEMORY_SWITCH,
  MEMORY_TITLE,
  MEMORY_UNAVAILABLE,
  MEMORY_UNAVAILABLE_KEPT,
  sourceLabel,
} from '../memoryText.js'
import { ErrorMessage, inputClass, secondaryButtonClass } from './ui.jsx'
import { TrashIcon } from './AnimatedIcons.jsx'
import { Button, IconButton, Switch } from './controls.jsx'
import { Row, RowGroup } from './ListRows.jsx'
import { MissingNote, useMissing } from './missing.jsx'
import { SegmentedControl } from './SegmentedControl.jsx'
import { ConfirmSheet, Sheet } from './Sheet.jsx'
import { LoadFailed, Loading, SkeletonRows } from './states.jsx'
import { UndoNotice, useUndo } from './UndoNotice.jsx'

/** The file the student can keep: what is remembered, in their own device's download, made here from what is already on the screen. */
function download(notes) {
  const body = JSON.stringify(
    {
      about: 'What TunzaCV remembers about you',
      items: notes.map((note) => ({ kind: note.kind, words: note.content, status: note.status, source: note.source })),
    },
    null,
    2,
  )
  if (typeof URL.createObjectURL !== 'function') {
    return
  }
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([body], { type: 'application/json' }))
  link.download = 'what-tunzacv-remembers.json'
  link.click()
  URL.revokeObjectURL(link.href)
}

/**
 * "What I remember about you" (the redesign, phase 4; v2 plan 6.9, Decision 93), the screen at Settings > Memory and linked from the You
 * hub and the chat. The master switch first; suggestions next, since they wait for a decision (a tick to keep, a cross to dismiss); then the
 * kept items and those no longer current as two views, a row of category chips with their counts, and the items grouped by category, each
 * with a sheet for Edit, No longer current and Delete. Download and Delete everything stand apart at the foot. One item deleted goes at once
 * with five seconds to undo it; deleting everything and switching off ask first in a sheet, never in a browser dialog (T-11). With memory off
 * on the server, the switch is hidden but what was kept before stays listed and deletable, as the consent statement promises.
 */
export function MemoryPanel() {
  const [memory, setMemory] = useState({ state: 'loading', available: true, enabled: false, notes: [] })
  const [confirming, setConfirming] = useState(null)
  const [item, setItem] = useState(null)
  const [editing, setEditing] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const [view, setView] = useState('kept')
  const [kind, setKind] = useState('ALL')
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

  async function act(step) {
    setBusy(true)
    setError(null)
    try {
      await step()
      setConfirming(null)
      setEditing(null)
      setItem(null)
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
    setItem(null)
    setEditing(null)
    undo.remove({ key: note.id, words: MEMORY_DELETED, commit: () => deleteNote(note.id), onFailed: (failure) => setError(describe(failure)) })
  }

  const notes = memory.notes.filter((note) => !undo.hides(note.id))
  const pending = notes.filter((note) => note.pending)
  const retired = notes.filter((note) => note.status === 'RETIRED')
  const kept = notes.filter((note) => !note.pending && note.status !== 'RETIRED')
  const listed = view === 'kept' ? kept : retired
  const counts = {}
  listed.forEach((note) => {
    counts[note.kind] = (counts[note.kind] ?? 0) + 1
  })
  // a category that has emptied (its last item deleted, or the view changed) is no longer a filter to stay on
  const chosen = kind === 'ALL' || counts[kind] ? kind : 'ALL'
  const shown = listed.filter((note) => chosen === 'ALL' || note.kind === chosen)

  function openItem(note) {
    setEditing(null)
    setItem(note)
  }

  return (
    <section id="memory" aria-labelledby="memory-title" className="flex flex-col gap-4">
      <h2 id="memory-title" tabIndex={-1} className="sr-only">
        {MEMORY_TITLE}
      </h2>
      <p className="text-subhead text-text-secondary">{MEMORY_INTRO}</p>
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
            <div className="rounded-card bg-grouped px-4">
              <Switch id="memory-switch" checked={memory.enabled} disabled={busy} onChange={toggle} className="min-h-14 w-full font-semibold">
                {MEMORY_SWITCH}
              </Switch>
            </div>
          )}
          {memory.available && confirming === 'off' && (
            <ConfirmSheet
              title={MEMORY_OFF_TITLE}
              confirm={MEMORY_OFF_CONFIRM}
              icon={PowerOff}
              keep="Keep it on"
              onConfirm={() => confirmed(() => setMemorySwitch(false))}
              onClose={() => setConfirming(null)}
              returnFocus={() => document.getElementById('memory-switch')}
            >
              <p>{MEMORY_OFF_WARNING}</p>
            </ConfirmSheet>
          )}
          {memory.available && notes.length === 0 && <p className="text-text-secondary">{memory.enabled ? MEMORY_EMPTY : MEMORY_OFF_EMPTY}</p>}

          {pending.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="px-1 text-subhead font-semibold text-text-secondary">
                {MEMORY_PENDING_HEADING} · {pending.length}
              </h3>
              <ul aria-label={MEMORY_PENDING_HEADING} className="flex flex-col rounded-card bg-grouped px-4 [&>li+li]:border-t [&>li+li]:border-separator">
                {pending.map((note) => (
                  <li key={note.id} className="flex items-center gap-1 py-2">
                    <button type="button" onClick={() => openItem(note)} className="flex min-h-11 min-w-0 grow flex-col text-left">
                      <span className="break-words">{note.content}</span>
                      <span className="text-subhead text-text-secondary">{sourceLabel(note)}</span>
                    </button>
                    <IconButton label={`${MEMORY_KEEP}: ${note.content}`} icon={Check} selected disabled={busy} onClick={() => act(() => keepNote(note.id))} />
                    <IconButton label={`${MEMORY_DISMISS}: ${note.content}`} icon={X} disabled={busy} onClick={() => remove(note)} />
                  </li>
                ))}
              </ul>
              <p className="px-1 text-footnote text-text-secondary">{MEMORY_PENDING_INTRO}</p>
            </div>
          )}

          {(kept.length > 0 || retired.length > 0) && (
            <>
              <SegmentedControl
                label="Which items"
                value={view}
                onChange={(next) => {
                  setView(next)
                  setKind('ALL')
                }}
                options={[
                  { value: 'kept', label: `Kept · ${kept.length}` },
                  { value: 'retired', label: `${MEMORY_NO_LONGER_CURRENT} · ${retired.length}` },
                ]}
              />
              {view === 'retired' && <p className="px-1 text-footnote text-text-secondary">{MEMORY_RETIRED_INTRO}</p>}
              <div role="group" aria-label="Category" className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-1 [scrollbar-width:none]">
                {['ALL', ...KINDS.map(([key]) => key).filter((key) => counts[key])].map((key) => (
                  <button
                    key={key}
                    type="button"
                    aria-pressed={chosen === key}
                    onClick={() => setKind(key)}
                    className={`inline-flex min-h-11 shrink-0 items-center gap-1 rounded-full px-4 text-subhead transition-colors duration-(--duration-fast) ease-standard ${
                      chosen === key ? 'bg-action text-on-action' : 'bg-grouped text-text'
                    }`}
                  >
                    {key === 'ALL' ? 'All' : KINDS.find(([k]) => k === key)[1]}
                    {key !== 'ALL' && <span className="text-subhead">{counts[key]}</span>}
                  </button>
                ))}
              </div>
              {shown.length === 0 && <p className="text-center text-text-secondary">Nothing here yet.</p>}
              {KINDS.map(([key, heading]) => {
                const items = shown.filter((note) => note.kind === key)
                return (
                  items.length > 0 && (
                    <div key={key} className="flex flex-col gap-2">
                      <h3 className="px-1 text-subhead font-semibold text-text-secondary">{heading}</h3>
                      <ul aria-label={heading} className="flex flex-col rounded-card bg-grouped px-4 [&>li+li]:border-t [&>li+li]:border-separator">
                        {items.map((note) => (
                          <li key={note.id} className="flex items-center gap-1 py-2">
                            <div className="flex min-w-0 grow flex-col">
                              <span className="break-words">{note.content}</span>
                              <span className="text-subhead text-text-secondary">{sourceLabel(note)}</span>
                            </div>
                            <IconButton label={`More: ${note.content}`} icon={Ellipsis} disabled={busy} onClick={() => openItem(note)} />
                          </li>
                        ))}
                      </ul>
                    </div>
                  )
                )
              })}
            </>
          )}

          {notes.length > 0 && (
            <RowGroup>
              <Row icon={Download} title={MEMORY_DOWNLOAD} chevron={false} onClick={() => download(notes)} />
              <Row icon={TrashIcon} tone="clay" title={MEMORY_CLEAR} chevron={false} onClick={() => setConfirming('clear')} />
            </RowGroup>
          )}
          {confirming === 'clear' && (
            <ConfirmSheet
              title={MEMORY_CLEAR_TITLE}
              confirm={MEMORY_CLEAR_CONFIRM}
              keep="Keep them"
              onConfirm={() => confirmed(clearNotes)}
              onClose={() => setConfirming(null)}
              returnFocus={() => document.getElementById('memory-title')}
            >
              <p>{MEMORY_CLEAR_WARNING}</p>
            </ConfirmSheet>
          )}
        </>
      )}

      {item !== null && (
        <Sheet title={KINDS.find(([key]) => key === item.kind)?.[1] ?? 'Item'} onClose={() => (busy ? undefined : (setItem(null), setEditing(null)))} tall={editing !== null}>
          {editing === null ? (
            <div className="flex flex-col gap-3">
              <p className="break-words text-text-secondary">{item.content}</p>
              <ul className="flex flex-col">
                {item.status !== 'RETIRED' && (
                  <li>
                    <button
                      type="button"
                      onClick={() => setEditing({ id: item.id, text: item.content })}
                      className="flex min-h-14 w-full items-center gap-3 text-left active:bg-fill"
                    >
                      <span aria-hidden="true" className="inline-flex size-8 items-center justify-center rounded-control bg-fill text-action">
                        <PenGlyph />
                      </span>
                      {MEMORY_EDIT}
                    </button>
                  </li>
                )}
                {item.status === 'KEPT' && !item.pending && (
                  <li>
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => act(() => retireNote(item.id))}
                      className="flex min-h-14 w-full items-center gap-3 text-left active:bg-fill"
                    >
                      <span aria-hidden="true" className="inline-flex size-8 items-center justify-center rounded-control bg-fill text-action">
                        <Archive strokeWidth={1.75} className="size-[1.125rem]" />
                      </span>
                      <span className="flex flex-col">
                        {MEMORY_NO_LONGER_CURRENT}
                        <span className="text-subhead text-text-secondary">{MEMORY_NO_LONGER_CURRENT_NOTE}</span>
                      </span>
                    </button>
                  </li>
                )}
                <li>
                  <button type="button" disabled={busy} onClick={() => remove(item)} className="flex min-h-14 w-full items-center gap-3 text-left active:bg-fill">
                    <span aria-hidden="true" className="inline-flex size-8 items-center justify-center rounded-control bg-clay-tint text-clay">
                      <TrashIcon strokeWidth={1.75} className="size-[1.125rem]" />
                    </span>
                    <span className="text-clay">{MEMORY_DELETE}</span>
                  </button>
                </li>
              </ul>
              <ErrorMessage>{error}</ErrorMessage>
            </div>
          ) : (
            <form
              className="flex flex-col gap-2"
              onSubmit={(event) => {
                event.preventDefault()
                if (busy || toSave.check()) {
                  return
                }
                act(() => editNote(item.id, editing.text))
              }}
            >
              <label htmlFor={`memory-edit-${item.id}`} className="text-subhead text-text-secondary">
                {MEMORY_EDIT_LABEL}
              </label>
              <textarea
                id={`memory-edit-${item.id}`}
                value={editing.text}
                maxLength={400}
                rows={3}
                autoFocus
                onChange={(event) => setEditing({ id: item.id, text: event.target.value })}
                {...toSave.field(editField)}
                className={inputClass}
              />
              <MissingNote need={toSave} field={editField} />
              <ErrorMessage>{error}</ErrorMessage>
              <div className="flex flex-wrap gap-2">
                <Button type="submit" busy={busy}>
                  {MEMORY_SAVE}
                </Button>
                <button type="button" disabled={busy} onClick={() => setEditing(null)} className={secondaryButtonClass}>
                  {MEMORY_CANCEL}
                </button>
              </div>
            </form>
          )}
        </Sheet>
      )}
      <div aria-live="polite">
        <ErrorMessage>{memory.state === 'failed' || item !== null ? null : error}</ErrorMessage>
      </div>
      <UndoNotice undo={undo} />
    </section>
  )
}

function PenGlyph() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true" className="size-[1.125rem]" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round">
      <path d="M4 20h4L19 9l-4-4L4 16v4zM13 7l4 4" />
    </svg>
  )
}
