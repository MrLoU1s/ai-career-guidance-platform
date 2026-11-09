import { useEffect, useId, useState } from 'react'
import { Plus } from 'lucide-react'
import { useLocation, useNavigate } from 'react-router'

import { EmptyState, LoadFailed, Loading, SkeletonRows } from '../components/states.jsx'
import { SectionSwitch } from '../components/SectionSwitch.jsx'
import { CV_SECTIONS, RECORD } from '../routes.js'

import {
  createCvVersion,
  deleteRecordEntry,
  getRecord,
  listCvVersions,
  listJobDescriptions,
  saveRecordEntry,
  splitCv,
  startConversation,
  updateRecordEntry,
} from '../api.js'
import { MAX_FILE_BYTES, TOO_LARGE } from '../coachingText.js'
import { jobLabel } from '../jobLabel.js'
import { ErrorMessage, PrimaryButton, TextLink, inputClass, rowClass, secondaryButtonClass } from '../components/ui.jsx'
import { TrashIcon } from '../components/AnimatedIcons.jsx'
import { Button, Select } from '../components/controls.jsx'
import { EntrySummary } from '../components/EntrySummary.jsx'
import { FileUpload } from '../components/FileUpload.jsx'
import { RecordPanel, RecordTiles } from '../components/RecordSections.jsx'
import { Sheet } from '../components/Sheet.jsx'
import { UndoNotice, useUndo } from '../components/UndoNotice.jsx'
import { describe } from '../errors.js'
import { readDraft, useDraft } from '../drafts.js'
import * as T from '../recordText.js'

const panelClass = 'flex max-w-content flex-col gap-4 rounded-card bg-grouped p-6'
const EMPTY_FORM = {
  kind: 'project',
  title: '',
  organisation: '',
  start: '',
  end: '',
  lines: '',
  link: '',
  status: 'suggested',
}

function formOf(entry) {
  return {
    kind: entry.kind,
    title: entry.title ?? '',
    organisation: entry.organisation ?? '',
    start: entry.start ?? '',
    end: entry.end ?? '',
    lines: (entry.lines ?? []).join('\n'),
    link: entry.link ?? '',
    status: entry.status ?? 'suggested',
  }
}

function bodyOf(form) {
  return {
    kind: form.kind,
    title: form.title,
    organisation: form.organisation,
    start: form.start,
    end: form.end,
    lines: T.linesOf(form.lines),
    link: form.link,
    status: form.kind === 'project' ? form.status : null,
  }
}

function firstError(error) {
  return describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null
}

/** A labelled field whose help is its description, so the label alone is its name. */
function Field({ id, label, help, children }) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id}>{label}</label>
      {children({ id, 'aria-describedby': help ? `${id}-help` : undefined })}
      {help && (
        <span id={`${id}-help`} className="text-subhead">
          {help}
        </span>
      )}
    </div>
  )
}

