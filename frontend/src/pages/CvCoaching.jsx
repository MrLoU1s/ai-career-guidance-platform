import { useCallback, useEffect, useRef, useState } from 'react'
import { TrashIcon } from '../components/AnimatedIcons.jsx'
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
import { CareerPicker } from '../components/CareerPicker.jsx'
import { Button, IconButton, Radio, choiceRowClass } from '../components/controls.jsx'
import { FileUpload } from '../components/FileUpload.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { HowThisWorks } from '../components/HowThisWorks.jsx'
import { EmptyState, LoadFailed, Loading, Skeleton, SkeletonRows } from '../components/states.jsx'
import { ErrorMessage, FieldError, PrimaryButton, TextLink, inputClass } from '../components/ui.jsx'
import { UndoNotice, useUndo } from '../components/UndoNotice.jsx'
import {
  CAREER_HELP,
  CAREER_LABEL,
  CHOOSE_FILE,
  FILE_HELP,
  FILE_LABEL,
  HEADING,
  INTRO,
  JOB_DELETED,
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
  NO_JOB,
  NO_PAST_RUNS,
  NO_TARGET_CAREER,
  PAST_RUNS,
  SUBMIT,
  TOO_LARGE,
  UPLOAD_JOB,
  deleteJobLabel,
  jobOption,
  pastRunLabel,
  LIST_POLL_MS,
  RUN_STATUS,
  COACH_FIRST,
  HOW_IT_WORKS,
} from '../coachingText.js'
import { pollAfter } from '../attention.js'
import { useDraft } from '../drafts.js'
import { useBackground } from '../components/BackgroundWork.jsx'
import { describe } from '../errors.js'
import { CV, CV_SECTIONS } from '../routes.js'
import { SectionSwitch } from '../components/SectionSwitch.jsx'

const panelClass = 'flex max-w-content flex-col gap-6 rounded-card bg-grouped p-6'

