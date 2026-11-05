import { useEffect, useRef, useState } from 'react'
import { FileText, Trash2 } from 'lucide-react'
import { useLocation, useNavigate } from 'react-router'

import {
  deleteJobDescription,
  keepJobDescription,
  listCareers,
  listCoachingRuns,
  listJobDescriptions,
  startCoaching,
  uploadJobDescription,
} from '../api.js'
import { Button, Radio, Select, choiceRowClass } from '../components/controls.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { ErrorMessage, PrimaryButton, TextLink, inputClass, secondaryButtonClass } from '../components/ui.jsx'
import {
  CAREER_HELP,
  CAREER_LABEL,
  CHOOSE_FILE,
  DELETE_JOB,
  FILE_HELP,
  FILE_LABEL,
  HEADING,
  INTRO,
  JOB_HEADING,
  JOB_HELP,
  JOB_TEXT_LABEL,
  JOB_TITLE_LABEL,
  KEEP_JOB,
  LOADING_CAREERS,
  LOADING_JOBS,
  LOADING_PAST_RUNS,
  MAX_FILE_BYTES,
  NEEDS_FILE,
  NEEDS_JOB_TEXT,
  NEEDS_TARGET,
  NO_FILE,
  NO_JOB,
  NO_PAST_RUNS,
  NO_TARGET_CAREER,
  PAST_RUNS,
  SUBMIT,
  TOO_LARGE,
  UPLOAD_JOB,
  deleteJobLabel,
  formatSize,
  jobOption,
  pastRunLabel,
} from '../coachingText.js'
import { describe } from '../errors.js'
import { RECORD_LINK, RECORD_LINK_HELP } from '../recordText.js'

const panelClass = 'flex max-w-content flex-col gap-6 rounded-card bg-grouped p-6'

