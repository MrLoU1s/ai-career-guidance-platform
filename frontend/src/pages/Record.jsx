import { useEffect, useState } from 'react'
import { ChevronDown, ChevronRight, Plus, Quote } from 'lucide-react'
import { Link, useNavigate } from 'react-router'

import { deleteRecordEntry, getRecord, getStories, saveRecordEntry, splitCv, startConversation, updateRecordEntry } from '../api.js'
import { MAX_FILE_BYTES, TOO_LARGE } from '../coachingText.js'
import { PenIcon, TrashIcon } from '../components/AnimatedIcons.jsx'
import { Button, IconButton } from '../components/controls.jsx'
import { EMPTY_FORM, EntrySheet, firstError, formOf } from '../components/EntrySheet.jsx'
import { EntrySummary } from '../components/EntrySummary.jsx'
import { FileUpload } from '../components/FileUpload.jsx'
import { KIND_ICONS } from '../components/RecordSections.jsx'
import { LoadFailed, Loading, EmptyState, SkeletonRows } from '../components/states.jsx'
import { ErrorMessage, rowClass, secondaryButtonClass } from '../components/ui.jsx'
import { UndoNotice, useUndo } from '../components/UndoNotice.jsx'
import { describe } from '../errors.js'
import { readDraft } from '../drafts.js'
import * as T from '../recordText.js'
import { STORIES } from '../routes.js'

const panelClass = 'flex max-w-content flex-col gap-4 rounded-card bg-grouped p-6'
const KINDS = Object.keys(T.KIND_LABELS)

const entriesWord = (n) => `${n} ${n === 1 ? 'entry' : 'entries'}`
const datesOf = (entry) => [entry.start, entry.end].filter(Boolean).join(' – ')
/** The quiet line under an entry: who with, when, and how many points it holds. */
const quietOf = (entry) =>
  [entry.organisation, datesOf(entry), (entry.lines ?? []).length > 0 ? `${entry.lines.length} ${entry.lines.length === 1 ? 'point' : 'points'}` : null]
    .filter(Boolean)
    .join(' · ')

/**
 * Delete, inside the entry's sheet (Decision 131): the quiet clay button with the trash, which asks once more in the sheet itself, in the
 * same quiet pair as every confirmation, and then the entry goes at once and the notice offers five seconds to undo it.
 */
function DeleteEntry({ entry, onDelete }) {
  const [asking, setAsking] = useState(false)
  if (!asking) {
    return (
      <div className="border-t border-separator pt-3">
        <Button kind="destructive" onClick={() => setAsking(true)}>
          <TrashIcon aria-hidden="true" className="size-[1.25em]" />
          {T.DELETE}
        </Button>
      </div>
    )
  }
  return (
    <div role="group" aria-label={T.DELETE} className="flex flex-col gap-3 border-t border-separator pt-3">
      <p className="font-semibold">{T.deleteQuestion(entry.title)}</p>
      <div className="grid grid-cols-2 gap-2">
        <Button onClick={() => setAsking(false)}>{T.KEEP_IT}</Button>
        <Button kind="destructive-confirm" onClick={() => onDelete(entry)}>
          <TrashIcon aria-hidden="true" className="size-[1.25em]" />
          {T.DELETE}
        </Button>
      </div>
    </div>
  )
}