// CV coaching (v2 plan 6.11; Decision 98). The student chooses their CV and what to coach it against: a career, a job description
// they keep (pasted or uploaded), or both. Pressing the one button sends the CV as the raw request body, starts the run as a
// background job and opens it; the run's parts arrive there one by one. The file is never kept. There is no grade, score, verdict or
// readiness figure anywhere (FR-05's non-outputs, kept).
export function CvCoaching() {
  const location = useLocation()
  const navigate = useNavigate()
  const { watch } = useBackground()
  const [file, setFile] = useState(null)
  // "Coach my CV for this career" on a recommendation arrives with the career in router state, not in the address; it is only a
  // request to choose it, checked against the active careers once they are loaded.
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  const [careerId, setCareerId] = useState('')
  const [careers, setCareers] = useState({ state: 'loading', items: [], error: null })
  const [jobs, setJobs] = useState({ state: 'loading', items: [], error: null })
  const [jobId, setJobId] = useState('')
  // a pasted job description is kept on the device until it is kept on the platform (T-21)
  const [jobTitle, setJobTitle] = useDraft('coaching.job-title')
  const [jobText, setJobText] = useDraft('coaching.job-text')
  const [jobError, setJobError] = useState(null)
  const [keeping, setKeeping] = useState(false)
  const [uploading, setUploading] = useState(false)
  const [past, setPast] = useState({ state: 'loading', items: [], error: null })
  const [failure, setFailure] = useState(null)
  const [starting, setStarting] = useState(false)
  // a deleted job description goes at once and can be brought back for five seconds (T-11)
  const undo = useUndo({ returnFocus: () => document.getElementById('job-legend') })
  // a file the server would refuse is said beside the field as soon as it is chosen, and never sent (K-12, T-14)
  const tooLarge = file !== null && file.size > MAX_FILE_BYTES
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

  // Each list reads itself, and each can be read again after a failure ("Try again", T-32); a list that arrives after the student has
  // left changes nothing.
  const alive = useRef(true)
  const loadCareers = useCallback(() => {
    setCareers({ state: 'loading', items: [], error: null })
    return listCareers()
      .then((items) => {
        if (!alive.current) {
          return
        }
        setCareers({ state: 'ready', items, error: null })
        if (requestedCareer !== null && items.some((career) => career.careerId === requestedCareer)) {
          setCareerId(requestedCareer)
        }
      })
      .catch((error) => alive.current && setCareers({ state: 'failed', items: [], error: describe(error) }))
  }, [requestedCareer])
  const loadJobs = useCallback(() => {
    setJobs({ state: 'loading', items: [], error: null })
    return listJobDescriptions()
      .then((items) => alive.current && setJobs({ state: 'ready', items, error: null }))
      .catch((error) => alive.current && setJobs({ state: 'failed', items: [], error: describe(error) }))
  }, [])
  const loadPast = useCallback(() => {
    setPast({ state: 'loading', items: [], error: null })
    return listCoachingRuns()
      .then((items) => alive.current && setPast({ state: 'ready', items, error: null }))
      .catch((error) => alive.current && setPast({ state: 'failed', items: [], error: describe(error) }))
  }, [])

  // a run at work shows as "Working" and is read again until it is not, while the tab is shown (T-23)
  useEffect(() => {
    if (past.state !== 'ready' || !past.items.some((run) => run.status === 'RUNNING')) {
      return undefined
    }
    return pollAfter(LIST_POLL_MS, () =>
      listCoachingRuns()
        .then((items) => alive.current && setPast({ state: 'ready', items, error: null }))
        .catch(() => alive.current && setPast((previous) => ({ ...previous }))),
    )
  }, [past])

  useEffect(() => {
    alive.current = true
    loadCareers()
    loadJobs()
    loadPast()
    return () => {
      alive.current = false
    }
  }, [loadCareers, loadJobs, loadPast])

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

  async function uploadJob(chosen) {
    setJobError(null)
    if (chosen.size > MAX_FILE_BYTES) {
      setJobError(TOO_LARGE)
      return
    }
    setUploading(true)
    try {
      added(await uploadJobDescription(chosen, jobTitle.trim() || null))
    } catch (error) {
      setJobError(describe(error))
    } finally {
      setUploading(false)
    }
  }

  function removeJob(job) {
    setJobError(null)
    if (jobId === String(job.jobDescriptionId)) {
      setJobId('')
    }
    undo.remove({
      key: job.jobDescriptionId,
      words: JOB_DELETED,
      commit: () => deleteJobDescription(job.jobDescriptionId),
      onFailed: (error) => setJobError(describe(error)),
    })
  }

  async function onSubmit(event) {
    event.preventDefault()
    if (starting || toStart.check()) {
      return
    }
    // A file the server would refuse is not sent at all (the same 5 MB, the server's own words, already said beside the field).
    if (tooLarge) {
      document.getElementById('cv-file')?.focus()
      return
    }
    setFailure(null)
    setStarting(true)
    try {
      const started = await startCoaching(file, { careerId: careerId || null, jobDescriptionId: jobId || null })
      // the student may leave while it works: the shell tells them, on any screen, when it is ready (T-23)
      watch('coaching', started.coachingRunId)
      navigate(`/cv/${started.coachingRunId}`)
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
        <SectionSwitch label="CV sections" items={CV_SECTIONS} current={CV} />
        <HowThisWorks>
          <p>{HOW_IT_WORKS}</p>
        </HowThisWorks>
      </div>

      <form onSubmit={onSubmit} className={panelClass}>
        <ErrorMessage>{failure}</ErrorMessage>

        <div className="flex flex-col gap-2">
          <label id="cv-file-label" htmlFor="cv-file" className="font-semibold">
            {FILE_LABEL}
          </label>
          <FileUpload
            id="cv-file"
            labelId="cv-file-label"
            accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            file={file}
            onChange={setFile}
            chooseLabel={CHOOSE_FILE}
            disabled={starting}
            {...toStart.field('cv-file', tooLarge ? 'cv-file-too-large cv-file-help' : 'cv-file-help')}
            aria-invalid={tooLarge || toStart.field('cv-file')['aria-invalid']}
          />
          <MissingNote need={toStart} field="cv-file" />
          <FieldError id="cv-file-too-large">{tooLarge ? TOO_LARGE : null}</FieldError>
          <p id="cv-file-help" className="text-text-secondary">
            {FILE_HELP}
          </p>
        </div>

        <div className="flex flex-col gap-2">
          <label id="cv-career-label" htmlFor="cv-career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          <CareerPicker
            id="cv-career"
            labelId="cv-career-label"
            careers={careers.items}
            value={careerId}
            onChange={setCareerId}
            placeholder={NO_TARGET_CAREER}
            noneLabel={NO_TARGET_CAREER}
            disabled={starting || careers.state === 'loading'}
            {...toStart.field('cv-career', 'cv-career-help')}
          />
          <MissingNote need={toStart} field="cv-career" />
          {careers.state === 'loading' && (
            <Loading what={LOADING_CAREERS}>
              <Skeleton className="h-4 w-1/3" />
            </Loading>
          )}
          {careers.state === 'failed' && (
            <LoadFailed what="The list of careers" onRetry={loadCareers}>
              {careers.error}
            </LoadFailed>
          )}
          <p id="cv-career-help" className="text-text-secondary">
            {CAREER_HELP}
          </p>
        </div>

        <fieldset className="flex flex-col gap-4">
          <legend id="job-legend" tabIndex={-1} className="font-semibold">
            {JOB_HEADING}
          </legend>
          <p className="text-text-secondary">{JOB_HELP}</p>
          {jobs.state === 'loading' && (
            <Loading what={LOADING_JOBS}>
              <Skeleton className="h-4 w-1/2" />
            </Loading>
          )}
          {jobs.state === 'failed' && (
            <LoadFailed what="Your job descriptions" onRetry={loadJobs}>
              {jobs.error}
            </LoadFailed>
          )}
          <ul className="flex flex-col gap-2">
            <li>
              <label className={choiceRowClass}>
                <Radio name="job" value="" checked={jobId === ''} onChange={() => setJobId('')} />
                {NO_JOB}
              </label>
            </li>
            {jobs.items.filter((job) => !undo.hides(job.jobDescriptionId)).map((job) => (
              <li key={job.jobDescriptionId} className="flex items-center justify-between gap-2">
                <label className={`${choiceRowClass} grow`}>
                  <Radio
                    name="job"
                    value={job.jobDescriptionId}
                    checked={jobId === String(job.jobDescriptionId)}
                    onChange={() => setJobId(String(job.jobDescriptionId))}
                  />
                  {jobOption(job)}
                </label>
                <IconButton label={deleteJobLabel(job)} icon={TrashIcon} destructive onClick={() => removeJob(job)} />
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
              <Button busy={keeping} disabled={uploading} onClick={keepPasted}>
                {KEEP_JOB}
              </Button>
              <FileUpload
                id="job-file"
                accept=".pdf,.docx,.txt,text/plain,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                onChange={uploadJob}
                busy={uploading}
                disabled={keeping}
                chooseLabel={UPLOAD_JOB}
              />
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
          <Loading what={LOADING_PAST_RUNS}>
            <SkeletonRows rows={2} />
          </Loading>
        )}
        {past.state === 'failed' && (
          <LoadFailed what="Your past coaching" onRetry={loadPast}>
            {past.error}
          </LoadFailed>
        )}
        {/* an empty list ends in the button its words name (T-15): the form above is where coaching begins */}
        {past.state === 'ready' && past.items.length === 0 && (
          <EmptyState
            action={
              <Button
                onClick={() => {
                  const field = document.getElementById('cv-file')
                  field?.scrollIntoView?.({ block: 'center' })
                  field?.focus()
                }}
              >
                {COACH_FIRST}
              </Button>
            }
          >
            {NO_PAST_RUNS}
          </EmptyState>
        )}
        {past.items.length > 0 && (
          <ul className="flex flex-col gap-2">
            {past.items.map((run) => (
              <li key={run.coachingRunId}>
                <TextLink to={`/cv/${run.coachingRunId}`}>
                  {pastRunLabel(run)}
                  <span className="text-text-secondary"> · {RUN_STATUS[run.status] ?? run.status}</span>
                </TextLink>
              </li>
            ))}
          </ul>
        )}
      </section>
      <UndoNotice undo={undo} />
    </div>
  )
}
