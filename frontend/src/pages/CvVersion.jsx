import { useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router'

import {
  coachCvVersion,
  deleteCvVersion,
  downloadCv,
  getCvVersion,
  getRecord,
  listJobDescriptions,
  rewriteCvLine,
  updateCvVersion,
} from '../api.js'
import {
  ErrorMessage,
  Notice,
  PrimaryButton,
  destructiveButtonClass,
  inputClass,
  rowClass,
  secondaryButtonClass,
} from '../components/ui.jsx'
import { Checkbox, Radio, Select, choiceRowClass } from '../components/controls.jsx'
import { SegmentedControl, tabId } from '../components/SegmentedControl.jsx'
import { ConfirmSheet } from '../components/Sheet.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { useBackground } from '../components/BackgroundWork.jsx'
import { describe } from '../errors.js'
import { AUTOSAVE_MS, clearDraft, readDraft, sameValue, useDraft, writeDraft } from '../drafts.js'
import { jobLabel } from '../jobLabel.js'
import * as T from '../recordText.js'
import { EntrySummary } from '../components/EntrySummary.jsx'

const panelClass = 'flex max-w-content flex-col gap-4 rounded-card bg-grouped p-6'


/** A version as the screen edits it. */
const specOf = (version) => ({
  name: version?.name ?? '',
  jobId: version?.jobDescriptionId ? String(version.jobDescriptionId) : '',
  profile: version?.profile ?? '',
  chosen: version?.entries ?? [],
  wording: version?.wording ?? {},
})

/** What was kept on the device, where it still has the right shape; otherwise the server's. */
function restoredSpec(server, kept) {
  const valid =
    kept !== null &&
    typeof kept === 'object' &&
    typeof kept.name === 'string' &&
    typeof kept.jobId === 'string' &&
    typeof kept.profile === 'string' &&
    Array.isArray(kept.chosen) &&
    kept.wording !== null &&
    typeof kept.wording === 'object'
  return valid ? { name: kept.name, jobId: kept.jobId, profile: kept.profile, chosen: kept.chosen, wording: kept.wording } : server
}

// Where the download's details are kept: this browser only (FR-13 rule 11; Decision 108(f)). Never sent anywhere but the file request.
export const DETAILS_KEY = 'careerguidance.cvDetails'
const EMPTY_DETAILS = {
  name: '',
  phone: '',
  email: '',
  town: '',
  link: '',
  onRequest: true,
  referees: [{}, {}],
}

export function loadDetails() {
  try {
    const stored = JSON.parse(window.localStorage.getItem(DETAILS_KEY) ?? 'null')
    return stored && typeof stored === 'object' ? { ...EMPTY_DETAILS, ...stored } : EMPTY_DETAILS
  } catch {
    return EMPTY_DETAILS
  }
}

/** What the file request carries: the name, the contact line's parts and the referees' lines; nothing else. */
export function detailsBody(details) {
  const referees = details.onRequest
    ? []
    : details.referees
        .map((r) => [r.name, r.role, r.contact].map((part) => (part ?? '').trim()).filter(Boolean))
        .filter((r) => r.length > 0)
  return {
    name: details.name.trim(),
    contact: [details.phone, details.email, details.town, details.link].map((part) => part.trim()).filter(Boolean),
    referees,
  }
}

/**
 * The name a downloaded CV is saved under (T-30): the name typed for the file and the CV's own name, "Wanjiru Kamau CV, Graduate Data
 * Analyst.pdf", made on the device from what the student typed, never `cv.pdf` for every CV. A character a file name cannot hold is
 * dropped, and a name that comes out empty is just "CV".
 */
export function cvFileName(person, cvName, format) {
  const clean = (text) => (text ?? '').replace(/[\\/:*?"<>|\u0000-\u001f]/g, ' ').replace(/\s+/g, ' ').trim()
  const owner = clean(person)
  const base = owner ? `${owner} CV` : 'CV'
  const named = clean(cvName)
  const title = (named ? `${base}, ${named}` : base).slice(0, 120).trim()
  return `${title}.${format === 'docx' ? 'docx' : 'pdf'}`
}

// the three parts of a version, one at a time (T-09)
const VIEWS = [
  { value: 'contents', label: T.VIEW_CONTENTS },
  { value: 'preview', label: T.VIEW_PREVIEW },
  { value: 'download', label: T.VIEW_DOWNLOAD },
]
const VIEW_PREFIX = 'cv-view'
const panelOf = (value) => `cv-panel-${value}`

const SECTIONS = [
  ['Education', 'education'],
  ['Work experience', 'work'],
  ['Projects', 'project'],
  ['Activities', 'activity'],
  ['Certifications', 'certification'],
  ['Skills', 'skill'],
]

/** The CV as code will lay it out, with placeholders for the details typed at download. */
function Preview({ profile, entries }) {
  return (
    <div className="flex flex-col gap-2 rounded-card bg-sheet p-4 font-document text-print">
      <p className="text-title-3">{T.PREVIEW_NAME}</p>
      <p className="text-subhead">{T.PREVIEW_CONTACT}</p>
      {profile?.trim() && (
        <>
          <p className="mt-2 border-b border-print font-semibold">Profile</p>
          <p className="text-subhead">{profile}</p>
        </>
      )}
      {SECTIONS.map(([heading, kind]) => {
        const held = entries.filter((entry) => entry.kind === kind)
        if (held.length === 0) {
          return null
        }
        return (
          <div key={kind} className="flex flex-col gap-1">
            <p className="mt-2 border-b border-print font-semibold">{heading}</p>
            {kind === 'skill' ? (
              <p className="text-subhead">{held.map((entry) => entry.title).join(', ')}</p>
            ) : (
              held.map((entry) => <EntrySummary key={entry.id} entry={entry} />)
            )}
          </div>
        )
      })}
    </div>
  )
}

// One CV version (FR-13): its entries chosen and ordered, its profile statement, lines reworded on request, the notice for projects
// not built, the download with the details typed here, and coaching on the result.
export function CvVersion() {
  const { versionId } = useParams()
  const navigate = useNavigate()
  const { watch } = useBackground()
  const [loaded, setLoaded] = useState({ state: 'loading', error: null })
  const [all, setAll] = useState([])
  const [jobs, setJobs] = useState([])
  const [name, setName] = useState('')
  const [jobId, setJobId] = useState('')
  const [profile, setProfile] = useState('')
  const [chosen, setChosen] = useState([])
  const [wording, setWording] = useState({})
  const [savedVersion, setSavedVersion] = useState(null)
  const [status, setStatus] = useState(null)
  const [failure, setFailure] = useState(null)
  const [rewrite, setRewrite] = useState(null)
  // what is typed for the file is kept on the device while the screen is closed and open again (T-21), and goes with the tab
  const [initialDetails] = useState(loadDetails)
  const [details, setDetails] = useDraft('cv.details', { initial: initialDetails })
  const [downloading, setDownloading] = useState(false)
  const [downloadError, setDownloadError] = useState(null)
  const [view, setView] = useState('contents')
  const draftKey = `cv.${versionId}`

  // `restore`: the screen is opening, so what the student typed and had not saved comes back; after a save the server's version is the truth
  async function load(restore = false) {
    try {
      const [version, record] = await Promise.all([getCvVersion(versionId), getRecord()])
      setAll(record.entries)
      const held = specOf(version.version)
      const shown = restore ? restoredSpec(held, readDraft(draftKey)) : held
      setName(shown.name)
      setJobId(shown.jobId)
      setProfile(shown.profile)
      setChosen(shown.chosen)
      setWording(shown.wording)
      setSavedVersion(version)
      setLoaded({ state: 'ready', error: null })
    } catch (error) {
      setLoaded({ state: 'failed', error: describe(error) })
    }
  }

  useEffect(() => {
    load(true)
    listJobDescriptions()
      .then(setJobs)
      .catch(() => setJobs([]))
  }, [versionId])

  // what is on the screen and not yet saved is kept on the device, and goes when the two agree (T-21)
  const shownSpec = { name, jobId, profile, chosen, wording }
  const savedSpec = specOf(savedVersion?.version)
  const unsaved = loaded.state === 'ready' && savedVersion !== null && !sameValue(shownSpec, savedSpec)
  useEffect(() => {
    if (loaded.state !== 'ready' || savedVersion === null) {
      return
    }
    if (unsaved) {
      writeDraft(draftKey, shownSpec)
    } else {
      clearDraft(draftKey)
    }
  })

  // The CV has no Save to forget (T-21; Muiyuro, 2026-11-05): it saves itself a moment after the student stops changing it, with "Saved."
  // in place and without reading the version again, so nothing typed meanwhile is overwritten. A CV with no name is not sent (the server
  // would refuse it), and one the server refused is not sent again until it changes. What acts on the stored CV (coaching it, its file,
  // rewording a line) first sends what has not been sent yet, and stops with the reason if that is refused.
  const refused = useRef(null)
  const [autosaving, setAutosaving] = useState(false)
  const keep = useRef(null)
  useEffect(() => {
    const content = JSON.stringify(shownSpec)
    if (!unsaved || autosaving || name.trim() === '' || refused.current === content) {
      return undefined
    }
    const timer = setTimeout(() => keep.current?.(), AUTOSAVE_MS)
    return () => clearTimeout(timer)
  })
  async function autosave() {
    const sent = shownSpec
    let kept = false
    setAutosaving(true)
    setFailure(null)
    try {
      await updateCvVersion(versionId, spec())
      setSavedVersion((previous) => ({
        ...previous,
        version: {
          ...previous.version,
          name: sent.name,
          jobDescriptionId: sent.jobId ? Number(sent.jobId) : null,
          profile: sent.profile,
          entries: sent.chosen,
          wording: sent.wording,
        },
      }))
      refused.current = null
      kept = true
      setStatus(T.SAVED)
    } catch (error) {
      refused.current = JSON.stringify(sent)
      setFailure(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
    } finally {
      setAutosaving(false)
      // (the value is read by `flush` below)
      lastKept.current = kept
    }
  }
  keep.current = autosave
  const lastKept = useRef(true)
  /** Sends what has not been sent yet before something acts on the stored CV; false (with the reason shown) when that is refused. */
  async function flush() {
    if (!unsaved || name.trim() === '') {
      return true
    }
    await autosave()
    return lastKept.current
  }

  const byId = Object.fromEntries(all.map((entry) => [entry.id, entry]))
  const held = chosen
    .map((id) => byId[id])
    .filter(Boolean)
    .map((entry) => (wording[String(entry.id)] ? { ...entry, lines: wording[String(entry.id)] } : entry))
  const notBuilt = held.filter((entry) => entry.kind === 'project' && entry.status !== 'built')

  function spec(overrides = {}) {
    return {
      name,
      jobDescriptionId: jobId ? Number(jobId) : null,
      profile,
      entries: chosen,
      wording,
      ...overrides,
    }
  }

  async function save(overrides) {
    setFailure(null)
    setStatus(null)
    try {
      await updateCvVersion(versionId, spec(overrides))
      setStatus(T.SAVED)
      await load()
    } catch (error) {
      setFailure(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
    }
  }

  function toggle(id) {
    setChosen((current) => (current.includes(id) ? current.filter((x) => x !== id) : [...current, id]))
  }

  function move(id, step) {
    setChosen((current) => {
      const index = current.indexOf(id)
      const next = index + step
      if (index < 0 || next < 0 || next >= current.length) {
        return current
      }
      const copy = [...current]
      copy.splice(index, 1)
      copy.splice(next, 0, id)
      return copy
    })
  }

  async function reword(entry, line) {
    setRewrite({ entryId: entry?.id ?? null, line, state: 'loading' })
    try {
      if (!(await flush())) {
        setRewrite(null)
        return
      }
      const written = await rewriteCvLine(versionId, entry?.id ?? null, line)
      setRewrite({
        entryId: entry?.id ?? null,
        line,
        state: 'ready',
        ...written,
      })
    } catch (error) {
      setRewrite({
        entryId: entry?.id ?? null,
        line,
        state: 'failed',
        error: describe(error),
      })
    }
  }

  async function useRewrite() {
    if (rewrite.entryId === null) {
      setProfile(rewrite.rewrite)
      await save({ profile: rewrite.rewrite })
    } else {
      const entry = held.find((e) => e.id === rewrite.entryId)
      const lines = [...entry.lines]
      lines[rewrite.line] = rewrite.rewrite
      const next = { ...wording, [String(entry.id)]: lines }
      setWording(next)
      await save({ wording: next })
    }
    setRewrite(null)
  }

  async function undoWording(entry) {
    const next = { ...wording }
    delete next[String(entry.id)]
    setWording(next)
    await save({ wording: next })
  }

  function setDetail(field) {
    return (event) => setDetails((current) => ({ ...current, [field]: event.target.value }))
  }

  function setReferee(index, field) {
    return (event) =>
      setDetails((current) => {
        const referees = current.referees.map((r, i) => (i === index ? { ...r, [field]: event.target.value } : r))
        return { ...current, referees }
      })
  }

  async function download(format) {
    setDownloadError(null)
    if (!details.name.trim()) {
      setDownloadError(T.NAME_NEEDED)
      return
    }
    setDownloading(true)
    try {
      if (!(await flush())) {
        return
      }
      window.localStorage.setItem(DETAILS_KEY, JSON.stringify(details))
      const blob = await downloadCv(versionId, format, detailsBody(details))
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = cvFileName(details.name, name, format)
      link.click()
      URL.revokeObjectURL(url)
    } catch (error) {
      setDownloadError(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
    } finally {
      setDownloading(false)
    }
  }

  function forget() {
    window.localStorage.removeItem(DETAILS_KEY)
    setDetails(EMPTY_DETAILS)
    setStatus(T.FORGOTTEN)
  }

  async function coach() {
    setFailure(null)
    try {
      if (!(await flush())) {
        return
      }
      const started = await coachCvVersion(versionId)
      watch('coaching', started.coachingRunId)
      navigate(`/cv/${started.coachingRunId}`)
    } catch (error) {
      setFailure(describe(error))
    }
  }

  function retry() {
    setLoaded({ state: 'loading', error: null })
    return load(true)
  }

  // a whole CV asks first, in a sheet (T-11); a failure is said inside the sheet, which stays open
  const [deleting, setDeleting] = useState(false)
  async function remove() {
    await deleteCvVersion(versionId)
    navigate('/cv/record')
  }

  // The heading is drawn in every state, at the same place, so the screen always has its one h1 and focus on it survives the load (T-17)
  if (loaded.state === 'loading') {
    return (
      <div className="flex flex-col gap-6">
        <h1 className="text-title-1">{T.LOADING_TITLE}</h1>
        <Loading what={T.LOADING}>
          <SkeletonCard lines={3} />
          <SkeletonCard lines={4} />
        </Loading>
      </div>
    )
  }
  if (loaded.state === 'failed') {
    return (
      <div className="flex flex-col gap-6">
        <h1 className="text-title-1">{T.LOADING_TITLE}</h1>
        <LoadFailed what="This CV" onRetry={retry}>
          {loaded.error}
        </LoadFailed>
      </div>
    )
  }

  const savedJob = savedVersion?.version?.jobDescriptionId ?? null

  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-title-1">{name}</h1>
      <ErrorMessage>{failure}</ErrorMessage>
      <div aria-live="polite">{status && <p>{status}</p>}</div>
      <SegmentedControl
        kind="views"
        label={T.VIEWS_LABEL}
        options={VIEWS}
        value={view}
        onChange={setView}
        idPrefix={VIEW_PREFIX}
        panelId={panelOf}
        className="max-w-content"
      />
      <div role="tabpanel" id={panelOf(view)} aria-labelledby={tabId(VIEW_PREFIX, view)} className="flex flex-col gap-6">
      {view === 'contents' && (
        <>
      <section className={panelClass} aria-labelledby="version-details">
        <h2 id="version-details" className="sr-only">
          {T.VERSION_NAME}
        </h2>
        <label className="flex flex-col gap-1">
          {T.VERSION_NAME}
          <input className={inputClass} value={name} onChange={(e) => setName(e.target.value)} maxLength={80} />
        </label>
        <label className="flex flex-col gap-1">
          {T.VERSION_JOB}
          <Select value={jobId} onChange={(e) => setJobId(e.target.value)}>
            <option value="">{T.VERSION_NO_JOB}</option>
            {jobs.map((job) => (
              <option key={job.jobDescriptionId} value={job.jobDescriptionId}>
                {jobLabel(job.title)}
              </option>
            ))}
          </Select>
        </label>
        <label className="flex flex-col gap-1">
          {T.PROFILE_LABEL}
          <textarea
            className={inputClass}
            rows={3}
            maxLength={600}
            value={profile}
            onChange={(e) => setProfile(e.target.value)}
          />
          <span className="text-subhead">{T.PROFILE_HELP}</span>
        </label>
        {savedVersion?.version?.profile && (
          <button type="button" className={`${secondaryButtonClass} self-start`} onClick={() => reword(null, 0)}>
            {T.REWORD}
          </button>
        )}
        {rewrite?.entryId === null && <RewriteBox rewrite={rewrite} onUse={useRewrite} onKeep={() => setRewrite(null)} />}
      </section>

      <section className={panelClass} aria-labelledby="version-entries">
        <h2 id="version-entries" className="text-title-2">
          {T.ENTRIES_HEADING}
        </h2>
        <p className="text-subhead">{T.ENTRIES_HELP}</p>
        {[...held, ...all.filter((entry) => !chosen.includes(entry.id))].map((entry) => {
          const included = chosen.includes(entry.id)
          return (
            <div key={entry.id} className={rowClass}>
              <label className={choiceRowClass}>
                <Checkbox checked={included} onChange={() => toggle(entry.id)} />
                <span>
                  {T.KIND_OPTIONS[entry.kind]}: {entry.title}
                </span>
              </label>
              {included && (
                <>
                  <div className="flex flex-wrap gap-2">
                    <button type="button" className={secondaryButtonClass} onClick={() => move(entry.id, -1)}>
                      {T.MOVE_UP}
                    </button>
                    <button type="button" className={secondaryButtonClass} onClick={() => move(entry.id, 1)}>
                      {T.MOVE_DOWN}
                    </button>
                  </div>
                  {wording[String(entry.id)] && (
                    <p className="text-subhead">
                      {T.REWORDED}{' '}
                      <button type="button" className="underline" onClick={() => undoWording(entry)}>
                        {T.UNDO_WORDING}
                      </button>
                    </p>
                  )}
                  {savedVersion?.version?.entries?.includes(entry.id) &&
                    entry.lines.map((line, index) => (
                      <div key={index} className="flex flex-col gap-1">
                        <p className="text-subhead">• {line}</p>
                        <button
                          type="button"
                          className={`${secondaryButtonClass} self-start text-subhead`}
                          onClick={() => reword(entry, index)}
                        >
                          {rewrite?.entryId === entry.id && rewrite?.line === index && rewrite.state === 'loading'
                            ? T.REWORDING
                            : T.REWORD}
                        </button>
                        {rewrite?.entryId === entry.id && rewrite?.line === index && (
                          <RewriteBox rewrite={rewrite} onUse={useRewrite} onKeep={() => setRewrite(null)} />
                        )}
                      </div>
                    ))}
                </>
              )}
            </div>
          )
        })}
        <div className="flex flex-wrap gap-2">
          <button type="button" className={destructiveButtonClass} onClick={() => setDeleting(true)}>
            {T.DELETE_VERSION}
          </button>
          {deleting && (
            <ConfirmSheet title={T.DELETE_VERSION_TITLE} confirm={T.DELETE_VERSION} onConfirm={remove} onClose={() => setDeleting(false)}>
              <p>{T.DELETE_VERSION_WARNING}</p>
            </ConfirmSheet>
          )}
        </div>
      </section>
        </>
      )}

      {view === 'preview' && (
      <section className={panelClass} aria-labelledby="preview">
        <h2 id="preview" className="text-title-2">
          {T.PREVIEW_HEADING}
        </h2>
        <p className="text-subhead">{T.PREVIEW_HELP}</p>
        <Preview profile={profile} entries={held} />
      </section>
      )}

      {view === 'download' && (
      <section className={panelClass} aria-labelledby="download">
        <h2 id="download" className="text-title-2">
          {T.DOWNLOAD_HEADING}
        </h2>
        {notBuilt.length > 0 && (
          <Notice>
            <p>{T.NOTICE}</p>
            <p>
              {T.NOTICE_LEAD}
              {notBuilt.map((entry) => entry.title).join('; ')}
            </p>
          </Notice>
        )}
        <p className="text-subhead">{T.DOWNLOAD_HELP}</p>
        <label className="flex flex-col gap-1">
          {T.DETAIL_NAME}
          <input className={inputClass} value={details.name} onChange={setDetail('name')} maxLength={100} autoComplete="name" />
        </label>
        <div className="grid gap-3 sm:grid-cols-2">
          <label className="flex flex-col gap-1">
            {T.DETAIL_PHONE}
            <input
              className={inputClass}
              value={details.phone}
              onChange={setDetail('phone')}
              maxLength={150}
              type="tel"
              autoComplete="tel"
            />
          </label>
          <label className="flex flex-col gap-1">
            {T.DETAIL_EMAIL}
            <input
              className={inputClass}
              value={details.email}
              onChange={setDetail('email')}
              maxLength={150}
              type="email"
              autoComplete="email"
            />
          </label>
          <label className="flex flex-col gap-1">
            {T.DETAIL_TOWN}
            <input className={inputClass} value={details.town} onChange={setDetail('town')} maxLength={150} />
          </label>
          <label className="flex flex-col gap-1">
            {T.DETAIL_LINK}
            <input className={inputClass} value={details.link} onChange={setDetail('link')} maxLength={150} type="url" autoComplete="url" />
          </label>
        </div>
        <fieldset className="flex flex-col gap-2">
          <legend>{T.REFEREES_LABEL}</legend>
          <label className={choiceRowClass}>
            <Radio
              name="referees"
              checked={details.onRequest}
              onChange={() => setDetails((current) => ({ ...current, onRequest: true }))}
            />
            {T.REFEREES_ON_REQUEST}
          </label>
          <label className={choiceRowClass}>
            <Radio
              name="referees"
              checked={!details.onRequest}
              onChange={() => setDetails((current) => ({ ...current, onRequest: false }))}
            />
            {T.REFEREES_TYPED}
          </label>
          {!details.onRequest &&
            details.referees.map((referee, index) => (
              <fieldset key={index} className={rowClass}>
                <legend className="font-semibold">{T.refereeNumber(index + 1)}</legend>
                <label className="flex flex-col gap-1">
                  {T.REFEREE_NAME}
                  <input className={inputClass} value={referee.name ?? ''} onChange={setReferee(index, 'name')} maxLength={150} />
                </label>
                <label className="flex flex-col gap-1">
                  {T.REFEREE_ROLE}
                  <input className={inputClass} value={referee.role ?? ''} onChange={setReferee(index, 'role')} maxLength={150} />
                </label>
                <label className="flex flex-col gap-1">
                  {T.REFEREE_CONTACT}
                  <input className={inputClass} value={referee.contact ?? ''} onChange={setReferee(index, 'contact')} maxLength={150} />
                </label>
              </fieldset>
            ))}
        </fieldset>
        <div className="flex flex-wrap gap-2">
          <PrimaryButton type="button" busy={downloading} onClick={() => download('pdf')}>
            {downloading ? T.DOWNLOADING : T.DOWNLOAD_PDF}
          </PrimaryButton>
          <button type="button" className={secondaryButtonClass} disabled={downloading} onClick={() => download('docx')}>
            {T.DOWNLOAD_WORD}
          </button>
          <button type="button" className={secondaryButtonClass} onClick={forget}>
            {T.FORGET_DETAILS}
          </button>
        </div>
        <ErrorMessage>{downloadError}</ErrorMessage>
      </section>
      )}
      </div>

      <section className={panelClass} aria-labelledby="coach">
        <h2 id="coach" className="text-title-2">
          {T.COACH_HEADING}
        </h2>
        <p className="text-subhead">{T.COACH_HELP}</p>
        {savedJob ? (
          <button type="button" className={`${secondaryButtonClass} self-start`} onClick={coach}>
            {T.COACH_BUTTON}
          </button>
        ) : (
          <p className="text-subhead">{T.COACH_NEEDS_JOB}</p>
        )}
      </section>
    </div>
  )
}

function RewriteBox({ rewrite, onUse, onKeep }) {
  if (rewrite.state === 'loading') {
    return <p className="text-subhead">{T.REWORDING}</p>
  }
  if (rewrite.state === 'failed') {
    return <ErrorMessage>{rewrite.error}</ErrorMessage>
  }
  return (
    <div className="flex flex-col gap-2 border-y border-separator py-3">
      <p className="text-subhead font-semibold">{T.REWRITE_LABEL}</p>
      <p>{rewrite.rewrite}</p>
      {rewrite.adds?.length > 0 && (
        <p className="text-subhead">
          {T.REWRITE_ADDS}
          {rewrite.adds.join(', ')}
          {T.REWRITE_ADDS_AFTER}
        </p>
      )}
      {rewrite.why && <p className="text-subhead">{rewrite.why}</p>}
      <div className="flex flex-wrap gap-2">
        <button type="button" className={secondaryButtonClass} onClick={onUse}>
          {T.USE_REWRITE}
        </button>
        <button type="button" className={secondaryButtonClass} onClick={onKeep}>
          {T.KEEP_MINE}
        </button>
      </div>
    </div>
  )
}
