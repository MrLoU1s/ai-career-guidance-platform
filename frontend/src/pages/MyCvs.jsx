import { useEffect, useState } from 'react'
import { BookOpen, ChevronRight, FileText, Plus } from 'lucide-react'
import { Link, useNavigate } from 'react-router'

import { createCvVersion, listCareers, listCvVersions } from '../api.js'
import { CareerPicker } from '../components/CareerPicker.jsx'
import { JobDescriptionPicker } from '../components/JobDescriptionPicker.jsx'
import { Button, Radio, Select, choiceRowClass } from '../components/controls.jsx'
import { SectionSwitch } from '../components/SectionSwitch.jsx'
import { Sheet } from '../components/Sheet.jsx'
import { EmptyState, LoadFailed, Loading, SkeletonRows } from '../components/states.jsx'
import { ErrorMessage, PrimaryButton, inputClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { jobLabel } from '../jobLabel.js'
import * as T from '../recordText.js'
import { CV_SECTIONS, MY_CVS, RECORD } from '../routes.js'
import { MODEL_WRITTEN, isDirection } from '../targetText.js'

const edited = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })

/** What a CV is for: the job description it was made for, else the career it is aimed at (Decision 149), or nothing in particular. */
const forWhat = (version) =>
  version.jobTitle ? jobLabel(version.jobTitle) : version.targetTitle ? T.aimedAt(version.targetTitle) : T.CV_FOR_NOTHING

/**
 * My CVs (FR-13; Sprint 8E.5): the CVs the student made from their record, drawn as documents: a page, the CV's name, what it is for and
 * when it changed. One "New CV" button, pinned above the tab bar, opens a short sheet (a name and a job description from the one picker). The
 * record is on You (Sprint 8E.4); one row at the top reaches it. A new CV starts from the entries that fit the advert, from a copy of
 * another CV, or empty (Sprint 8E.7; FR-13 rule 24).
 */
export function MyCvs() {
  const navigate = useNavigate()
  const [versions, setVersions] = useState({ state: 'loading', items: [], error: null })
  const [making, setMaking] = useState(false)

  function load() {
    setVersions({ state: 'loading', items: [], error: null })
    return listCvVersions()
      .then((items) => setVersions({ state: 'ready', items, error: null }))
      .catch((error) => setVersions({ state: 'failed', items: [], error: describe(error) }))
  }

  useEffect(() => {
    load()
  }, [])

  return (
    <div className="flex grow flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="sr-only">{T.VERSIONS_HEADING}</h1>
        <p className="text-text-secondary">{T.VERSIONS_HELP}</p>
        <SectionSwitch label="CV sections" items={CV_SECTIONS} current={MY_CVS} />
      </div>

      {/* the record is on You now; one row opens it */}
      <Link
        to={RECORD}
        className="flex min-h-14 max-w-content items-center gap-3 rounded-card bg-grouped px-4 py-2 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
      >
        <span aria-hidden="true" className="inline-flex size-8 shrink-0 items-center justify-center rounded-control bg-fill text-action">
          <BookOpen strokeWidth={1.75} className="size-[1.125rem]" />
        </span>
        <span className="flex min-w-0 grow flex-col">
          <span>{T.RECORD_HEADING}</span>
          <span className="text-subhead text-text-secondary">{T.RECORD_ROW_HELP}</span>
        </span>
        <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
      </Link>

      <section aria-label={T.VERSIONS_HEADING} className="flex max-w-content flex-col gap-3">
        {versions.state === 'loading' && (
          <Loading what={T.LOADING_VERSIONS}>
            <SkeletonRows rows={2} />
          </Loading>
        )}
        {versions.state === 'failed' && (
          <LoadFailed what="Your CVs" onRetry={load}>
            {versions.error}
          </LoadFailed>
        )}
        {versions.state === 'ready' && versions.items.length === 0 && (
          <EmptyState action={<Button onClick={() => setMaking(true)}>{T.NAME_FIRST_VERSION}</Button>}>{T.NO_VERSIONS}</EmptyState>
        )}
        {versions.items.length > 0 && (
          <ul className="flex flex-col gap-2">
            {versions.items.map((version) => (
              <li key={version.id}>
                <Link
                  to={`/cv/versions/${version.id}`}
                  className="flex min-h-18 items-center gap-3 rounded-card bg-grouped px-4 py-3 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
                >
                  {/* a page: the CV as a document */}
                  <span aria-hidden="true" className="inline-flex h-12 w-10 shrink-0 items-center justify-center rounded-control bg-page text-text-secondary">
                    <FileText strokeWidth={1.5} className="size-6" />
                  </span>
                  <span className="flex min-w-0 grow flex-col">
                    <span className="font-semibold wrap-anywhere">{version.name}</span>
                    <span className="text-subhead text-text-secondary wrap-anywhere">{forWhat(version)}</span>
                    {(version.updatedAt ?? version.createdAt) && (
                      <span className="text-footnote text-text-secondary">{T.editedOn(edited.format(new Date(version.updatedAt ?? version.createdAt)))}</span>
                    )}
                  </span>
                  <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
                </Link>
              </li>
            ))}
          </ul>
        )}
      </section>

      {/* pinned above the tab bar (Sprint 8E.5): the one filled button of the screen is never below the fold */}
      <div className="glass sticky bottom-(--shell-bottom) z-20 mt-auto -mx-4 border-t border-separator bg-page px-4 py-3 md:-mx-6 md:px-6">
        <div className="mx-auto max-w-content">
          <PrimaryButton type="button" className="w-full" onClick={() => setMaking(true)}>
            <Plus aria-hidden="true" strokeWidth={2.2} className="size-[1.125em]" />
            {T.NEW_CV}
          </PrimaryButton>
        </div>
      </div>

      {making && (
        <NewCv
          versions={versions.items}
          onClose={() => setMaking(false)}
          onMade={(made, notice) => navigate(`/cv/versions/${made.id}`, notice ? { state: { notice } } : undefined)}
        />
      )}
    </div>
  )
}