/** The form for one entry: add or edit, inside the entry's sheet. Saving is the student's press; nothing is kept before it. */
function EntryForm({ initial, heading, onSave, onCancel, draftKey = null }) {
  const base = useId()
  // what is typed is kept on the device until the entry is saved (T-21); nothing is sent before the student's press
  const [form, setForm, clearForm] = useDraft(draftKey, { initial })
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState(null)
  const set = (field) => (event) => setForm((current) => ({ ...current, [field]: event.target.value }))
  const skill = form.kind === 'skill'

  async function save(event) {
    event.preventDefault()
    setSaving(true)
    setError(null)
    try {
      await onSave(bodyOf(form))
      clearForm()
    } catch (failure) {
      setError(firstError(failure))
    } finally {
      setSaving(false)
    }
  }

  return (
    <form onSubmit={save} className="flex flex-col gap-3" aria-label={heading}>
      <Field id={`${base}-kind`} label={T.FIELD_KIND}>
        {(props) => (
          <Select {...props} value={form.kind} onChange={set('kind')}>
            {Object.entries(T.KIND_OPTIONS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
        )}
      </Field>
      <Field id={`${base}-title`} label={T.FIELD_TITLE} help={T.FIELD_TITLE_HELP}>
        {(props) => (
          <input {...props} className={inputClass} value={form.title} onChange={set('title')} maxLength={150} required />
        )}
      </Field>
      {!skill && (
        <>
          <Field id={`${base}-organisation`} label={T.FIELD_ORGANISATION} help={T.FIELD_ORGANISATION_HELP}>
            {(props) => (
              <input {...props} className={inputClass} value={form.organisation} onChange={set('organisation')} maxLength={150} />
            )}
          </Field>
          <div className="flex flex-wrap gap-3">
            <Field id={`${base}-start`} label={T.FIELD_START} help={T.FIELD_DATES_HELP}>
              {(props) => <input {...props} className={inputClass} value={form.start} onChange={set('start')} maxLength={30} />}
            </Field>
            <Field id={`${base}-end`} label={T.FIELD_END}>
              {(props) => <input {...props} className={inputClass} value={form.end} onChange={set('end')} maxLength={30} />}
            </Field>
          </div>
          <Field id={`${base}-lines`} label={T.FIELD_LINES} help={T.FIELD_LINES_HELP}>
            {(props) => <textarea {...props} className={inputClass} rows={4} value={form.lines} onChange={set('lines')} />}
          </Field>
        </>
      )}
      {['project', 'activity', 'certification'].includes(form.kind) && (
        <Field id={`${base}-link`} label={T.FIELD_LINK} help={T.FIELD_LINK_HELP}>
          {(props) => <input {...props} className={inputClass} value={form.link} onChange={set('link')} maxLength={300} />}
        </Field>
      )}
      {form.kind === 'project' && (
        <Field id={`${base}-status`} label={T.FIELD_STATUS}>
          {(props) => (
            <Select {...props} value={form.status} onChange={set('status')}>
              {Object.entries(T.STATUS_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </Select>
          )}
        </Field>
      )}
      <div className="flex flex-wrap gap-2">
        <PrimaryButton type="submit" busy={saving}>
          {saving ? T.SAVING : T.SAVE}
        </PrimaryButton>
        {onCancel && (
          <button
            type="button"
            className={secondaryButtonClass}
            onClick={() => {
              // Cancel is the student's word to let it go; closing the sheet any other way keeps what was typed (T-21)
              clearForm()
              onCancel()
            }}
          >
            {T.CANCEL}
          </button>
        )}
      </div>
      <ErrorMessage>{error}</ErrorMessage>
    </form>
  )
}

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

// FR-13: the student's record and their CV versions. Filled from a CV they upload (divided, then kept entry by entry), a guided
// conversation, kept stories, coaching's projects, or the form; nothing is saved without a press.
export function Record() {
  const navigate = useNavigate()
  const location = useLocation()
  const [record, setRecord] = useState({
    state: 'loading',
    entries: [],
    stories: [],
    error: null,
  })
  const [versions, setVersions] = useState([])
  const [jobs, setJobs] = useState([])
  // the kind open under the tiles (undefined: the first that has entries; null: none), and the entry's sheet ({ entry } to edit, { kind } to add)
  const [active, setActive] = useState(undefined)
  // a half-typed new entry from before a reload comes back open, as the form always did (T-21)
  const [sheet, setSheet] = useState(() => (readDraft('record.new') ? { kind: null } : null))
  // a kept story opened from Profile arrives in the add form, as one pressed here does (T-04)
  const [prefill, setPrefill] = useState(() => (location.state?.story ? { ...location.state.story, source: 'story' } : null))
  const [proposed, setProposed] = useState({
    state: 'idle',
    items: [],
    error: null,
  })
  const [keptProposed, setKeptProposed] = useState({})
  const [failure, setFailure] = useState(null)
  const [versionName, setVersionName] = useState('')
  const [versionJob, setVersionJob] = useState('')
  // a deleted entry goes at once and can be brought back for five seconds (T-11)
  const undo = useUndo({ returnFocus: () => document.getElementById('entries') })

  async function load() {
    try {
      const loaded = await getRecord()
      setRecord({
        state: 'ready',
        entries: loaded.entries,
        stories: loaded.stories,
        error: null,
      })
    } catch (error) {
      setRecord((current) => ({
        ...current,
        state: 'failed',
        error: describe(error),
      }))
    }
  }

  useEffect(() => {
    load()
    listCvVersions()
      .then(setVersions)
      .catch(() => setVersions([]))
    listJobDescriptions()
      .then(setJobs)
      .catch(() => setJobs([]))
  }, [])

  // "Try again" on a failed read of the record (T-32): back to loading, with the old reason gone
  function retry() {
    setRecord((current) => ({ ...current, state: 'loading', error: null }))
    return load()
  }

  async function add(body) {
    await saveRecordEntry(body, prefill?.source ?? 'form')
    setPrefill(null)
    await load()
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

  async function makeVersion(event) {
    event.preventDefault()
    setFailure(null)
    try {
      const made = await createCvVersion({
        name: versionName,
        jobDescriptionId: versionJob ? Number(versionJob) : null,
        profile: null,
        entries: record.entries.map((entry) => entry.id),
        wording: {},
      })
      navigate(`/cv/versions/${made.id}`)
    } catch (error) {
      setFailure(firstError(error))
    }
  }

  const shown = record.entries.filter((entry) => !undo.hides(entry.id))
  const byKind = Object.keys(T.KIND_LABELS).map((kind) => [kind, shown.filter((entry) => entry.kind === kind)])
  const activeKind = active === undefined ? (byKind.find(([, entries]) => entries.length > 0)?.[0] ?? null) : active
  // a story from Profile, or pressed here, opens the add sheet already filled in (T-04)
  const sheetNow = sheet ?? (prefill ? { kind: null } : null)

  function closeSheet() {
    setSheet(null)
    setPrefill(null)
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="text-title-1">{T.RECORD_HEADING}</h1>
        <p className="text-text-secondary">{T.RECORD_INTRO}</p>
        <SectionSwitch label="CV sections" items={CV_SECTIONS} current={RECORD} />
      </div>
      <ErrorMessage>{failure}</ErrorMessage>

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
                      onClick={() =>
                        setKeptProposed((current) => ({
                          ...current,
                          [index]: 'skipped',
                        }))
                      }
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

      <section aria-labelledby="entries" className="flex max-w-content flex-col gap-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 id="entries" tabIndex={-1} className="text-title-2">
            {T.RECORD_ENTRIES_HEADING}
          </h2>
          {record.state === 'ready' && (
            <Button onClick={() => setSheet({ kind: activeKind })}>
              <Plus aria-hidden="true" strokeWidth={2.2} className="size-[1.125em]" />
              {T.ADD_ENTRY}
            </Button>
          )}
        </div>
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
        {record.state === 'ready' && shown.length > 0 && (
          <>
            <RecordTiles groups={byKind} active={activeKind} onChoose={setActive} controls="record-panel" />
            {activeKind ? (
              <RecordPanel
                key={activeKind}
                id="record-panel"
                kind={activeKind}
                entries={byKind.find(([kind]) => kind === activeKind)[1]}
                onEdit={(entry) => setSheet({ entry })}
                onAdd={(kind) => setSheet({ kind })}
                onClose={() => setActive(null)}
              />
            ) : (
              <p className="text-subhead text-text-secondary">{T.CHOOSE_KIND}</p>
            )}
          </>
        )}
      </section>

      {record.stories.length > 0 && (
        <section className={panelClass} aria-labelledby="stories">
          <h2 id="stories" className="text-title-2">
            {T.STORIES_HEADING}
          </h2>
          <p>{T.STORIES_HELP}</p>
          {record.stories.map((story) => (
            <div key={story.memoryId} className={rowClass}>
              <p>{story.text}</p>
              <button
                type="button"
                className={`${secondaryButtonClass} self-start`}
                onClick={() => setPrefill({ ...story, source: 'story' })}
              >
                {T.ADD_STORY}
              </button>
            </div>
          ))}
        </section>
      )}

      <section className={panelClass} aria-labelledby="versions">
        <h2 id="versions" className="text-title-2">
          {T.VERSIONS_HEADING}
        </h2>
        <p>{T.VERSIONS_HELP}</p>
        {versions.length === 0 ? (
          <EmptyState
            action={
              <Button
                onClick={() => {
                  const field = document.getElementById('version-name')
                  field?.scrollIntoView?.({ block: 'center' })
                  field?.focus()
                }}
              >
                {T.NAME_FIRST_VERSION}
              </Button>
            }
          >
            {T.NO_VERSIONS}
          </EmptyState>
        ) : (
          <ul className="flex flex-col gap-2">
            {versions.map((version) => (
              <li key={version.id}>
                <TextLink to={`/cv/versions/${version.id}`}>{version.name}</TextLink>
              </li>
            ))}
          </ul>
        )}
        <form onSubmit={makeVersion} className="flex flex-col gap-3">
          <label className="flex flex-col gap-1">
            {T.VERSION_NAME}
            <input
              id="version-name"
              className={inputClass}
              value={versionName}
              onChange={(e) => setVersionName(e.target.value)}
              maxLength={80}
              required
            />
            <span className="text-subhead">{T.VERSION_NAME_HELP}</span>
          </label>
          <label className="flex flex-col gap-1">
            {T.VERSION_JOB}
            <Select value={versionJob} onChange={(e) => setVersionJob(e.target.value)}>
              <option value="">{T.VERSION_NO_JOB}</option>
              {jobs.map((job) => (
                <option key={job.jobDescriptionId} value={job.jobDescriptionId}>
                  {jobLabel(job.title)}
                </option>
              ))}
            </Select>
          </label>
          <PrimaryButton type="submit" className="self-start">
            {T.MAKE_VERSION}
          </PrimaryButton>
        </form>
      </section>
      {sheetNow?.entry && (
        <Sheet tall title={T.FORM_EDIT_HEADING} onClose={closeSheet}>
          <div className="flex flex-col gap-4">
            <EntryForm
              heading={T.FORM_EDIT_HEADING}
              draftKey={`record.edit.${sheetNow.entry.id}`}
              initial={formOf(sheetNow.entry)}
              onSave={async (body) => {
                await updateRecordEntry(sheetNow.entry.id, body)
                closeSheet()
                await load()
              }}
              onCancel={closeSheet}
            />
            <DeleteEntry
              entry={sheetNow.entry}
              onDelete={(entry) => {
                closeSheet()
                remove(entry)
              }}
            />
          </div>
        </Sheet>
      )}
      {sheetNow && !sheetNow.entry && (
        <Sheet tall title={T.FORM_ADD_HEADING} onClose={closeSheet}>
          <EntryForm
            key={prefill ? `story-${prefill.memoryId}` : 'new'}
            heading={T.FORM_ADD_HEADING}
            draftKey={prefill ? `record.story.${prefill.memoryId}` : 'record.new'}
            initial={prefill ? { ...EMPTY_FORM, lines: prefill.text } : { ...EMPTY_FORM, kind: sheetNow.kind ?? EMPTY_FORM.kind }}
            onSave={async (body) => {
              await add(body)
              if (!prefill) {
                setActive(body.kind)
              }
              closeSheet()
            }}
            onCancel={closeSheet}
          />
        </Sheet>
      )}
      <UndoNotice undo={undo} />
    </div>
  )
}
