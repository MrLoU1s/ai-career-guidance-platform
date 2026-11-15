import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { coachCvVersion, listCareers, listCoachingRuns, listCvVersions, startCoaching } from '../api.js'
import { Select } from '../components/controls.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { CHOOSE_A_CV, NO_CVS_YET, USE_MINE, USE_UPLOAD, WHICH_CV } from '../recordText.js'
import { CareerPicker } from '../components/CareerPicker.jsx'
import { useDirectionTarget } from '../components/directionTarget.js'
import { FileUpload } from '../components/FileUpload.jsx'
import { HowThisWorks } from '../components/HowThisWorks.jsx'
import { JobDescriptionPicker } from '../components/JobDescriptionPicker.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { SectionSwitch } from '../components/SectionSwitch.jsx'
import { useHistorySource } from '../components/shell.jsx'
import { LoadFailed, Loading, Skeleton } from '../components/states.jsx'
import { ErrorMessage, FieldError, PrimaryButton } from '../components/ui.jsx'
import {
  CAREER_HELP,
  CAREER_LABEL,
  CHOOSE_FILE,
  COACH_AGAINST,
  COACH_FIRST,
  FILE_HELP,
  FILE_LABEL,
  HEADING,
  HISTORY_OPEN,
  HISTORY_SEARCH,
  HISTORY_SEARCH_PLACEHOLDER,
  HOW_IT_WORKS,
  INTRO,
  JOB_HEADING,
  LIST_POLL_MS,
  LOADING_CAREERS,
  LOADING_PAST_RUNS,
  MAX_FILE_BYTES,
  NEEDS_FILE,
  NEEDS_TARGET,
  NO_PAST_RUNS,
  NO_TARGET_CAREER,
  PAST_RUNS,
  SUBMIT,
  TOO_LARGE,
  YOUR_CV,
  historyNone,
  runQuiet,
  runTitle,
} from '../coachingText.js'
import { pollAfter } from '../attention.js'
import { useBackground } from '../components/BackgroundWork.jsx'
import { describe } from '../errors.js'
import { CV, CV_SECTIONS } from '../routes.js'
import { MODEL_WRITTEN, WRITING_PROFILE, directionTag, isDirection } from '../targetText.js'

const groupClass = 'flex flex-col gap-3 rounded-card bg-grouped p-4'