// CV coaching (v2 plan 6.11; Decision 98). The student chooses their CV and what to coach it against: a career, a job description
// they keep (pasted or uploaded), or both. Pressing the one button sends the CV as the raw request body, starts the run as a
// background job and opens it; the run's parts arrive there one by one. The file is never kept. There is no grade, score, verdict or
// readiness figure anywhere (FR-05's non-outputs, kept).
export function CvCoaching() {
  const location = useLocation()
  const navigate = useNavigate()
  const [file, setFile] = useState(null)
  // "Coach my CV for this career" on a recommendation arrives with the career in router state, not in the address; it is only a
  // request to choose it, checked against the active careers once they are loaded.
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  const [careerId, setCareerId] = useState('')
  const [careers, setCareers] = useState({ state: 'loading', items: [], error: null })
  const [jobs, setJobs] = useState({ state: 'loading', items: [], error: null })
  const [jobId, setJobId] = useState('')
  const [jobTitle, setJobTitle] = useState('')
  const [jobText, setJobText] = useState('')
  const [jobError, setJobError] = useState(null)
  const [keeping, setKeeping] = useState(false)
  const [past, setPast] = useState({ state: 'loading', items: [], error: null })
  const [failure, setFailure] = useState(null)
  const [starting, setStarting] = useState(false)
  const fileInput = useRef(null)
  const jobFileInput = useRef(null)
  // what each press needs, said beside its field when pressed without it (T-03)
  const toStart = useMissing([
    { field: 'cv-file', missing: file === null, say: NEEDS_FILE },
    { field: 'cv-career', missing: careerId === '' && jobId === '', say: NEEDS_TARGET },
  ])
  const toKeep = useMissing([{ field: 'job-text', missing: jobText.trim() === '', say: NEEDS_JOB_TEXT }])

  useEffect(() => {
    if (location.state?.careerId !== undefined) {
      navigate(location.pathname, { replace: true, state: null })
    }
  }, [location.state, location.pathname, navigate])

  useEffect(() => {
    let current = true
    listCareers()
      .then((items) => {
        if (!current) {
          return
        }
        setCareers({ state: 'ready', items, error: null })
        if (requestedCareer !== null && items.some((career) => career.careerId === requestedCareer)) {
          setCareerId(requestedCareer)
        }
      })
      .catch((error) => current && setCareers({ state: 'failed', items: [], error: describe(error) }))
    listJobDescriptions()
      .then((items) => current && setJobs({ state: 'ready', items, error: null }))
      .catch((error) => current && setJobs({ state: 'failed', items: [], error: describe(error) }))
    listCoachingRuns()
      .then((items) => current && setPast({ state: 'ready', items, error: null }))
      .catch((error) => current && setPast({ state: 'failed', items: [], error: describe(error) }))
    return () => {
      current = false
    }
  }, [requestedCareer])

  function added(job) {
    setJobs((current) => ({ ...current, state: 'ready', items: [job, ...current.items] }))
    setJobId(String(job.jobDescriptionId))
    setJobTitle('')
    setJobText('')
  }

  async function keepPasted() {
    if (toKeep.check()) {
      return
    }
    setJobError(null)
    setKeeping(true)
    try {
      added(await keepJobDescription(jobTitle.trim() || null, jobText))
    } catch (error) {
      setJobError(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
    } finally {
      setKeeping(false)
    }
  }

  async function uploadJob(event) {
    const chosen = event.target.files?.[0]
    event.target.value = ''
    if (!chosen) {
      return
    }
    setJobError(null)
    if (chosen.size > MAX_FILE_BYTES) {
      setJobError(TOO_LARGE)
      return
    }
    setKeeping(true)
    try {
      added(await uploadJobDescription(chosen, jobTitle.trim() || null))
    } catch (error) {
      setJobError(describe(error))
    } finally {
      setKeeping(false)
    }
  }

  async function removeJob(job) {
    setJobError(null)
    try {
      await deleteJobDescription(job.jobDescriptionId)
      setJobs((current) => ({ ...current, items: current.items.filter((j) => j.jobDescriptionId !== job.jobDescriptionId) }))
      if (jobId === String(job.jobDescriptionId)) {
        setJobId('')
      }
    } catch (error) {
      setJobError(describe(error))
    }
  }

  async function onSubmit(event) {
    event.preventDefault()
    if (starting || toStart.check()) {
      return
    }
    // A file the server would refuse is not sent at all (the same 5 MB, the server's own words). The file stays chosen.
    if (file.size > MAX_FILE_BYTES) {
      setFailure(TOO_LARGE)
      return
    }
    setFailure(null)
    setStarting(true)
    try {
      const started = await startCoaching(file, { careerId: careerId || null, jobDescriptionId: jobId || null })
      navigate(`/cv-coaching/${started.coachingRunId}`)
    } catch (error) {
      setFailure(describe(error))
      setStarting(false)
    }
  }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="text-title-1">{HEADING}</h1>
        <p className="text-text-secondary">{INTRO}</p>
        <p>
          <TextLink to="/cv-coaching/record">{RECORD_LINK}</TextLink>
          <span className="text-text-secondary"> {RECORD_LINK_HELP}</span>
        </p>
      </div>

      <form onSubmit={onSubmit} className={panelClass}>
        <ErrorMessage>{failure}</ErrorMessage>

        <div className="flex flex-col gap-2">
          <label htmlFor="cv-file" className="font-semibold">
            {FILE_LABEL}
          </label>
          {/* The real input is visually hidden but stays in the tab order, so the keyboard opens the file picker. */}
          <input
            ref={fileInput}
            id="cv-file"
            type="file"
            accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            {...toStart.field('cv-file', 'cv-file-help')}
            disabled={starting}
            onChange={(event) => setFile(event.target.files?.[0] ?? null)}
            className="peer sr-only"
          />
          <div className="flex flex-wrap items-center gap-4 rounded-card peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-action">
            <span
              aria-hidden="true"
              onClick={() => !starting && fileInput.current?.click()}
              className={`${secondaryButtonClass} flex min-h-11 items-center gap-2`}
            >
              <FileText aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
              {CHOOSE_FILE}
            </span>
            <span className="min-w-0 break-words text-text-secondary">
              {file === null ? NO_FILE : `${file.name} · ${formatSize(file.size)}`}
            </span>
          </div>
          <MissingNote need={toStart} field="cv-file" />
          <p id="cv-file-help" className="text-text-secondary">
            {FILE_HELP}
          </p>
        </div>

        <div className="flex flex-col gap-2">
          <label htmlFor="cv-career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          <Select
            id="cv-career"
            value={careerId}
            disabled={starting || careers.state === 'loading'}
            {...toStart.field('cv-career', 'cv-career-help')}
            onChange={(event) => setCareerId(event.target.value)}
          >
            <option value="">{NO_TARGET_CAREER}</option>
            {careers.items.map((career) => (
              <option key={career.careerId} value={career.careerId}>
                {career.title}
              </option>
            ))}
          </Select>
          <MissingNote need={toStart} field="cv-career" />
          {careers.state === 'loading' && (
            <p role="status" className="text-text-secondary">
              {LOADING_CAREERS}
            </p>
          )}
          {careers.state === 'failed' && <ErrorMessage>{careers.error}</ErrorMessage>}
          <p id="cv-career-help" className="text-text-secondary">
            {CAREER_HELP}
          </p>
        </div>

        <fieldset className="flex flex-col gap-4">
          <legend className="font-semibold">{JOB_HEADING}</legend>
          <p className="text-text-secondary">{JOB_HELP}</p>
          {jobs.state === 'loading' && (
            <p role="status" className="text-text-secondary">
              {LOADING_JOBS}
            </p>
          )}
          {jobs.state === 'failed' && <ErrorMessage>{jobs.error}</ErrorMessage>}
          <ul className="flex flex-col gap-2">
            <li>
              <label className={choiceRowClass}>
                <Radio name="job" value="" checked={jobId === ''} onChange={() => setJobId('')} />
                {NO_JOB}
              </label>
            </li>
            {jobs.items.map((job) => (
              <li key={job.jobDescriptionId} className="flex flex-wrap items-center justify-between gap-2">
                <label className={choiceRowClass}>
                  <Radio
                    name="job"
                    value={job.jobDescriptionId}
                    checked={jobId === String(job.jobDescriptionId)}
                    onChange={() => setJobId(String(job.jobDescriptionId))}
                  />
                  {jobOption(job)}
                </label>
                <button
                  type="button"
                  onClick={() => removeJob(job)}
                  aria-label={deleteJobLabel(job)}
                  className={`${secondaryButtonClass} flex min-h-11 items-center gap-2`}
                >
                  <Trash2 aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                  {DELETE_JOB}
                </button>
              </li>
            ))}
          </ul>
          <ErrorMessage>{jobError}</ErrorMessage>
          <div className="flex flex-col gap-2">
            <label htmlFor="job-title" className="font-semibold">
              {JOB_TITLE_LABEL}
            </label>
            <input
              id="job-title"
              value={jobTitle}
              maxLength={120}
              onChange={(event) => setJobTitle(event.target.value)}
              className={inputClass}
            />
            <label htmlFor="job-text" className="font-semibold">
              {JOB_TEXT_LABEL}
            </label>
            <textarea
              id="job-text"
              rows={6}
              value={jobText}
              onChange={(event) => setJobText(event.target.value)}
              {...toKeep.field('job-text')}
              className={inputClass}
            />
            <MissingNote need={toKeep} field="job-text" />
            <div className="flex flex-wrap gap-4">
              <Button busy={keeping} onClick={keepPasted}>
                {KEEP_JOB}
              </Button>
              <input
                ref={jobFileInput}
                id="job-file"
                type="file"
                accept=".pdf,.docx,.txt,text/plain,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                onChange={uploadJob}
                className="sr-only"
                aria-label={UPLOAD_JOB}
              />
              <button
                type="button"
                disabled={keeping}
                onClick={() => jobFileInput.current?.click()}
                className={`${secondaryButtonClass} min-h-11`}
              >
                {UPLOAD_JOB}
              </button>
            </div>
          </div>
        </fieldset>

        <div>
          <PrimaryButton type="submit" busy={starting}>
            {SUBMIT}
          </PrimaryButton>
        </div>
      </form>

      <section aria-labelledby="past-runs-heading" className="flex max-w-content flex-col gap-3">
        <h2 id="past-runs-heading" className="text-title-2">
          {PAST_RUNS}
        </h2>
        {past.state === 'loading' && (
          <p role="status" className="text-text-secondary">
            {LOADING_PAST_RUNS}
          </p>
        )}
        {past.state === 'failed' && <ErrorMessage>{past.error}</ErrorMessage>}
        {past.state === 'ready' && past.items.length === 0 && <p className="text-text-secondary">{NO_PAST_RUNS}</p>}
        {past.items.length > 0 && (
          <ul className="flex flex-col gap-2">
            {past.items.map((run) => (
              <li key={run.coachingRunId}>
                <TextLink to={`/cv-coaching/${run.coachingRunId}`}>{pastRunLabel(run)}</TextLink>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  )
}
