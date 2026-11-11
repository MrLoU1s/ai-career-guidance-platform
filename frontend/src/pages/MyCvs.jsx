import { useEffect, useState } from 'react'
import { BookOpen, ChevronRight } from 'lucide-react'
import { Link, useNavigate } from 'react-router'

import { createCvVersion, getRecord, listCvVersions, listJobDescriptions } from '../api.js'
import { Button, Select } from '../components/controls.jsx'
import { SectionSwitch } from '../components/SectionSwitch.jsx'
import { EmptyState, LoadFailed, Loading, SkeletonRows } from '../components/states.jsx'
import { ErrorMessage, PrimaryButton, TextLink, inputClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { jobLabel } from '../jobLabel.js'
import * as T from '../recordText.js'
import { CV_SECTIONS, MY_CVS, RECORD } from '../routes.js'

const panelClass = 'flex max-w-content flex-col gap-4 rounded-card bg-grouped p-6'

/**
 * My CVs (FR-13; Sprint 8E.4): the CVs the student made from their record, one for each job, and the way to make another. It was the
 * foot of the record's page when the record was a section of the CV tab; the record is now a page of You, and this row reaches it. The CV
 * tab's second section is drawn here as the first is (Sprint 8E.5 lays the list out as documents).
 */
export function MyCvs() {
  const navigate = useNavigate()
  const [versions, setVersions] = useState({ state: 'loading', items: [], error: null })
  const [jobs, setJobs] = useState([])
  const [name, setName] = useState('')
  const [job, setJob] = useState('')
  const [failure, setFailure] = useState(null)

  function load() {
    setVersions({ state: 'loading', items: [], error: null })
    return listCvVersions()
      .then((items) => setVersions({ state: 'ready', items, error: null }))
      .catch((error) => setVersions({ state: 'failed', items: [], error: describe(error) }))
  }

  useEffect(() => {
    load()
    listJobDescriptions()
      .then(setJobs)
      .catch(() => setJobs([]))
  }, [])

  async function make(event) {
    event.preventDefault()
    setFailure(null)
    try {
      // a new CV holds every entry of the record to begin with; the version's own screen ticks what it keeps
      const record = await getRecord()
      const made = await createCvVersion({
        name,
        jobDescriptionId: job ? Number(job) : null,
        profile: null,
        entries: record.entries.map((entry) => entry.id),
        wording: {},
      })
      navigate(`/cv/versions/${made.id}`)
    } catch (error) {
      setFailure(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null)
    }
  }

  return (
    <div className="flex flex-col gap-6">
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

      <section className={panelClass} aria-labelledby="versions">
        <h2 id="versions" className="text-title-2">
          {T.VERSIONS_HEADING}
        </h2>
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
          <EmptyState
            action={
              <Button
                onClick={() => {
                  const field = document.getElementById('version-name')
                  field?.scrollIntoView?.({ block: 'center' })
                  field?.focus()
                }}
              >
                {T.NAME_FIRST_VERSION}
              </Button>
            }
          >
            {T.NO_VERSIONS}
          </EmptyState>
        )}
        {versions.items.length > 0 && (
          <ul className="flex flex-col gap-2">
            {versions.items.map((version) => (
              <li key={version.id}>
                <TextLink to={`/cv/versions/${version.id}`}>{version.name}</TextLink>
              </li>
            ))}
          </ul>
        )}
        <form onSubmit={make} className="flex flex-col gap-3">
          <label className="flex flex-col gap-1">
            {T.VERSION_NAME}
            <input id="version-name" className={inputClass} value={name} onChange={(e) => setName(e.target.value)} maxLength={80} required />
            <span className="text-subhead">{T.VERSION_NAME_HELP}</span>
          </label>
          <label className="flex flex-col gap-1">
            {T.VERSION_JOB}
            <Select value={job} onChange={(e) => setJob(e.target.value)}>
              <option value="">{T.VERSION_NO_JOB}</option>
              {jobs.map((item) => (
                <option key={item.jobDescriptionId} value={item.jobDescriptionId}>
                  {jobLabel(item.title)}
                </option>
              ))}
            </Select>
          </label>
          <ErrorMessage>{failure}</ErrorMessage>
          <PrimaryButton type="submit" className="self-start">
            {T.MAKE_VERSION}
          </PrimaryButton>
        </form>
      </section>
    </div>
  )
}
