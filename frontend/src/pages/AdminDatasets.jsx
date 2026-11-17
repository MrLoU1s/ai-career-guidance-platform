import { useCallback, useEffect, useState } from 'react'
import { CircleAlert, CircleCheck, Database, RefreshCw } from 'lucide-react'

import { getDatasets, importDatasets } from '../api.js'
import {
  APPLIED_TEXT,
  DATASETS_INTRO,
  IMPORTING,
  IMPORT_BUTTON,
  NOTHING_LOADED,
  NO_CHANGE_TEXT,
  RECOMMENDER_NOT_REFRESHED,
  RECOMMENDER_REFRESHED,
  REFUSED_TEXT,
  partLabel,
  updatedLine,
  versionChange,
} from '../adminText.js'
import { ADMIN_CAREERS, CONTENT_SECTIONS } from '../adminRoutes.js'
import { PageIntro, Panel, StatusChip } from '../components/AdminParts.jsx'
import { SectionSwitch } from '../components/SectionSwitch.jsx'
import { Spinner } from '../components/controls.jsx'
import { Loading, LoadFailed, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage, PrimaryButton } from '../components/ui.jsx'
import { describe } from '../errors.js'

// FR-07 and FR-08 / UC-07 and UC-08, screen AS4 (Decision 54; specification Part 5), redesigned as the second half of Content: what is loaded,
// what the repository copy holds, and one button that loads the copy. The careers and the knowledge base are imported as one unit,
// validated in full and applied completely or not at all; the report that comes back is shown once.
//
// There is deliberately nothing here to edit a career or a document, to upload a file, to choose a version, or to read an earlier import:
// data changes only in the repository, with its provenance (Decision 54(b); DR-05, DR-07).
export function AdminDatasets() {
  const [status, setStatus] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [running, setRunning] = useState(false)
  const [report, setReport] = useState(null)
  const [importError, setImportError] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setStatus(await getDatasets())
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  async function reImport() {
    setRunning(true)
    setReport(null)
    setImportError(null)
    try {
      setReport(await importDatasets())
    } catch (failure) {
      // An import already running, or a model server that is down: the server's own words, and nothing was changed.
      setImportError(describe(failure))
    } finally {
      setRunning(false)
    }
    // Whatever happened, what is loaded may have changed: read it again.
    load()
  }

  return (
    <>
      <PageIntro title="Careers and knowledge base" lead={DATASETS_INTRO} />
      <SectionSwitch label="Content" items={CONTENT_SECTIONS} current={ADMIN_CAREERS} />

      {loadError && <LoadFailed onRetry={load} what="The versions">{loadError}</LoadFailed>}
      {!loadError && status === null && (
        <Loading what="Loading the versions…">
          <SkeletonCard lines={3} />
        </Loading>
      )}
      {status && (
        <div className="grid gap-6 lg:grid-cols-2">
          <Block
            title="Careers dataset"
            loaded={status.careers.loadedVersion}
            repository={status.careers.repositoryVersion}
            rows={[
              ['Active careers', status.careers.active],
              ['Retired careers', status.careers.retired],
            ]}
          />
          <Block
            title="Knowledge base"
            loaded={status.knowledgeBase.loadedVersion}
            repository={status.knowledgeBase.repositoryVersion}
            rows={[
              ['Documents', status.knowledgeBase.documents],
              ['Passages', status.knowledgeBase.passages],
            ]}
          />
        </div>
      )}

      <Panel title="Re-import" lead="Loads the repository copy into the platform now, without a restart. Use it after you change a career or a document and pull the change on the server.">
        <PrimaryButton type="button" onClick={reImport} disabled={running} className="self-start">
          <RefreshCw aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          {IMPORT_BUTTON}
        </PrimaryButton>
        <div aria-live="polite" className="flex flex-col gap-4 empty:hidden">
          {running && (
            <p role="status" className="flex items-center gap-3 text-text-secondary">
              <Spinner />
              {IMPORTING}
            </p>
          )}
          <ErrorMessage>{importError}</ErrorMessage>
          {report && <Report report={report} />}
        </div>
      </Panel>
    </>
  )
}

