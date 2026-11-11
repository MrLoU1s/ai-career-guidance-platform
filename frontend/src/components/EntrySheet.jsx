import { useEffect, useId, useRef, useState } from 'react'

import { describe } from '../errors.js'
import { AUTOSAVE_MS, useDraft } from '../drafts.js'
import * as T from '../recordText.js'
import { Select } from './controls.jsx'
import { Sheet } from './Sheet.jsx'
import { ErrorMessage, PrimaryButton, inputClass, secondaryButtonClass } from './ui.jsx'

/**
 * One short sheet for an entry of the record (Sprint 8E.4; second-redesign-plan.md): the section's two fields, Dates, and "What you did,
 * one line each". It is the one place an entry is added or edited: the record's sections use it, so does a story that is added to the
 * record (the student picks Work, Project or Activity), and the CV builder opens it over the CV (Sprint 8E.7). A new entry is added by
 * the student's press ("Add to my record"); nothing is kept before it, and what is typed is kept on the device until then (T-21). An
 * entry the record already holds saves itself a moment after it changes, with "Saving…" then "Saved." and no Save button (Decision 137;
 * the plan's rule 3), and "Done" closes the sheet.
 */
export const EMPTY_FORM = {
  kind: 'project',
  title: '',
  organisation: '',
  location: '',
  start: '',
  end: '',
  lines: '',
  link: '',
  status: 'suggested',
}

/** The form's fields for an entry the record holds. */
export function formOf(entry) {
  return {
    kind: entry.kind,
    title: entry.title ?? '',
    organisation: entry.organisation ?? '',
    location: entry.location ?? '',
    start: entry.start ?? '',
    end: entry.end ?? '',
    lines: (entry.lines ?? []).join('\n'),
    link: entry.link ?? '',
    status: entry.status ?? 'suggested',
  }
}

/** The request body for the form as it stands. */
export function bodyOf(form) {
  return {
    kind: form.kind,
    title: form.title,
    organisation: form.organisation,
    location: form.location ?? '',
    start: form.start,
    end: form.end,
    lines: T.linesOf(form.lines),
    link: form.link,
    status: form.kind === 'project' ? form.status : null,
  }
}

export function firstError(error) {
  return describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null
}

/** A labelled field whose help is its description, so the label alone is its name. */
function Field({ id, label, help, children }) {
  return (
    <div className="flex min-w-0 flex-col gap-1">
      <label htmlFor={id}>{label}</label>
      {children({ id, 'aria-describedby': help ? `${id}-help` : undefined })}
      {help && (
        <span id={`${id}-help`} className="text-subhead text-text-secondary">
          {help}
        </span>
      )}
    </div>
  )
}

