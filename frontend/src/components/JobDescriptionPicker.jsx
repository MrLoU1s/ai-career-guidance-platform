import { useCallback, useEffect, useState } from 'react'
import { ChevronDown, ClipboardList } from 'lucide-react'

import { deleteJobDescription, keepJobDescription, listJobDescriptions, uploadJobDescription } from '../api.js'
import {
  JOB_DELETED,
  JOB_HELP,
  JOB_TEXT_LABEL,
  JOB_TITLE_LABEL,
  KEEP_JOB,
  LOADING_JOBS,
  MAX_FILE_BYTES,
  NEEDS_JOB_TEXT,
  NO_JOB,
  TOO_LARGE,
  UPLOAD_JOB,
  deleteJobLabel,
  jobOption,
} from '../coachingText.js'
import { useDraft } from '../drafts.js'
import { describe } from '../errors.js'
import { jobLabel } from '../jobLabel.js'
import { TrashIcon } from './AnimatedIcons.jsx'
import { Button, IconButton, fieldClass } from './controls.jsx'
import { FileUpload } from './FileUpload.jsx'
import { MissingNote, useMissing } from './missing.jsx'
import { SegmentedControl } from './SegmentedControl.jsx'
import { Sheet } from './Sheet.jsx'
import { EmptyState, LoadFailed, Loading, Skeleton } from './states.jsx'
import { ErrorMessage, inputClass } from './ui.jsx'
import { UndoNotice, useUndo } from './UndoNotice.jsx'

export const JOB_PICKER_TITLE = 'Job description'
export const JOB_TABS = [
  { value: 'saved', label: 'Saved' },
  { value: 'paste', label: 'Paste' },
  { value: 'upload', label: 'Upload' },
  { value: 'none', label: 'None' },
]
export const NONE_HELP = 'Use no job description. Choose a career instead, or coach against the career alone.'
export const USE_NONE = 'Use no job description'
export const NO_SAVED = 'You have not kept a job description yet. Paste one or upload a file.'

/**
 * The one job description picker (Sprint 8E.5; second-redesign-plan.md): a field-like button that shows the chosen job description and
 * opens a sheet with four ways to choose one, "Saved", "Paste", "Upload" and "None". CV coaching, a new CV and interview practice all use
 * it, so a job description is chosen, kept, uploaded and deleted the same way wherever it is needed. A pasted one is kept on the device
 * until it is kept on the platform (T-21); a deleted one goes at once and can be brought back for five seconds (T-11).
 *
 * @param value the chosen job description's id as a string, or '' for none
 * @param draftKey the prefix of the keys a pasted job description is kept under on the device
 * @param label the words the button's name starts with
 */
export function JobDescriptionPicker({ id, label = JOB_PICKER_TITLE, value, onChange, draftKey, disabled = false, ...field }) {
  const [open, setOpen] = useState(false)
  const [jobs, setJobs] = useState({ state: 'loading', items: [], error: null })
  const chosen = jobs.items.find((job) => String(job.jobDescriptionId) === String(value)) ?? null

  const load = useCallback(() => {
    setJobs((current) => ({ ...current, state: current.items.length > 0 ? current.state : 'loading', error: null }))
    return listJobDescriptions()
      .then((items) => setJobs({ state: 'ready', items, error: null }))
      .catch((error) => setJobs({ state: 'failed', items: [], error: describe(error) }))
  }, [])

  useEffect(() => {
    load()
  }, [load])

  return (
    <>
      <button
        type="button"
        id={id}
        disabled={disabled}
        aria-haspopup="dialog"
        onClick={() => setOpen(true)}
        {...field}
        className={`${fieldClass} flex items-center justify-between gap-3 text-left`}
      >
        {/* the plan's icon for a job description (second-redesign-plan.md §3), wherever one is asked for */}
        <ClipboardList aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
        <span className="min-w-0 grow wrap-anywhere">
          <span className="sr-only">{label}: </span>
          {chosen ? jobLabel(chosen.title) : NO_JOB}
        </span>
        <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      </button>
      {open && (
        <PickerSheet
          jobs={jobs}
          value={value}
          draftKey={draftKey}
          reload={load}
          onAdded={(job) => setJobs((current) => ({ ...current, state: 'ready', items: [job, ...current.items] }))}
          onChoose={(next) => {
            onChange(next)
            setOpen(false)
          }}
          onClose={() => setOpen(false)}
          returnFocus={() => document.getElementById(id)}
        />
      )}
    </>
  )
}