// CV coaching (v2 plan 6.11; Decision 98; laid out again in Sprint 8E.5). Two short groups: your CV, and what to coach it against (a career,
// a job description they keep, or both), then one button pinned above the tab bar, so it is never below the fold. Pressing it sends the CV
// as the raw request body, starts the run as a background job and opens it; the run's parts arrive there one by one. The file is never
// kept. There is no grade, score, verdict or readiness figure anywhere (FR-05's non-outputs, kept). The past coaching is the tab's history.
export function CvCoaching() {
  const location = useLocation()
  const navigate = useNavigate()
  const { watch } = useBackground()
  const [file, setFile] = useState(null)
  // the CV to coach is a file, or one the student made here (Sprint 8E.7; FR-13 rule 25)
  const [source, setSource] = useState('upload')
  const [versions, setVersions] = useState([])
  const [versionId, setVersionId] = useState('')
  // "Coach my CV for this career" on a recommendation arrives with the career in router state, not in the address; it is only a
  // request to choose it, checked against the active careers once they are loaded.
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  // a direction's "Coach my CV" (Decision 148) arrives as its title; its profile makes it a target (Decision 149)
  const [requestedDirection] = useState(() => location.state?.direction ?? null)
  // the target chosen: a catalogue career's id, or `direction:<id>` with its title beside it
  const [careerId, setCareerId] = useState('')
  const [targetTitle, setTargetTitle] = useState(null)
  const handedOver = useDirectionTarget(requestedDirection, (target, title) => {
    setCareerId(target)
    setTargetTitle(title)
  })
  const [careers, setCareers] = useState({ state: 'loading', items: [], error: null })
  const [jobId, setJobId] = useState('')
  const [past, setPast] = useState({ state: 'loading', items: [], error: null })
  const [failure, setFailure] = useState(null)
  const [starting, setStarting] = useState(false)
  // a file the server would refuse is said beside the field as soon as it is chosen, and never sent (K-12, T-14)
  const tooLarge = file !== null && file.size > MAX_FILE_BYTES
  // what each press needs, said beside its field when pressed without it (T-03)
  const toStart = useMissing([
    { field: 'cv-file', missing: source === 'upload' && file === null, say: NEEDS_FILE },
    { field: 'cv-version', missing: source === 'mine' && versionId === '', say: CHOOSE_A_CV },
    { field: 'cv-career', missing: careerId === '' && jobId === '', say: NEEDS_TARGET },
  ])

  useEffect(() => {
    if (location.state?.careerId !== undefined || location.state?.direction !== undefined) {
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

  // The past coaching is the tab's history (Sprint 8E.2): handed to the shell, which draws it as the drawer on a phone and in the sidebar
  // from 1024 px. It stays there while a run of this tab is open, and goes when the student leaves the tab.
  const historySource = useMemo(
    () => ({
      area: CV,
      title: PAST_RUNS,
      openLabel: HISTORY_OPEN,
      loadingWhat: LOADING_PAST_RUNS,
      failedWhat: 'Your past coaching',
      searchLabel: HISTORY_SEARCH,
      searchPlaceholder: HISTORY_SEARCH_PLACEHOLDER,
      noMatch: historyNone,
      state: past.state,
      error: past.error,
      onRetry: loadPast,
      // an empty list ends in the button its words name (T-15): the form is where coaching begins
      empty: {
        words: NO_PAST_RUNS,
        action: {
          label: COACH_FIRST,
          onClick: () =>
            setTimeout(() => {
              const field = document.getElementById('cv-file')
              field?.scrollIntoView?.({ block: 'center' })
              field?.focus()
            }, 0),
        },
      },
      items: past.items.map((run) => ({
        key: run.coachingRunId,
        to: `/cv/${run.coachingRunId}`,
        title: runTitle(run),
        quiet: runQuiet(run),
        tag: directionTag(run),
        startedAt: run.createdAt,
      })),
    }),
    [past, loadPast],
  )
  useHistorySource(historySource, { keep: true })

  useEffect(() => {
    alive.current = true
    loadCareers()
    loadPast()
    return () => {
      alive.current = false
    }
  }, [loadCareers, loadPast])

  function chooseSource(next) {
    setSource(next)
    if (next === 'mine' && versions.length === 0) {
      listCvVersions()
        .then((found) => setVersions(Array.isArray(found) ? found : []))
        .catch(() => setVersions([]))
    }
  }

  /** A CV made for a job description brings it along, when none is chosen yet. */
  function chooseVersion(id) {
    setVersionId(id)
    const version = versions.find((candidate) => String(candidate.id) === String(id))
    if (version?.jobDescriptionId && jobId === '') {
      setJobId(String(version.jobDescriptionId))
    }
  }

  async function onSubmit(event) {
    event.preventDefault()
    if (starting || toStart.check()) {
      return
    }
    // A file the server would refuse is not sent at all (the same 5 MB, the server's own words, already said beside the field).
    if (source === 'upload' && tooLarge) {
      document.getElementById('cv-file')?.focus()
      return
    }
    setFailure(null)
    setStarting(true)
    try {
      const started =
        source === 'mine'
          ? await coachCvVersion(versionId, careerId || null, jobId || null)
          : await startCoaching(file, { careerId: careerId || null, jobDescriptionId: jobId || null })
      // the student may leave while it works: the shell tells them, on any screen, when it is ready (T-23)
      watch('coaching', started.coachingRunId)
      navigate(`/cv/${started.coachingRunId}`)
    } catch (error) {
      setFailure(describe(error))
      setStarting(false)
    }
  }

  return (
    <form onSubmit={onSubmit} className="flex grow flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="sr-only">{HEADING}</h1>
        <p className="text-text-secondary">{INTRO}</p>
        <SectionSwitch label="CV sections" items={CV_SECTIONS} current={CV} />
        <HowThisWorks>
          <p>{HOW_IT_WORKS}</p>
        </HowThisWorks>
      </div>
      <ErrorMessage>{failure}</ErrorMessage>

      <section className={`${groupClass} max-w-content`}>
        <h2 className="text-subhead font-semibold text-text-secondary">
          {YOUR_CV}
        </h2>
        <SegmentedControl
          label="Where your CV comes from"
          options={[
            { value: 'upload', label: USE_UPLOAD },
            { value: 'mine', label: USE_MINE },
          ]}
          value={source}
          onChange={chooseSource}
        />
        {source === 'mine' && (
          <div className="flex flex-col gap-2">
            {versions.length === 0 ? (
              <p className="text-subhead text-text-secondary">{NO_CVS_YET}</p>
            ) : (
              <>
                <label htmlFor="cv-version" className="font-semibold">
                  {WHICH_CV}
                </label>
                <Select id="cv-version" value={versionId} onChange={(event) => chooseVersion(event.target.value)} {...toStart.field('cv-version')}>
                  <option value="">Choose a CV</option>
                  {versions.map((version) => (
                    <option key={version.id} value={version.id}>
                      {version.name}
                    </option>
                  ))}
                </Select>
              </>
            )}
            <MissingNote need={toStart} field="cv-version" />
          </div>
        )}
        {source === 'upload' && (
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
          <p id="cv-file-help" className="text-subhead text-text-secondary">
            {FILE_HELP}
          </p>
        </div>
        )}
      </section>

      <section className={`${groupClass} max-w-content`}>
        <h2 className="text-subhead font-semibold text-text-secondary">
          {COACH_AGAINST}
        </h2>
        <div className="flex flex-col gap-2">
          <label id="cv-career-label" htmlFor="cv-career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          <CareerPicker
            id="cv-career"
            labelId="cv-career-label"
            careers={careers.items}
            value={careerId}
            onChange={(next, about) => {
              setCareerId(next)
              setTargetTitle(about?.title ?? null)
            }}
            directions
            chosenTitle={targetTitle}
            placeholder={NO_TARGET_CAREER}
            noneLabel={NO_TARGET_CAREER}
            disabled={starting || careers.state === 'loading' || handedOver?.state === 'writing'}
            {...toStart.field('cv-career', 'cv-career-help')}
          />
          <MissingNote need={toStart} field="cv-career" />
          {handedOver?.state === 'writing' && (
            <p role="status" className="text-subhead text-text-secondary">
              {WRITING_PROFILE(handedOver.title)}
            </p>
          )}
          {handedOver?.state === 'failed' && <ErrorMessage>{handedOver.error}</ErrorMessage>}
          {isDirection(careerId) && <p className="text-subhead text-text-secondary">{MODEL_WRITTEN}</p>}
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
          <p id="cv-career-help" className="text-subhead text-text-secondary">
            {CAREER_HELP}
          </p>
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="cv-job" className="font-semibold">
            {JOB_HEADING}
          </label>
          <JobDescriptionPicker id="cv-job" label={JOB_HEADING} value={jobId} onChange={setJobId} draftKey="coaching" disabled={starting} />
        </div>
      </section>

      {/* pinned above the tab bar (Sprint 8E.5): the one filled button of the screen is never below the fold */}
      <div className="glass sticky bottom-(--shell-bottom) z-20 mt-auto -mx-4 border-t border-separator bg-page px-4 py-3 md:-mx-6 md:px-6">
        <div className="mx-auto max-w-content">
          <PrimaryButton type="submit" busy={starting} className="w-full">
            {SUBMIT}
          </PrimaryButton>
        </div>
      </div>
    </form>
  )
}