/**
 * The short sheet that makes a CV: its name, a job description from the one picker, and what it starts with. "Entries that fit the
 * advert" are chosen on the server with the local encoder, with no model call; with no job description, or when the encoder is not
 * answering, the CV starts with every entry and the builder says so.
 */
function NewCv({ versions, onClose, onMade }) {
  const [name, setName] = useState('')
  const [job, setJob] = useState('')
  // Decision 149: a career or a direction it is aimed at, from the one picker; the careers are read when the sheet opens
  const [careers, setCareers] = useState([])
  const [target, setTarget] = useState('')
  const [targetTitle, setTargetTitle] = useState(null)
  useEffect(() => {
    let live = true
    listCareers()
      .then((items) => live && setCareers(Array.isArray(items) ? items : []))
      .catch(() => live && setCareers([]))
    return () => {
      live = false
    }
  }, [])
  const fits = Boolean(job || target)
  const [start, setStart] = useState('fit')
  const [copyOf, setCopyOf] = useState('')
  const [failure, setFailure] = useState(null)
  const [saving, setSaving] = useState(false)

  async function make(event) {
    event.preventDefault()
    setFailure(null)
    if (start === 'copy' && !copyOf) {
      setFailure(T.CHOOSE_A_CV)
      return
    }
    setSaving(true)
    try {
      const made = await createCvVersion({
        name,
        jobDescriptionId: job ? Number(job) : null,
        target: target || null,
        start,
        copyOf: start === 'copy' ? Number(copyOf) : null,
      })
      onMade(made, start === 'fit' && fits && made.fitted === false ? T.NOT_FITTED : null)
    } catch (error) {
      setFailure(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
      setSaving(false)
    }
  }

  return (
    <Sheet title={T.NEW_CV} onClose={onClose} initialFocus={() => document.getElementById('version-name')} tall>
      <form onSubmit={make} className="flex flex-col gap-4">
        <label className="flex flex-col gap-1">
          {T.VERSION_NAME}
          <input id="version-name" className={inputClass} value={name} onChange={(e) => setName(e.target.value)} maxLength={80} required />
          <span className="text-subhead text-text-secondary">{T.VERSION_NAME_HELP}</span>
        </label>
        <div className="flex flex-col gap-1">
          <label htmlFor="version-job">{T.VERSION_JOB}</label>
          <JobDescriptionPicker id="version-job" label={T.VERSION_JOB} value={job} onChange={setJob} draftKey="cv" />
        </div>
        <div className="flex flex-col gap-1">
          <label id="version-career-label" htmlFor="version-career">
            {T.VERSION_CAREER}
          </label>
          <CareerPicker
            id="version-career"
            labelId="version-career-label"
            careers={careers}
            value={target}
            onChange={(next, about) => {
              setTarget(next)
              setTargetTitle(about?.title ?? null)
            }}
            directions
            chosenTitle={targetTitle}
            placeholder={T.VERSION_NO_CAREER}
            noneLabel={T.VERSION_NO_CAREER}
            aria-describedby="version-career-help"
          />
          <span id="version-career-help" className="text-subhead text-text-secondary">
            {isDirection(target) ? MODEL_WRITTEN : T.VERSION_CAREER_HELP}
          </span>
        </div>
        <fieldset className="flex flex-col gap-1">
          <legend>{T.START_WITH}</legend>
          <label className={choiceRowClass}>
            <Radio name="start" checked={start === 'fit'} onChange={() => setStart('fit')} />
            <span className="flex min-w-0 flex-col">
              <span>{job ? T.START_FIT : target ? T.START_FIT_CAREER : T.START_ALL}</span>
              <span className="text-subhead text-text-secondary">
                {job ? T.START_FIT_HELP : target ? T.START_FIT_CAREER_HELP : T.START_FIT_NEEDS_JOB}
              </span>
            </span>
          </label>
          {versions.length > 0 && (
            <label className={choiceRowClass}>
              <Radio name="start" checked={start === 'copy'} onChange={() => setStart('copy')} />
              {T.START_COPY}
            </label>
          )}
          {start === 'copy' && (
            <label className="flex flex-col gap-1 pl-8">
              {T.START_COPY_OF}
              <Select value={copyOf} onChange={(e) => setCopyOf(e.target.value)}>
                <option value="">Choose a CV</option>
                {versions.map((version) => (
                  <option key={version.id} value={version.id}>
                    {version.name}
                  </option>
                ))}
              </Select>
            </label>
          )}
          <label className={choiceRowClass}>
            <Radio name="start" checked={start === 'empty'} onChange={() => setStart('empty')} />
            {T.START_EMPTY}
          </label>
        </fieldset>
        <ErrorMessage>{failure}</ErrorMessage>
        <PrimaryButton type="submit" busy={saving} className="self-start">
          {T.MAKE_VERSION}
        </PrimaryButton>
      </form>
    </Sheet>
  )
}
