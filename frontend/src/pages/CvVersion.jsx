import { useEffect, useRef, useState } from 'react'
import { AlignLeft, Check, ChevronDown, ChevronUp, CircleCheck, Contact, Info, Plus, UserCheck } from 'lucide-react'
import { useLocation, useNavigate, useParams } from 'react-router'

import {
  coachCvVersion,
  deleteCvVersion,
  downloadCv,
  getAdvertWords,
  getCvVersion,
  getRecord,
  rewriteCvLine,
  saveRecordEntry,
  updateCvVersion,
  updateRecordEntry,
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
import { PenIcon } from '../components/AnimatedIcons.jsx'
import { Checkbox, IconButton, Radio, choiceRowClass } from '../components/controls.jsx'
import { EMPTY_FORM, EntrySheet, formOf } from '../components/EntrySheet.jsx'
import { JobDescriptionPicker } from '../components/JobDescriptionPicker.jsx'
import { KIND_ICONS } from '../components/RecordSections.jsx'
import { cvBlocks, datesLine } from '../cvBlocks.js'
import { advertList, checkLists } from '../cvCheck.js'
import { SegmentedControl, tabId } from '../components/SegmentedControl.jsx'
import { ConfirmSheet } from '../components/Sheet.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { useBackground } from '../components/BackgroundWork.jsx'
import { describe } from '../errors.js'
import { AUTOSAVE_MS, clearDraft, readDraft, sameValue, useDraft, writeDraft } from '../drafts.js'
import * as T from '../recordText.js'
import { MODEL_WRITTEN } from '../targetText.js'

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

// the four parts of a CV, one at a time (T-09; Check is Sprint 8E.7's)
const VIEWS = [
  { value: 'contents', label: T.VIEW_CONTENTS },
  { value: 'preview', label: T.VIEW_PREVIEW },
  { value: 'check', label: T.VIEW_CHECK },
  { value: 'download', label: T.VIEW_DOWNLOAD },
]

// the record's kinds in the order a CV is read; contact and profile stand before them and referees after (FR-13 rule 21)
const RECORD_KINDS = ['education', 'work', 'project', 'activity', 'certification', 'skill']

/** An entry's quiet line in the builder: where it was and when. */
const quietLine = (entry) => [entry.organisation, entry.location, datesLine(entry)].filter(Boolean).join(' · ')
const VIEW_PREFIX = 'cv-view'
const panelOf = (value) => `cv-panel-${value}`

const BLOCK_CLASS = {
  NAME: 'text-title-3',
  CONTACT: 'text-subhead',
  HEADING: 'mt-2 border-b border-print font-semibold',
  ENTRY_TITLE: 'font-semibold',
  ENTRY_DATES: 'text-subhead',
  PARAGRAPH: 'text-subhead',
  BULLET: 'ml-6 list-item list-disc text-subhead',
}

/**
 * The CV as code lays it out (FR-13 rule 26): the same blocks the server makes for the file, drawn on a white sheet in the document's
 * face. It is made on the page from what is ticked, so it changes at once.
 */
function Preview({ blocks }) {
  return (
    <div className="flex flex-col gap-1 rounded-card bg-sheet p-4 font-document text-print" data-testid="cv-preview">
      {blocks.map((block, index) => (
        <p key={index} className={`${BLOCK_CLASS[block.style]} wrap-anywhere`}>
          {block.text}
        </p>
      ))}
    </div>
  )
}

// One CV, as a builder (FR-13 rules 21 to 23; Sprint 8E.7; Decision 137): its sections in the order a CV is read (contact, profile,
// education, work, projects, activities, certificates, skills, referees), each saying how many of the record's entries are in; ticking
// changes Preview at once; "Add here" and the pencil open the entry sheet over the CV; Check lists what to look at, with no score; the
// contact details and referees are sections, kept in this browser only; the download, the notice for projects not built, and coaching.
export function CvVersion() {
  const { versionId } = useParams()
  const navigate = useNavigate()
  const { watch } = useBackground()
  const [loaded, setLoaded] = useState({ state: 'loading', error: null })
  const [all, setAll] = useState([])
  // which sections are open, the entry sheet ({ entry } to change one, { kind } to add), and the advert's words for Check
  const [open, setOpen] = useState(() => new Set())
  const [sheet, setSheet] = useState(null)
  const [advert, setAdvert] = useState({ state: 'idle', words: [] })
  const [name, setName] = useState('')
  const [jobId, setJobId] = useState('')
  const [profile, setProfile] = useState('')
  const [chosen, setChosen] = useState([])
  const [wording, setWording] = useState({})
  const [savedVersion, setSavedVersion] = useState(null)
  // what the screen that made this CV has to say about it (a CV that could not be fitted to its advert), until something else is said
  const location = useLocation()
  const [status, setStatus] = useState(location.state?.notice ?? null)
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
  }, [versionId])

  // the details typed for the file are kept in this browser as they change (FR-13 rule 11 as amended): they are a section now, not a
  // panel at download, and they are sent only in the request that makes the file
  useEffect(() => {
    try {
      window.localStorage.setItem(DETAILS_KEY, JSON.stringify(details))
    } catch {
      // a browser that refuses storage keeps them for this visit only
    }
  }, [details])

  function toggleSection(id) {
    setOpen((current) => {
      const next = new Set(current)
      if (next.has(id)) {
        next.delete(id)
      } else {
        next.add(id)
      }
      return next
    })
  }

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

  /** Moves an entry above the one before it in its own section; the CV's order across sections is the layout's, not the list's. */
  function moveUp(entry) {
    setChosen((current) => {
      const index = current.indexOf(entry.id)
      let before = -1
      for (let i = index - 1; i >= 0; i -= 1) {
        if (byId[current[i]]?.kind === entry.kind) {
          before = i
          break
        }
      }
      if (index < 0 || before < 0) {
        return current
      }
      const copy = [...current]
      copy.splice(index, 1)
      copy.splice(before, 0, entry.id)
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
      setDownloadError(T.NAME_NEEDED_BUILDER)
      return
    }
    setDownloading(true)
    try {
      if (!(await flush())) {
        return
      }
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

  // Check's third list: the advert's own words, read when Check is opened and whenever the saved job description changes
  const checkedJob = savedVersion?.version?.jobDescriptionId ?? null
  useEffect(() => {
    if (view !== 'check' || !checkedJob) {
      return undefined
    }
    let current = true
    setAdvert({ state: 'loading', words: [] })
    getAdvertWords(versionId)
      .then((found) => current && setAdvert({ state: 'ready', words: Array.isArray(found?.words) ? found.words : [] }))
      .catch(() => current && setAdvert({ state: 'failed', words: [] }))
    return () => {
      current = false
    }
  }, [view, checkedJob, versionId])

  // a whole CV asks first, in a sheet (T-11); a failure is said inside the sheet, which stays open
  const [deleting, setDeleting] = useState(false)
  async function remove() {
    await deleteCvVersion(versionId)
    navigate('/cv/mine')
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
  const typed = detailsBody(details)
  const contactFilled = Boolean(details.name.trim()) && Boolean(details.phone.trim()) && Boolean(details.email.trim())
  const lists = checkLists(profile, held, details)
  const included = (kind) => held.filter((entry) => entry.kind === kind)
  const ofKind = (kind) => all.filter((entry) => entry.kind === kind)

  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-title-1 wrap-anywhere">{name}</h1>
      <ErrorMessage>{failure}</ErrorMessage>
      <div aria-live="polite" className="min-h-5 text-subhead text-text-secondary">
        {autosaving ? T.SAVING : status}
      </div>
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
      <div role="tabpanel" id={panelOf(view)} aria-labelledby={tabId(VIEW_PREFIX, view)} className="flex max-w-content flex-col gap-6">
        {view === 'contents' && (
          <>
            <section className="flex flex-col gap-4 rounded-card bg-grouped p-4" aria-labelledby="version-details">
              <h2 id="version-details" className="text-subhead font-semibold text-text-secondary">
                {T.ABOUT_CV}
              </h2>
              <label className="flex flex-col gap-1">
                {T.VERSION_NAME}
                <input className={inputClass} value={name} onChange={(e) => setName(e.target.value)} maxLength={80} />
              </label>
              <div className="flex flex-col gap-1">
                <label htmlFor="version-job">{T.VERSION_JOB}</label>
                <JobDescriptionPicker id="version-job" label={T.VERSION_JOB} value={jobId} onChange={setJobId} draftKey="cv" />
              </div>
              {/* Decision 149: the career or direction it was made for, which its rewordings speak to; a direction says the model wrote it */}
              {savedVersion?.version?.targetTitle && (
                <div className="flex flex-col gap-1">
                  <p className="font-semibold wrap-anywhere">{T.aimedAt(savedVersion.version.targetTitle)}</p>
                  <p className="text-subhead text-text-secondary">
                    {savedVersion.version.targetKind === 'direction' ? MODEL_WRITTEN : T.VERSION_CAREER_HELP}
                  </p>
                </div>
              )}
            </section>

            <section aria-labelledby="builder-sections" className="flex flex-col gap-3">
              <h2 id="builder-sections" className="px-1 text-subhead font-semibold text-text-secondary">
                {T.BUILDER_SECTIONS}
              </h2>
              <ul className="flex flex-col divide-y divide-separator overflow-hidden rounded-card bg-grouped">
                <BuilderSection
                  id="contact"
                  icon={Contact}
                  title={T.SECTION_CONTACT}
                  quiet={contactFilled ? T.CONTACT_FILLED : T.CONTACT_NEEDED}
                  open={open.has('contact')}
                  onToggle={toggleSection}
                >
                  <p className="text-subhead text-text-secondary">{T.CONTACT_HELP}</p>
                  <label className="flex flex-col gap-1">
                    {T.DETAIL_NAME}
                    <input className={inputClass} value={details.name} onChange={setDetail('name')} maxLength={100} autoComplete="name" />
                  </label>
                  <div className="grid gap-3 sm:grid-cols-2">
                    <label className="flex flex-col gap-1">
                      {T.DETAIL_PHONE}
                      <input className={inputClass} value={details.phone} onChange={setDetail('phone')} maxLength={150} type="tel" autoComplete="tel" />
                    </label>
                    <label className="flex flex-col gap-1">
                      {T.DETAIL_EMAIL}
                      <input className={inputClass} value={details.email} onChange={setDetail('email')} maxLength={150} type="email" autoComplete="email" />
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
                  <button type="button" className={`${secondaryButtonClass} self-start`} onClick={forget}>
                    {T.FORGET_DETAILS}
                  </button>
                </BuilderSection>

                <BuilderSection
                  id="profile"
                  icon={AlignLeft}
                  title={T.SECTION_PROFILE}
                  quiet={profile.trim() ? T.PROFILE_WRITTEN : T.PROFILE_OPTIONAL}
                  open={open.has('profile')}
                  onToggle={toggleSection}
                >
                  <label className="flex flex-col gap-1">
                    <span className="sr-only">{T.PROFILE_LABEL}</span>
                    <textarea className={inputClass} rows={4} maxLength={600} value={profile} onChange={(e) => setProfile(e.target.value)} />
                    <span className="text-subhead text-text-secondary">{T.PROFILE_HELP}</span>
                  </label>
                  {savedVersion?.version?.profile && (
                    <button type="button" className={`${secondaryButtonClass} self-start`} onClick={() => reword(null, 0)}>
                      {T.REWORD}
                    </button>
                  )}
                  {rewrite?.entryId === null && <RewriteBox rewrite={rewrite} onUse={useRewrite} onKeep={() => setRewrite(null)} />}
                </BuilderSection>

                {RECORD_KINDS.map((kind) => {
                  const mine = ofKind(kind)
                  const inCv = included(kind)
                  // the entries in this CV first, in its order, then the rest of the record's
                  const rows = [...inCv, ...mine.filter((entry) => !chosen.includes(entry.id))]
                  return (
                    <BuilderSection
                      key={kind}
                      id={kind}
                      icon={KIND_ICONS[kind]}
                      title={T.BUILDER_HEADINGS[kind]}
                      quiet={mine.length === 0 ? T.NOTHING_IN_RECORD : T.inOf(inCv.length, mine.length)}
                      open={open.has(kind)}
                      onToggle={toggleSection}
                    >
                      {mine.length === 0 && <p className="text-subhead text-text-secondary">{T.SECTION_EMPTY}</p>}
                      {kind === 'skill' && mine.length > 0 && (
                        <>
                          <ul className="flex flex-wrap gap-2">
                            {mine.map((entry) => {
                              const on = chosen.includes(entry.id)
                              return (
                                <li key={entry.id}>
                                  <button
                                    type="button"
                                    aria-pressed={on}
                                    onClick={() => toggle(entry.id)}
                                    className={`inline-flex min-h-11 items-center gap-1 rounded-full border px-3 wrap-anywhere ${
                                      on ? 'border-action bg-page font-semibold text-text' : 'border-separator bg-page text-text-secondary'
                                    }`}
                                  >
                                    {on && <Check aria-hidden="true" strokeWidth={2.2} className="size-[1em] text-action" />}
                                    {entry.title}
                                  </button>
                                </li>
                              )
                            })}
                          </ul>
                          <p className="text-subhead text-text-secondary">{T.SKILLS_TAP}</p>
                        </>
                      )}
                      {kind !== 'skill' && rows.length > 0 && (
                        <ul className="flex flex-col divide-y divide-separator border-t border-separator">
                          {rows.map((entry) => {
                            const on = chosen.includes(entry.id)
                            const first = inCv[0]?.id === entry.id
                            return (
                              <li key={entry.id} className="flex flex-col gap-2 py-2">
                                <div className="flex items-start gap-1">
                                  <label className={`${choiceRowClass} grow items-start py-2`}>
                                    <Checkbox checked={on} onChange={() => toggle(entry.id)} aria-label={T.includeEntry(entry.title)} />
                                    <span className="flex min-w-0 flex-col">
                                      <span className="font-semibold wrap-anywhere">{entry.title}</span>
                                      {quietLine(entry) && <span className="text-subhead text-text-secondary wrap-anywhere">{quietLine(entry)}</span>}
                                      {entry.link && <span className="text-footnote text-text-secondary wrap-anywhere">{entry.link}</span>}
                                    </span>
                                  </label>
                                  {on && !first && <IconButton label={T.moveUp(entry.title)} icon={ChevronUp} onClick={() => moveUp(entry)} />}
                                  <IconButton label={T.editEntry(entry.title)} icon={PenIcon} onClick={() => setSheet({ entry: byId[entry.id] })} />
                                </div>
                                {on && wording[String(entry.id)] && (
                                  <p className="text-subhead">
                                    {T.REWORDED}{' '}
                                    <button type="button" className="inline-flex min-h-11 items-center underline" onClick={() => undoWording(entry)}>
                                      {T.UNDO_WORDING}
                                    </button>
                                  </p>
                                )}
                                {on &&
                                  savedVersion?.version?.entries?.includes(entry.id) &&
                                  entry.lines.map((line, index) => (
                                    <div key={index} className="flex flex-col gap-1 pl-8">
                                      <p className="text-subhead wrap-anywhere">• {line}</p>
                                      <button type="button" className={`${secondaryButtonClass} self-start text-subhead`} onClick={() => reword(entry, index)}>
                                        {rewrite?.entryId === entry.id && rewrite?.line === index && rewrite.state === 'loading' ? T.REWORDING : T.REWORD}
                                      </button>
                                      {rewrite?.entryId === entry.id && rewrite?.line === index && (
                                        <RewriteBox rewrite={rewrite} onUse={useRewrite} onKeep={() => setRewrite(null)} />
                                      )}
                                    </div>
                                  ))}
                              </li>
                            )
                          })}
                        </ul>
                      )}
                      <button
                        type="button"
                        onClick={() => setSheet({ kind })}
                        aria-label={T.ADD_TO_SECTION[kind]}
                        className="flex min-h-11 w-full items-center gap-2 border-t border-separator font-semibold text-action active:bg-fill"
                      >
                        <Plus aria-hidden="true" strokeWidth={2.2} className="size-[1.125em]" />
                        {T.ADD_HERE}
                        <span className="font-normal text-subhead text-text-secondary">{T.ADD_HERE_HELP}</span>
                      </button>
                    </BuilderSection>
                  )
                })}

                <BuilderSection
                  id="referees"
                  icon={UserCheck}
                  title={T.SECTION_REFEREES}
                  quiet={details.onRequest ? T.REFEREES_ON_REQUEST : T.REFEREES_NAMED}
                  open={open.has('referees')}
                  onToggle={toggleSection}
                >
                  <fieldset className="flex flex-col gap-2">
                    <legend className="sr-only">{T.REFEREES_LABEL}</legend>
                    <label className={choiceRowClass}>
                      <Radio name="referees" checked={details.onRequest} onChange={() => setDetails((current) => ({ ...current, onRequest: true }))} />
                      {T.REFEREES_ON_REQUEST}
                    </label>
                    <label className={choiceRowClass}>
                      <Radio name="referees" checked={!details.onRequest} onChange={() => setDetails((current) => ({ ...current, onRequest: false }))} />
                      {T.REFEREES_TYPED}
                    </label>
                    <p className="text-subhead text-text-secondary">{T.REFEREES_HELP}</p>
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
                </BuilderSection>
              </ul>
            </section>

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
          </>
        )}

        {view === 'preview' && (
          <section className="flex flex-col gap-3" aria-labelledby="preview">
            <h2 id="preview" className="sr-only">
              {T.PREVIEW_HEADING}
            </h2>
            <p className="text-subhead text-text-secondary">{T.PREVIEW_HELP_BUILDER}</p>
            <Preview
              blocks={cvBlocks(profile, held, {
                name: typed.name || T.PREVIEW_NAME,
                contact: typed.contact.length > 0 ? typed.contact : [T.PREVIEW_CONTACT],
                referees: typed.referees,
              })}
            />
          </section>
        )}

        {view === 'check' && (
          <section className="flex flex-col gap-6" aria-labelledby="check">
            <h2 id="check" className="sr-only">
              {T.VIEW_CHECK}
            </h2>
            <CheckGroup title={T.CHECK_MACHINE} items={lists.machine} />
            <CheckGroup title={T.CHECK_READER} items={lists.reader} />
            <div className="flex flex-col gap-2">
              <h3 className="px-1 text-subhead font-semibold text-text-secondary">{T.CHECK_ADVERT}</h3>
              <div className="flex flex-col gap-3 rounded-card bg-grouped p-4">
                {!jobId && <p className="text-subhead text-text-secondary">{T.CHECK_NO_JOB}</p>}
                {jobId && advert.state === 'failed' && <p className="text-subhead text-text-secondary">{T.CHECK_WORDS_FAILED}</p>}
                {jobId && advert.state === 'ready' && advert.words.length === 0 && (
                  <p className="text-subhead text-text-secondary">{T.CHECK_NO_WORDS}</p>
                )}
                {jobId && advert.state === 'ready' && advert.words.length > 0 && (
                  <>
                    <ul className="flex flex-wrap gap-2">
                      {advertList(advert.words, profile, held).map(({ word, present }) => (
                        <li
                          key={word}
                          className={`inline-flex min-h-8 items-center gap-1 rounded-full border px-3 text-subhead ${
                            present ? 'border-edge bg-page font-semibold text-text' : 'border-separator bg-page text-text-secondary'
                          }`}
                        >
                          {present ? (
                            <Check aria-hidden="true" strokeWidth={2.2} className="size-[1em]" />
                          ) : (
                            <Plus aria-hidden="true" strokeWidth={2.2} className="size-[1em]" />
                          )}
                          {word}
                          <span className="sr-only">: {present ? T.CHECK_PRESENT : T.CHECK_ABSENT}</span>
                        </li>
                      ))}
                    </ul>
                    <p className="text-subhead text-text-secondary">{T.CHECK_ADVERT_HELP}</p>
                  </>
                )}
              </div>
            </div>
          </section>
        )}

        {view === 'download' && (
          <section className={panelClass} aria-labelledby="download">
            <h2 id="download" className="sr-only">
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
            <p className="text-subhead text-text-secondary">{T.DOWNLOAD_HELP_BUILDER}</p>
            <div className="flex flex-wrap gap-2">
              <PrimaryButton type="button" busy={downloading} onClick={() => download('pdf')}>
                {downloading ? T.DOWNLOADING : T.DOWNLOAD_PDF}
              </PrimaryButton>
              <button type="button" className={secondaryButtonClass} disabled={downloading} onClick={() => download('docx')}>
                {T.DOWNLOAD_WORD}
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

      {sheet?.entry && (
        <EntrySheet
          title={T.FORM_EDIT_HEADING}
          kinds={[sheet.entry.kind]}
          editing
          initial={formOf(sheet.entry)}
          onClose={() => setSheet(null)}
          onSave={async (body) => {
            const kept = await updateRecordEntry(sheet.entry.id, body)
            setAll((current) => current.map((entry) => (entry.id === kept.id ? kept : entry)))
          }}
        />
      )}
      {sheet && !sheet.entry && (
        <EntrySheet
          title={T.ADD_TO_SECTION[sheet.kind]}
          kinds={[sheet.kind]}
          draftKey={`cv.new.${sheet.kind}`}
          initial={{ ...EMPTY_FORM, kind: sheet.kind, status: 'built' }}
          addLabel={T.ADD_TO_RECORD_AND_CV}
          onClose={() => setSheet(null)}
          onSave={async (body) => {
            // saved to the record and ticked in this CV in one press (FR-13 rule 22); the CV then saves itself as any change does
            const made = await saveRecordEntry(body, 'form')
            setAll((current) => [...current, made])
            setChosen((current) => [...current, made.id])
            setSheet(null)
          }}
        />
      )}
    </div>
  )
}

/** One section of the builder: a row that says what it is and how much of it is in, and opens in place. */
function BuilderSection({ id, icon: Icon, title, quiet, open, onToggle, children }) {
  const panel = `builder-${id}`
  return (
    <li>
      <h3>
        <button
          type="button"
          aria-expanded={open}
          aria-controls={panel}
          onClick={() => onToggle(id)}
          className="flex min-h-14 w-full items-center gap-3 px-4 py-2 text-left transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
        >
          <span aria-hidden="true" className="inline-flex size-8 shrink-0 items-center justify-center rounded-control bg-fill text-action">
            <Icon strokeWidth={1.75} className="size-[1.125rem]" />
          </span>
          <span className="min-w-0 grow wrap-anywhere">{title}</span>
          <span className="shrink-0 text-subhead tabular-nums text-text-secondary">{quiet}</span>
          <ChevronDown
            aria-hidden="true"
            strokeWidth={1.75}
            className={`size-5 shrink-0 text-text-secondary transition-transform duration-(--duration-fast) ease-standard ${open ? 'rotate-180' : ''}`}
          />
        </button>
      </h3>
      {open && (
        <div id={panel} role="region" aria-label={title} className="flex flex-col gap-3 px-4 pb-3">
          {children}
        </div>
      )}
    </li>
  )
}

/** One of the Check's lists: each item a tick or an "i", its name and one plain line. Never a score. */
function CheckGroup({ title, items }) {
  return (
    <div className="flex flex-col gap-2">
      <h3 className="px-1 text-subhead font-semibold text-text-secondary">{title}</h3>
      <ul className="flex flex-col divide-y divide-separator rounded-card bg-grouped px-4">
        {items.map((item) => (
          <li key={item.title} className="flex items-start gap-3 py-3">
            {item.ok ? (
              <CircleCheck aria-hidden="true" strokeWidth={1.75} className="mt-1 size-5 shrink-0 text-text" />
            ) : (
              <Info aria-hidden="true" strokeWidth={1.75} className="mt-1 size-5 shrink-0 text-text-secondary" />
            )}
            <span className="flex min-w-0 flex-col">
              <span className="font-semibold">
                {item.title}
                <span className="sr-only">: {item.ok ? T.CHECK_OK : T.CHECK_LOOK}</span>
              </span>
              <span className="text-subhead text-text-secondary wrap-anywhere">{item.detail}</span>
            </span>
          </li>
        ))}
      </ul>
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