/** The fields of an entry, the same whether it is being added or changed. */
function Fields({ base, form, set, kinds }) {
  const skill = form.kind === 'skill'
  const [titleLabel, organisationLabel] = T.FIELD_LABELS[form.kind] ?? [T.FIELD_TITLE, T.FIELD_ORGANISATION]
  return (
    <>
      {kinds.length > 1 && (
        <Field id={`${base}-kind`} label={T.FIELD_KIND}>
          {(props) => (
            <Select {...props} value={form.kind} onChange={set('kind')}>
              {kinds.map((kind) => (
                <option key={kind} value={kind}>
                  {T.KIND_OPTIONS[kind]}
                </option>
              ))}
            </Select>
          )}
        </Field>
      )}
      <Field id={`${base}-title`} label={titleLabel}>
        {(props) => (
          <input {...props} className={inputClass} value={form.title} onChange={set('title')} maxLength={skill ? 40 : 150} required />
        )}
      </Field>
      {!skill && (
        <>
          <Field id={`${base}-organisation`} label={organisationLabel}>
            {(props) => <input {...props} className={inputClass} value={form.organisation} onChange={set('organisation')} maxLength={150} />}
          </Field>
          <Field id={`${base}-location`} label={T.FIELD_LOCATION} help={T.FIELD_LOCATION_HELP}>
            {(props) => <input {...props} className={inputClass} value={form.location ?? ''} onChange={set('location')} maxLength={80} />}
          </Field>
          <fieldset className="flex flex-col gap-1">
            <legend>{T.FIELD_DATES}</legend>
            <div className="flex flex-wrap gap-3 [&>div]:grow [&>div]:basis-32">
              <Field id={`${base}-start`} label={T.FIELD_START}>
                {(props) => <input {...props} className={inputClass} value={form.start} onChange={set('start')} maxLength={30} />}
              </Field>
              <Field id={`${base}-end`} label={T.FIELD_END}>
                {(props) => <input {...props} className={inputClass} value={form.end} onChange={set('end')} maxLength={30} />}
              </Field>
            </div>
            <span className="text-subhead text-text-secondary">{T.FIELD_DATES_HELP}</span>
          </fieldset>
          <Field id={`${base}-lines`} label={T.FIELD_LINES} help={T.FIELD_LINES_HELP}>
            {(props) => <textarea {...props} className={inputClass} rows={4} value={form.lines} onChange={set('lines')} />}
          </Field>
        </>
      )}
      {['project', 'activity', 'certification'].includes(form.kind) && (
        <Field id={`${base}-link`} label={T.FIELD_LINK} help={form.kind === 'project' ? T.FIELD_LINK_HELP_PROJECT : T.FIELD_LINK_HELP}>
          {(props) => <input {...props} className={inputClass} value={form.link} onChange={set('link')} maxLength={300} inputMode="url" />}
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
    </>
  )
}

/** A new entry: added by the student's press, and kept on the device until then. */
function AddForm({ initial, kinds, heading, addLabel, onSave, onCancel, draftKey }) {
  const base = useId()
  const [form, setForm, clearForm] = useDraft(draftKey, { initial })
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState(null)
  const set = (field) => (event) => setForm((current) => ({ ...current, [field]: event.target.value }))

  async function add(event) {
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
    <form onSubmit={add} className="flex flex-col gap-3" aria-label={heading}>
      <Fields base={base} form={form} set={set} kinds={kinds} />
      <div className="flex flex-wrap gap-2">
        <PrimaryButton type="submit" busy={saving}>
          {addLabel}
        </PrimaryButton>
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
      </div>
      <ErrorMessage>{error}</ErrorMessage>
    </form>
  )
}

/**
 * An entry the record holds: it saves itself a moment after the student stops changing it (no Save button). What the server refused is
 * said and not sent again until it changes; "Done" first sends what has not been sent, and stays open if that is refused.
 */
function EditForm({ initial, kinds, heading, onSave, onDone }) {
  const base = useId()
  const [form, setForm] = useState(initial)
  const [state, setState] = useState(null)
  const [error, setError] = useState(null)
  const saved = useRef(JSON.stringify(bodyOf(initial)))
  const refused = useRef(null)
  const busy = useRef(false)
  const set = (field) => (event) => setForm((current) => ({ ...current, [field]: event.target.value }))
  const content = JSON.stringify(bodyOf(form))

  /** Sends the entry as it stands; true when the server holds it. */
  async function keep() {
    const sending = JSON.stringify(bodyOf(form))
    if (sending === saved.current) {
      return true
    }
    if (form.title.trim() === '' || busy.current) {
      return false
    }
    busy.current = true
    setState(T.SAVING)
    setError(null)
    try {
      await onSave(bodyOf(form))
      saved.current = sending
      refused.current = null
      setState(T.SAVED)
      return true
    } catch (failure) {
      refused.current = sending
      setState(null)
      setError(firstError(failure))
      return false
    } finally {
      busy.current = false
    }
  }
  const latest = useRef(keep)
  latest.current = keep

  useEffect(() => {
    if (content === saved.current || content === refused.current) {
      return undefined
    }
    const timer = setTimeout(() => latest.current(), AUTOSAVE_MS)
    return () => clearTimeout(timer)
  }, [content])

  async function done(event) {
    event.preventDefault()
    if (await keep()) {
      onDone()
    }
  }

  return (
    <form onSubmit={done} className="flex flex-col gap-3" aria-label={heading}>
      <Fields base={base} form={form} set={set} kinds={kinds} />
      <p aria-live="polite" className="min-h-5 text-subhead text-text-secondary">
        {state}
      </p>
      <ErrorMessage>{error}</ErrorMessage>
      <button type="submit" className={`${secondaryButtonClass} self-start`}>
        {T.DONE}
      </button>
    </form>
  )
}

/**
 * The sheet that holds the form. `kinds` are the kinds the entry may be (one: the section it is added to or edited in; several: a story
 * added to the record, where the student chooses). `children` stand under the form (an entry's Delete).
 *
 * `editing` false (a new entry): `onSave(body)` adds it and the caller closes the sheet; `addLabel` is the button's words. `editing` true
 * (an entry the record holds): `onSave(body)` is called each time the entry saves itself and must not close the sheet; `onClose` is
 * called by "Done" and by the sheet's own Close.
 */
export function EntrySheet({
  title,
  kinds,
  initial,
  draftKey,
  onSave,
  onClose,
  editing = false,
  addLabel = T.ADD_TO_RECORD,
  returnFocus = null,
  children = null,
}) {
  return (
    <Sheet tall title={title} onClose={onClose} returnFocus={returnFocus}>
      <div className="flex flex-col gap-4">
        {editing ? (
          <EditForm heading={title} kinds={kinds} initial={initial} onSave={onSave} onDone={onClose} />
        ) : (
          <AddForm heading={title} kinds={kinds} initial={initial} draftKey={draftKey} addLabel={addLabel} onSave={onSave} onCancel={onClose} />
        )}
        {children}
      </div>
    </Sheet>
  )
}