/** One section of the record: a row with its name and count, which opens in place to its entries and the one way to add to it. */
function Section({ kind, entries, open, onToggle, onEdit, onAdd }) {
  const Icon = KIND_ICONS[kind]
  const id = `record-${kind}`
  return (
    <li>
      <h3>
        <button
          type="button"
          aria-expanded={open}
          aria-controls={id}
          onClick={() => onToggle(kind)}
          className="flex min-h-14 w-full items-center gap-3 px-4 py-2 text-left transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
        >
          <span aria-hidden="true" className="inline-flex size-8 shrink-0 items-center justify-center rounded-control bg-fill text-action">
            <Icon strokeWidth={1.75} className="size-[1.125rem]" />
          </span>
          <span className="min-w-0 grow wrap-anywhere">{T.KIND_LABELS[kind]}</span>
          <span className="shrink-0 text-subhead tabular-nums text-text-secondary">{entriesWord(entries.length)}</span>
          <ChevronDown
            aria-hidden="true"
            strokeWidth={1.75}
            className={`size-5 shrink-0 text-text-secondary transition-transform duration-(--duration-fast) ease-standard ${open ? 'rotate-180' : ''}`}
          />
        </button>
      </h3>
      {open && (
        <div id={id} role="region" aria-label={T.KIND_LABELS[kind]} className="flex flex-col px-4 pb-2">
          {entries.length === 0 && <p className="py-2 text-subhead text-text-secondary">{T.emptyKind(kind)}</p>}
          {entries.length > 0 && (
            <ul className="flex flex-col divide-y divide-separator border-t border-separator">
              {entries.map((entry) => (
                <li key={entry.id} className="flex items-center gap-1 py-2">
                  <span className="flex min-w-0 grow flex-col">
                    <span className="font-semibold wrap-anywhere">{entry.title}</span>
                    {quietOf(entry) && <span className="text-subhead text-text-secondary wrap-anywhere">{quietOf(entry)}</span>}
                    {kind === 'project' && (
                      <span className="text-footnote text-text-secondary">{T.STATUS_LABELS[entry.status] ?? T.STATUS_LABELS.suggested}</span>
                    )}
                  </span>
                  <IconButton label={T.editEntry(entry.title)} icon={PenIcon} onClick={() => onEdit(entry)} />
                </li>
              ))}
            </ul>
          )}
          <button
            type="button"
            onClick={() => onAdd(kind)}
            className="flex min-h-11 w-full items-center gap-2 border-t border-separator font-semibold text-action active:bg-fill"
          >
            <Plus aria-hidden="true" strokeWidth={2.2} className="size-[1.125em]" />
            {T.ADD_LABELS[kind]}
          </button>
        </div>
      )}
    </li>
  )
}

