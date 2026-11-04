import { useEffect, useId, useRef, useState } from 'react'
import { useNavigate } from 'react-router'

import {
  createCvVersion,
  deleteRecordEntry,
  getRecord,
  listCvVersions,
  listJobDescriptions,
  saveRecordEntry,
  setProjectStatus,
  splitCv,
  startConversation,
  updateRecordEntry,
} from '../api.js'
import { MAX_FILE_BYTES, TOO_LARGE } from '../coachingText.js'
import {
  ErrorMessage,
  PrimaryButton,
  TextLink,
  destructiveButtonClass,
  inputClass,
  secondaryButtonClass,
} from '../components/ui.jsx'
import { EntrySummary } from '../components/EntrySummary.jsx'
import { describe } from '../errors.js'
import * as T from '../recordText.js'

const panelClass = 'flex max-w-2xl flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft'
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
        <span id={`${id}-help`} className="text-sm">
          {help}
        </span>
      )}
    </div>
  )
}

/** The form for one entry: add or edit. Saving is the student's press; nothing is kept before it. */
function EntryForm({ initial, heading, onSave, onCancel }) {
  const base = useId()
  const [form, setForm] = useState(initial)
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
      setForm(EMPTY_FORM)
    } catch (failure) {
      setError(firstError(failure))
    } finally {
      setSaving(false)
    }
  }

  return (
    <form onSubmit={save} className="flex flex-col gap-3" aria-label={heading}>
      <h3 className="text-lg">{heading}</h3>
      <Field id={`${base}-kind`} label={T.FIELD_KIND}>
        {(props) => (
          <select {...props} className={inputClass} value={form.kind} onChange={set('kind')}>
            {Object.entries(T.KIND_OPTIONS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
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
            <select {...props} className={inputClass} value={form.status} onChange={set('status')}>
              {Object.entries(T.STATUS_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          )}
        </Field>
      )}
      <div className="flex flex-wrap gap-2">
        <PrimaryButton type="submit" disabled={saving}>
          {saving ? T.SAVING : T.SAVE}
        </PrimaryButton>
        {onCancel && (
          <button type="button" className={secondaryButtonClass} onClick={onCancel}>
            {T.CANCEL}
          </button>
        )}
      </div>
      <ErrorMessage>{error}</ErrorMessage>
    </form>
  )
}

// FR-13: the student's record and their CV versions. Filled from a CV they upload (divided, then kept entry by entry), a guided
// conversation, kept stories, coaching's projects, or the form; nothing is saved without a press.
export function Record() {
  const navigate = useNavigate()
  const [record, setRecord] = useState({
    state: 'loading',
    entries: [],
    stories: [],
    error: null,
  })
  const [versions, setVersions] = useState([])
  const [jobs, setJobs] = useState([])
  const [editing, setEditing] = useState(null)
  const [prefill, setPrefill] = useState(null)
  const [proposed, setProposed] = useState({
    state: 'idle',
    items: [],
    error: null,
  })
  const [keptProposed, setKeptProposed] = useState({})
  const [failure, setFailure] = useState(null)
  const [versionName, setVersionName] = useState('')
  const [versionJob, setVersionJob] = useState('')
  const fileInput = useRef(null)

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

  async function add(body) {
    await saveRecordEntry(body, prefill?.source ?? 'form')
    setPrefill(null)
    await load()
  }

  async function chooseCv(event) {
    const chosen = event.target.files?.[0]
    event.target.value = ''
    if (!chosen) {
      return
    }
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

  async function talk() {
    setFailure(null)
    try {
      const created = await startConversation({ flow: 'record' })
      navigate(`/guidance/${created.conversationId}`)
    } catch (error) {
      setFailure(describe(error))
    }
  }

  async function changeStatus(entry, status) {
    setFailure(null)
    try {
      await setProjectStatus(entry.id, status)
      await load()
    } catch (error) {
      setFailure(firstError(error))
    }
  }

  async function remove(entry) {
    setFailure(null)
    try {
      await deleteRecordEntry(entry.id)
      await load()
    } catch (error) {
      setFailure(describe(error))
    }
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
      navigate(`/cv-coaching/cv/${made.id}`)
    } catch (error) {
      setFailure(firstError(error))
    }
  }

  const byKind = Object.keys(T.KIND_LABELS).map((kind) => [kind, record.entries.filter((entry) => entry.kind === kind)])

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-2">
        <h1 className="text-3xl">{T.RECORD_HEADING}</h1>
        <p className="max-w-2xl">{T.RECORD_INTRO}</p>
      </div>
      <ErrorMessage>{failure}</ErrorMessage>

      <section className={panelClass} aria-labelledby="from-cv">
        <h2 id="from-cv" className="text-xl">
          {T.FROM_CV_HEADING}
        </h2>
        <p>{T.FROM_CV_HELP}</p>
        <input
          ref={fileInput}
          type="file"
          accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
          className="hidden"
          onChange={chooseCv}
          aria-label={T.FROM_CV_BUTTON}
        />
        <button
          type="button"
          className={`${secondaryButtonClass} self-start`}
          disabled={proposed.state === 'loading'}
          onClick={() => fileInput.current?.click()}
        >
          {proposed.state === 'loading' ? T.SPLITTING : T.FROM_CV_BUTTON}
        </button>
        <ErrorMessage>{proposed.error}</ErrorMessage>
        {proposed.state === 'ready' && (
          <div className="flex flex-col gap-3">
            <h3 className="text-lg">{T.PROPOSED_HEADING}</h3>
            <p className="text-sm">{T.PROPOSED_HELP}</p>
            {proposed.items.map((item, index) => (
              <div key={index} className="flex flex-col gap-2 rounded-lg border border-border-tint p-3">
                <p className="text-sm">{T.KIND_OPTIONS[item.kind]}</p>
                <EntrySummary entry={item} />
                {keptProposed[index] === 'kept' ? (
                  <p>{T.KEPT}</p>
                ) : keptProposed[index] === 'skipped' ? null : (
                  <div className="flex gap-2">
                    <button type="button" className={secondaryButtonClass} onClick={() => keepProposed(index)}>
                      {T.KEEP}
                    </button>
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
        <h2 id="talk" className="text-xl">
          {T.CONVERSATION_HEADING}
        </h2>
        <p>{T.CONVERSATION_HELP}</p>
        <button type="button" className={`${secondaryButtonClass} self-start`} onClick={talk}>
          {T.CONVERSATION_BUTTON}
        </button>
      </section>

      <section className={panelClass} aria-labelledby="entries">
        <h2 id="entries" className="text-xl">
          {T.RECORD_HEADING}
        </h2>
        <ErrorMessage>{record.error}</ErrorMessage>
        {record.state === 'ready' && record.entries.length === 0 && <p>{T.EMPTY_RECORD}</p>}
        {byKind
          .filter(([, entries]) => entries.length > 0)
          .map(([kind, entries]) => (
            <div key={kind} className="flex flex-col gap-3">
              <h3 className="text-lg">{T.KIND_LABELS[kind]}</h3>
              {entries.map((entry) =>
                editing === entry.id ? (
                  <EntryForm
                    key={entry.id}
                    heading={T.FORM_EDIT_HEADING}
                    initial={formOf(entry)}
                    onSave={async (body) => {
                      await updateRecordEntry(entry.id, body)
                      setEditing(null)
                      await load()
                    }}
                    onCancel={() => setEditing(null)}
                  />
                ) : (
                  <div key={entry.id} className="flex flex-col gap-2 rounded-lg border border-border-tint p-3">
                    <EntrySummary entry={entry} />
                    {entry.kind === 'project' && (
                      <label className="flex flex-col gap-1 text-sm">
                        {T.FIELD_STATUS}
                        <select
                          className={inputClass}
                          value={entry.status}
                          onChange={(event) => changeStatus(entry, event.target.value)}
                        >
                          {Object.entries(T.STATUS_LABELS).map(([value, label]) => (
                            <option key={value} value={value}>
                              {label}
                            </option>
                          ))}
                        </select>
                      </label>
                    )}
                    <div className="flex gap-2">
                      <button type="button" className={secondaryButtonClass} onClick={() => setEditing(entry.id)}>
                        {T.EDIT}
                      </button>
                      <button type="button" className={destructiveButtonClass} onClick={() => remove(entry)}>
                        {T.DELETE}
                      </button>
                    </div>
                  </div>
                ),
              )}
            </div>
          ))}
        <EntryForm
          key={prefill ? `story-${prefill.memoryId}` : 'new'}
          heading={T.FORM_ADD_HEADING}
          initial={prefill ? { ...EMPTY_FORM, lines: prefill.text } : EMPTY_FORM}
          onSave={add}
          onCancel={prefill ? () => setPrefill(null) : null}
        />
      </section>

      {record.stories.length > 0 && (
        <section className={panelClass} aria-labelledby="stories">
          <h2 id="stories" className="text-xl">
            {T.STORIES_HEADING}
          </h2>
          <p>{T.STORIES_HELP}</p>
          {record.stories.map((story) => (
            <div key={story.memoryId} className="flex flex-col gap-2 rounded-lg border border-border-tint p-3">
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
        <h2 id="versions" className="text-xl">
          {T.VERSIONS_HEADING}
        </h2>
        <p>{T.VERSIONS_HELP}</p>
        {versions.length === 0 ? (
          <p>{T.NO_VERSIONS}</p>
        ) : (
          <ul className="flex flex-col gap-2">
            {versions.map((version) => (
              <li key={version.id}>
                <TextLink to={`/cv-coaching/cv/${version.id}`}>{version.name}</TextLink>
              </li>
            ))}
          </ul>
        )}
        <form onSubmit={makeVersion} className="flex flex-col gap-3">
          <label className="flex flex-col gap-1">
            {T.VERSION_NAME}
            <input
              className={inputClass}
              value={versionName}
              onChange={(e) => setVersionName(e.target.value)}
              maxLength={80}
              required
            />
            <span className="text-sm">{T.VERSION_NAME_HELP}</span>
          </label>
          <label className="flex flex-col gap-1">
            {T.VERSION_JOB}
            <select className={inputClass} value={versionJob} onChange={(e) => setVersionJob(e.target.value)}>
              <option value="">{T.VERSION_NO_JOB}</option>
              {jobs.map((job) => (
                <option key={job.jobDescriptionId} value={job.jobDescriptionId}>
                  {job.title}
                </option>
              ))}
            </select>
          </label>
          <PrimaryButton type="submit" className="self-start">
            {T.MAKE_VERSION}
          </PrimaryButton>
        </form>
      </section>
    </div>
  )
}