/** A block of figures: the loaded version large, whether the repository copy matches it, then the counts. Nothing to click. */
function Block({ title, loaded, repository, rows }) {
  const upToDate = loaded !== null && loaded === repository
  return (
    <section aria-label={title} className="flex flex-col gap-4 rounded-card bg-grouped p-4 md:p-6">
      <div className="flex flex-col items-start gap-2">
        <h2 className="flex items-center gap-2 text-title-3">
          <Database aria-hidden="true" strokeWidth={1.75} className="size-5 text-text-secondary" />
          {title}
        </h2>
        {loaded !== null &&
          (upToDate ? <StatusChip icon={CircleCheck}>Up to date</StatusChip> : <StatusChip icon={CircleAlert}>The repository copy differs</StatusChip>)}
      </div>
      <dl className="flex flex-col rounded-card bg-page [&>div+div]:border-t [&>div+div]:border-separator">
        <div className="flex items-baseline justify-between gap-4 px-4 py-3">
          <dt className="text-text-secondary">Loaded version</dt>
          <dd className="text-title-3 tabular-nums">{loaded ?? NOTHING_LOADED}</dd>
        </div>
        <div className="flex items-baseline justify-between gap-4 px-4 py-3">
          <dt className="text-text-secondary">Repository copy version</dt>
          <dd className="font-semibold tabular-nums">{repository}</dd>
        </div>
        {rows.map(([term, value]) => (
          <div key={term} className="flex items-baseline justify-between gap-4 px-4 py-3">
            <dt className="text-text-secondary">{term}</dt>
            <dd className="font-semibold tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  )
}

/** The import's report: the outcome in a sentence with an icon, then plain lists of records and field names, never a value. */
function Report({ report }) {
  const { careers, knowledgeBase: knowledge } = report
  const outcome =
    report.outcome === 'REFUSED' ? { icon: CircleAlert, text: REFUSED_TEXT } : report.outcome === 'NO_CHANGE' ? { icon: CircleCheck, text: NO_CHANGE_TEXT } : { icon: CircleCheck, text: APPLIED_TEXT }
  const Icon = outcome.icon
  return (
    <div className="flex flex-col gap-4 rounded-card bg-page p-4">
      <p className="flex items-center gap-3 font-semibold">
        <Icon aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0" />
        {outcome.text}
      </p>
      {report.outcome === 'APPLIED' && (
        <>
          <ReportList
            title="Careers dataset changes"
            lines={[
              `${versionChange(careers.versionBefore, careers.versionAfter)}: ${careers.active} active, ${careers.retired} retired.`,
              careers.added.length > 0 && `Added: ${careers.added.join(', ')}.`,
              Object.keys(careers.updated).length > 0 &&
                `Updated: ${Object.entries(careers.updated)
                  .map(([id, fields]) => updatedLine(id, fields))
                  .join('; ')}.`,
              careers.retiredNow.length > 0 && `Retired: ${careers.retiredNow.join(', ')}.`,
            ]}
          />
          <ReportList
            title="Knowledge base changes"
            lines={[
              `${versionChange(knowledge.versionBefore, knowledge.versionAfter)}: ${knowledge.documents} documents, ${knowledge.passages} passages.`,
              knowledge.documentsAdded.length > 0 && `Documents added: ${knowledge.documentsAdded.join(', ')}.`,
              knowledge.documentsRemoved.length > 0 && `Documents removed: ${knowledge.documentsRemoved.join(', ')}.`,
              knowledge.documentsChanged.length > 0 && `Documents changed: ${knowledge.documentsChanged.join(', ')}.`,
            ]}
          />
          {report.recommenderRefreshed === true && <p>{RECOMMENDER_REFRESHED}</p>}
          {report.recommenderRefreshed === false && <ErrorMessage>{RECOMMENDER_NOT_REFRESHED}</ErrorMessage>}
        </>
      )}
      {report.errors.length > 0 && (
        <section aria-label="Errors">
          <h3 className="pb-2 font-semibold text-text-secondary">Errors</h3>
          <ul className="flex flex-col gap-2">
            {report.errors.map((problem, index) => (
              <li key={index}>{finding(problem)}</li>
            ))}
          </ul>
        </section>
      )}
      {report.warnings.length > 0 && (
        <section aria-label="Warnings">
          <h3 className="pb-2 font-semibold text-text-secondary">Warnings</h3>
          <ul className="flex flex-col gap-2">
            {report.warnings.map((problem, index) => (
              <li key={index}>{finding(problem)}</li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}

/** One finding as a line: which half, the record, the field, and what is wrong, all as the server sent them. */
function finding({ part, record, field, message }) {
  return `${partLabel(part)}: ${record}${field ? ` / ${field}` : ''}: ${message}`
}

function ReportList({ title, lines }) {
  return (
    <section aria-label={title}>
      <h3 className="pb-2 font-semibold text-text-secondary">{title}</h3>
      <ul className="flex flex-col gap-2">
        {lines.filter(Boolean).map((line) => (
          <li key={line}>{line}</li>
        ))}
      </ul>
    </section>
  )
}