// FR-13: the student's record, a page of You (Sprint 8E.4). One grouped list with a count for each section; a section opens in place, and
// Add and the pencil open one short sheet over the page. Filled from a CV they upload (divided, then kept entry by entry), a guided
// conversation, kept stories (on their own page), coaching's projects, or the sheet; nothing is saved without a press.
export function Record() {
  const navigate = useNavigate()
  const [record, setRecord] = useState({ state: 'loading', entries: [], error: null })
  const [waiting, setWaiting] = useState(null)
  // the sections that are open, by kind, and the sheet ({ entry } to edit, { kind } to add); a half-typed new entry from before a reload comes
  // back open (T-21)
  const [open, setOpen] = useState(() => new Set())
  const [sheet, setSheet] = useState(() => {
    const draft = readDraft('record.new')
    return draft ? { kind: KINDS.includes(draft.kind) ? draft.kind : 'project' } : null
  })
  const [proposed, setProposed] = useState({ state: 'idle', items: [], error: null })
  const [keptProposed, setKeptProposed] = useState({})
  const [failure, setFailure] = useState(null)
  // a deleted entry goes at once and can be brought back for five seconds (T-11)
  const undo = useUndo({ returnFocus: () => document.getElementById('entries') })

  async function load() {
    try {
      const loaded = await getRecord()
      setRecord({ state: 'ready', entries: loaded.entries, error: null })
    } catch (error) {
      setRecord((current) => ({ ...current, state: 'failed', error: describe(error) }))
    }
  }

  useEffect(() => {
    load()
    // how many stories wait, for the row at the foot; a convenience, so a failed read leaves the row without a count
    getStories()
      .then((shelf) => setWaiting(Array.isArray(shelf?.toFile) ? shelf.toFile.length : null))
      .catch(() => setWaiting(null))
  }, [])

  // "Try again" on a failed read of the record (T-32): back to loading, with the old reason gone
  function retry() {
    setRecord((current) => ({ ...current, state: 'loading', error: null }))
    return load()
  }

  function toggle(kind) {
    setOpen((current) => {
      const next = new Set(current)
      if (next.has(kind)) {
        next.delete(kind)
      } else {
        next.add(kind)
      }
      return next
    })
  }

  async function chooseCv(chosen) {
    if (chosen.size > MAX_FILE_BYTES) {
      setProposed({ state: 'failed', items: [], error: TOO_LARGE })
      return
    }
    setProposed({ state: 'loading', items: [], error: null })
    setKeptProposed({})
    try {
      const result = await splitCv(chosen)
      setProposed({ state: 'ready', items: result.entries, error: null })
    } catch (error) {
      setProposed({ state: 'failed', items: [], error: describe(error) })
    }
  }

  async function keepProposed(index) {
    setFailure(null)
    try {
      await saveRecordEntry(proposed.items[index], 'cv')
      setKeptProposed((current) => ({ ...current, [index]: 'kept' }))
      await load()
    } catch (error) {
      setFailure(firstError(error))
    }
  }

  // "Keep all" (T-09): every proposed entry not yet decided is kept, one after another through the same route as each single Keep, so
  // the limits and messages are the same; the first refusal stops it and is said, and what was kept stays kept.
  async function keepAll() {
    setFailure(null)
    for (let index = 0; index < proposed.items.length; index += 1) {
      if (keptProposed[index]) {
        continue
      }
      try {
        await saveRecordEntry(proposed.items[index], 'cv')
        setKeptProposed((current) => ({ ...current, [index]: 'kept' }))
      } catch (error) {
        setFailure(firstError(error))
        break
      }
    }
    await load()
  }

  async function talk() {
    setFailure(null)
    try {
      const created = await startConversation({ flow: 'record' })
      navigate(`/assistant/${created.conversationId}`)
    } catch (error) {
      setFailure(describe(error))
    }
  }

  function remove(entry) {
    setFailure(null)
    undo.remove({
      key: entry.id,
      words: T.ENTRY_DELETED,
      commit: () => deleteRecordEntry(entry.id),
      onFailed: (error) => setFailure(describe(error)),
    })
  }

  const shown = record.entries.filter((entry) => !undo.hides(entry.id))
  const byKind = KINDS.map((kind) => [kind, shown.filter((entry) => entry.kind === kind)])

  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="sr-only">{T.RECORD_HEADING}</h1>
        <p className="text-text-secondary">{T.RECORD_INTRO}</p>
      </div>
      <ErrorMessage>{failure}</ErrorMessage>

      <section aria-labelledby="entries" className="flex max-w-content flex-col gap-3">
        <h2 id="entries" tabIndex={-1} className="px-1 text-subhead font-semibold text-text-secondary">
          {T.RECORD_ENTRIES_HEADING}
        </h2>
        {record.state === 'loading' && (
          <Loading what={T.LOADING_RECORD}>
            <SkeletonRows rows={3} />
          </Loading>
        )}
        {record.state === 'failed' && (
          <LoadFailed what="Your record" onRetry={retry}>
            {record.error}
          </LoadFailed>
        )}
        {/* an empty record ends in the buttons its words name (T-15) */}
        {record.state === 'ready' && shown.length === 0 && (
          <EmptyState
            action={
              <div className="flex flex-wrap gap-3">
                <Button
                  onClick={() => {
                    const field = document.getElementById('from-cv-file')
                    field?.scrollIntoView?.({ block: 'center' })
                    field?.focus()
                  }}
                >
                  {T.EMPTY_START_FROM_CV}
                </Button>
                <Button onClick={talk}>{T.CONVERSATION_BUTTON}</Button>
              </div>
            }
          >
            {T.EMPTY_RECORD}
          </EmptyState>
        )}
        {record.state === 'ready' && (
          <ul className="flex flex-col divide-y divide-separator overflow-hidden rounded-card bg-grouped">
            {byKind.map(([kind, entries]) => (
              <Section
                key={kind}
                kind={kind}
                entries={entries}
                open={open.has(kind)}
                onToggle={toggle}
                onEdit={(entry) => setSheet({ entry })}
                onAdd={(next) => setSheet({ kind: next })}
              />
            ))}
          </ul>
        )}
      </section>

      {/* Stories are on a page of their own; this row is all the record keeps of them (Sprint 8E.4) */}
      <Link
        to={STORIES}
        className="flex min-h-14 max-w-content items-center gap-3 rounded-card bg-grouped px-4 py-2 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
      >
        <span aria-hidden="true" className="inline-flex size-8 shrink-0 items-center justify-center rounded-control bg-fill text-action">
          <Quote strokeWidth={1.75} className="size-[1.125rem]" />
        </span>
        <span className="flex min-w-0 grow flex-col">
          <span>{T.STORIES_ROW}</span>
          {waiting !== null && <span className="text-subhead text-text-secondary">{T.storiesWaiting(waiting)}</span>}
        </span>
        <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
      </Link>

      <section className={panelClass} aria-labelledby="from-cv">
        <h2 id="from-cv" className="text-title-2">
          {T.FROM_CV_HEADING}
        </h2>
        <p>{T.FROM_CV_HELP}</p>
        <FileUpload
          id="from-cv-file"
          accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
          onChange={chooseCv}
          busy={proposed.state === 'loading'}
          busyLabel={T.SPLITTING}
          chooseLabel={T.FROM_CV_BUTTON}
        />
        <ErrorMessage>{proposed.error}</ErrorMessage>
        {proposed.state === 'ready' && (
          <div className="flex flex-col gap-3">
            <h3 className="text-title-3">{T.PROPOSED_HEADING}</h3>
            <p className="text-subhead">{T.PROPOSED_HELP}</p>
            {proposed.items.filter((_, index) => !keptProposed[index]).length > 1 && (
              <div>
                <Button kind="primary" onClick={keepAll}>
                  {T.KEEP_ALL}
                </Button>
              </div>
            )}
            {proposed.items.map((item, index) => (
              <div key={index} className={rowClass}>
                <p className="text-subhead">{T.KIND_OPTIONS[item.kind]}</p>
                <EntrySummary entry={item} />
                {keptProposed[index] === 'kept' ? (
                  <p>{T.KEPT}</p>
                ) : keptProposed[index] === 'skipped' ? null : (
                  <div className="flex flex-wrap gap-2">
                    {/* busy from the press until the reply, so a double tap keeps the entry once (T-25, IX-05) */}
                    <Button onClick={() => keepProposed(index)}>{T.KEEP}</Button>
                    <button
                      type="button"
                      className={secondaryButtonClass}
                      onClick={() => setKeptProposed((current) => ({ ...current, [index]: 'skipped' }))}
                    >
                      {T.SKIP}
                    </button>
                  </div>
                )}
              </div>
            ))}
          </div>
        )}
      </section>

      <section className={panelClass} aria-labelledby="talk">
        <h2 id="talk" className="text-title-2">
          {T.CONVERSATION_HEADING}
        </h2>
        <p>{T.CONVERSATION_HELP}</p>
        <button type="button" className={`${secondaryButtonClass} self-start`} onClick={talk}>
          {T.CONVERSATION_BUTTON}
        </button>
      </section>

      {sheet?.entry && (
        <EntrySheet
          title={T.FORM_EDIT_HEADING}
          kinds={[sheet.entry.kind]}
          draftKey={`record.edit.${sheet.entry.id}`}
          initial={formOf(sheet.entry)}
          onClose={() => setSheet(null)}
          onSave={async (body) => {
            await updateRecordEntry(sheet.entry.id, body)
            setSheet(null)
            await load()
          }}
        >
          <DeleteEntry
            entry={sheet.entry}
            onDelete={(entry) => {
              setSheet(null)
              remove(entry)
            }}
          />
        </EntrySheet>
      )}
      {sheet && !sheet.entry && (
        <EntrySheet
          title={T.FORM_ADD_HEADING}
          kinds={[sheet.kind]}
          draftKey="record.new"
          initial={{ ...EMPTY_FORM, kind: sheet.kind }}
          onClose={() => setSheet(null)}
          onSave={async (body) => {
            await saveRecordEntry(body, 'form')
            setOpen((current) => new Set(current).add(body.kind))
            setSheet(null)
            await load()
          }}
        />
      )}
      <UndoNotice undo={undo} />
    </div>
  )
}