function PickerSheet({ jobs, value, draftKey, reload, onAdded, onChoose, onClose, returnFocus }) {
  const [tab, setTab] = useState(jobs.items.length > 0 ? 'saved' : 'paste')
  const [title, setTitle] = useDraft(`${draftKey}.job-title`)
  const [text, setText] = useDraft(`${draftKey}.job-text`)
  const [problem, setProblem] = useState(null)
  const [keeping, setKeeping] = useState(false)
  const [uploading, setUploading] = useState(false)
  const undo = useUndo({ returnFocus: () => document.getElementById('job-picker-tabs') })
  const toKeep = useMissing([{ field: 'job-text', missing: text.trim() === '', say: NEEDS_JOB_TEXT }])

  async function keepPasted() {
    if (toKeep.check()) {
      return
    }
    setProblem(null)
    setKeeping(true)
    try {
      const kept = await keepJobDescription(title.trim() || null, text)
      onAdded(kept)
      setTitle('')
      setText('')
      onChoose(String(kept.jobDescriptionId))
    } catch (error) {
      setProblem(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
    } finally {
      setKeeping(false)
    }
  }

  async function upload(file) {
    setProblem(null)
    if (file.size > MAX_FILE_BYTES) {
      setProblem(TOO_LARGE)
      return
    }
    setUploading(true)
    try {
      const kept = await uploadJobDescription(file, title.trim() || null)
      onAdded(kept)
      setTitle('')
      onChoose(String(kept.jobDescriptionId))
    } catch (error) {
      setProblem(describe(error))
    } finally {
      setUploading(false)
    }
  }

  function remove(job) {
    setProblem(null)
    if (String(value) === String(job.jobDescriptionId)) {
      onChoose('')
    }
    undo.remove({
      key: job.jobDescriptionId,
      words: JOB_DELETED,
      commit: () => deleteJobDescription(job.jobDescriptionId),
      onFailed: (error) => {
        setProblem(describe(error))
        reload()
      },
    })
  }

  const saved = jobs.items.filter((job) => !undo.hides(job.jobDescriptionId))

  return (
    <Sheet tall title={JOB_PICKER_TITLE} onClose={onClose} returnFocus={returnFocus}>
      <div className="flex flex-col gap-4">
        <p className="text-subhead text-text-secondary">{JOB_HELP}</p>
        <div id="job-picker-tabs" tabIndex={-1}>
          <SegmentedControl kind="views" label={JOB_PICKER_TITLE} options={JOB_TABS} value={tab} onChange={setTab} idPrefix="job-picker" panelId={() => 'job-picker-panel'} />
        </div>
        <ErrorMessage>{problem}</ErrorMessage>
        <div id="job-picker-panel" role="tabpanel" aria-labelledby={`job-picker-tab-${tab}`} className="flex flex-col gap-3">
          {tab === 'saved' && (
            <>
              {jobs.state === 'loading' && (
                <Loading what={LOADING_JOBS}>
                  <Skeleton className="h-4 w-1/2" />
                </Loading>
              )}
              {jobs.state === 'failed' && (
                <LoadFailed what="Your job descriptions" onRetry={reload}>
                  {jobs.error}
                </LoadFailed>
              )}
              {jobs.state === 'ready' && saved.length === 0 && <EmptyState>{NO_SAVED}</EmptyState>}
              {saved.length > 0 && (
                <ul aria-label="Saved job descriptions" className="flex flex-col divide-y divide-separator">
                  {saved.map((job) => (
                    <li key={job.jobDescriptionId} className="flex items-center gap-1">
                      <button
                        type="button"
                        aria-pressed={String(value) === String(job.jobDescriptionId)}
                        onClick={() => onChoose(String(job.jobDescriptionId))}
                        className={
                          'flex min-h-11 min-w-0 grow items-center rounded-control px-1 py-2 text-left wrap-anywhere active:bg-fill ' +
                          (String(value) === String(job.jobDescriptionId) ? 'font-semibold' : '')
                        }
                      >
                        {jobOption(job)}
                      </button>
                      <IconButton label={deleteJobLabel(job)} icon={TrashIcon} destructive onClick={() => remove(job)} />
                    </li>
                  ))}
                </ul>
              )}
            </>
          )}
          {tab === 'paste' && (
            <div className="flex flex-col gap-2">
              <label htmlFor="job-title" className="font-semibold">
                {JOB_TITLE_LABEL}
              </label>
              <input id="job-title" value={title} maxLength={120} onChange={(event) => setTitle(event.target.value)} className={inputClass} />
              <label htmlFor="job-text" className="font-semibold">
                {JOB_TEXT_LABEL}
              </label>
              <textarea
                id="job-text"
                rows={6}
                value={text}
                onChange={(event) => setText(event.target.value)}
                {...toKeep.field('job-text')}
                className={`${inputClass} resize-y`}
              />
              <MissingNote need={toKeep} field="job-text" />
              <Button busy={keeping} disabled={uploading} onClick={keepPasted} className="w-fit">
                {KEEP_JOB}
              </Button>
            </div>
          )}
          {tab === 'upload' && (
            <div className="flex flex-col gap-2">
              <label htmlFor="job-title-upload" className="font-semibold">
                {JOB_TITLE_LABEL}
              </label>
              <input id="job-title-upload" value={title} maxLength={120} onChange={(event) => setTitle(event.target.value)} className={inputClass} />
              <FileUpload
                id="job-file"
                accept=".pdf,.docx,.txt,text/plain,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                onChange={upload}
                busy={uploading}
                disabled={keeping}
                chooseLabel={UPLOAD_JOB}
              />
            </div>
          )}
          {tab === 'none' && (
            <div className="flex flex-col gap-3">
              <p className="text-text-secondary">{NONE_HELP}</p>
              <Button onClick={() => onChoose('')} className="w-fit">
                {USE_NONE}
              </Button>
            </div>
          )}
        </div>
      </div>
      <UndoNotice undo={undo} />
    </Sheet>
  )
}
