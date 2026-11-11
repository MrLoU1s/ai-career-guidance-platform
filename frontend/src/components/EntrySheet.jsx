import { useId, useState } from 'react'

import { describe } from '../errors.js'
import { useDraft } from '../drafts.js'
import * as T from '../recordText.js'
import { Select } from './controls.jsx'
import { Sheet } from './Sheet.jsx'
import { ErrorMessage, PrimaryButton, inputClass, secondaryButtonClass } from './ui.jsx'

/**
 * One short sheet for an entry of the record (Sprint 8E.4; second-redesign-plan.md): the section's two fields, Dates, and "What you did,
 * one line each". It is the one place an entry is added or edited: the record's sections use it, so does a story that is added to the
 * record (the student picks Work, Project or Activity), and the CV builder reuses it later. Saving is the student's press; nothing is
 * kept before it, and what is typed is kept on the device until it is saved (T-21).
 */
export const EMPTY_FORM = {
  kind: 'project',
  title: '',
  organisation: '',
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

function EntryForm({ initial, kinds, heading, onSave, onCancel, draftKey }) {
  const base = useId()
  const [form, setForm, clearForm] = useDraft(draftKey, { initial })
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState(null)
  const set = (field) => (event) => setForm((current) => ({ ...current, [field]: event.target.value }))
  const skill = form.kind === 'skill'
  const [titleLabel, organisationLabel] = T.FIELD_LABELS[form.kind] ?? [T.FIELD_TITLE, T.FIELD_ORGANISATION]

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
        {(props) => <input {...props} className={inputClass} value={form.title} onChange={set('title')} maxLength={150} required />}
      </Field>
      {!skill && (
        <>
          <Field id={`${base}-organisation`} label={organisationLabel}>
            {(props) => <input {...props} className={inputClass} value={form.organisation} onChange={set('organisation')} maxLength={150} />}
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
 * The sheet that holds the form. `kinds` are the kinds the entry may be (one: the section it is added to or edited in; several: a story
 * added to the record, where the student chooses). `children` stand under the form (an entry's Delete). `onSave(body)` saves and closes.
 */
export function EntrySheet({ title, kinds, initial, draftKey, onSave, onClose, returnFocus = null, children = null }) {
  return (
    <Sheet tall title={title} onClose={onClose} returnFocus={returnFocus}>
      <div className="flex flex-col gap-4">
        <EntryForm heading={title} kinds={kinds} initial={initial} draftKey={draftKey} onSave={onSave} onCancel={onClose} />
        {children}
      </div>
    </Sheet>
  )
}
