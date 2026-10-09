import { useCallback, useEffect, useState } from 'react'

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
import { ErrorMessage, PrimaryButton, cardClass, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'

// FR-07 and FR-08 / UC-07 and UC-08, screen AS4 (Decision 54; specification Part 5): what is loaded, what the
// repository copy holds, and one button that loads the copy. The careers and the knowledge base are imported as one
// unit, validated in full and applied completely or not at all; the report that comes back is shown once.
//
// There is deliberately nothing here to edit a career or a document, to upload a file, to choose a version, or to
// read an earlier import: data changes only in the repository, with its provenance (Decision 54(b); DR-05, DR-07).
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
      <div className="flex flex-col gap-2">
        <h1 className="text-3xl">Careers data and knowledge base</h1>
        <p className="max-w-3xl text-muted-ink">{DATASETS_INTRO}</p>
      </div>

      {loadError && (
        <div className="flex flex-col items-start gap-4">
          <ErrorMessage>{loadError}</ErrorMessage>
          <button type="button" onClick={load} className={secondaryButtonClass}>
            Try again
          </button>
        </div>
      )}
      {!loadError && status === null && <p className="text-muted-ink">Loading the versions…</p>}
      {status && (
        <div className="grid gap-6 lg:grid-cols-2">
          <Block
            title="Careers dataset"
            rows={[
              ['Loaded version', status.careers.loadedVersion ?? NOTHING_LOADED],
              ['Active careers', status.careers.active],
              ['Retired careers', status.careers.retired],
              ['Repository copy version', status.careers.repositoryVersion],
            ]}
          />
          <Block
            title="Knowledge base"
            rows={[
              ['Loaded version', status.knowledgeBase.loadedVersion ?? NOTHING_LOADED],
              ['Documents', status.knowledgeBase.documents],
              ['Passages', status.knowledgeBase.passages],
              ['Repository copy version', status.knowledgeBase.repositoryVersion],
            ]}
          />
        </div>
      )}

      <section aria-labelledby="import-title" className={cardClass}>
        <h2 id="import-title" className="text-2xl">
          Re-import
        </h2>
        <PrimaryButton type="button" onClick={reImport} disabled={running} className="self-start">
          {IMPORT_BUTTON}
        </PrimaryButton>
        <div aria-live="polite" className="flex flex-col gap-4">
          {running && (
            <p role="status" className="text-muted-ink">
              {IMPORTING}
            </p>
          )}
          <ErrorMessage>{importError}</ErrorMessage>
          {report && <Report report={report} />}
        </div>
      </section>
    </>
  )
}

/** A block of figures: plain terms and values, nothing to click. */
function Block({ title, rows }) {
  return (
    <section aria-label={title} className={cardClass}>
      <h2 className="text-2xl">{title}</h2>
      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2">
        {rows.map(([term, value]) => (
          <div key={term} className="contents">
            <dt className="text-muted-ink">{term}</dt>
            <dd className="font-semibold">{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  )
}

/** The import's report, as plain lists: records and field names only, never a value. */
function Report({ report }) {
  const { careers, knowledgeBase: knowledge } = report
  return (
    <div className="flex flex-col gap-4">
      {report.outcome === 'REFUSED' && <p className="font-semibold">{REFUSED_TEXT}</p>}
      {report.outcome === 'NO_CHANGE' && <p className="font-semibold">{NO_CHANGE_TEXT}</p>}
      {report.outcome === 'APPLIED' && (
        <>
          <p className="font-semibold">{APPLIED_TEXT}</p>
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
          <h3 className="pb-2 font-semibold uppercase tracking-wide text-muted-ink">Errors</h3>
          <ul className="flex flex-col gap-2">
            {report.errors.map((problem, index) => (
              <li key={index}>{finding(problem)}</li>
            ))}
          </ul>
        </section>
      )}
      {report.warnings.length > 0 && (
        <section aria-label="Warnings">
          <h3 className="pb-2 font-semibold uppercase tracking-wide text-muted-ink">Warnings</h3>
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
      <h3 className="pb-2 font-semibold uppercase tracking-wide text-muted-ink">{title}</h3>
      <ul className="flex flex-col gap-2">
        {lines.filter(Boolean).map((line) => (
          <li key={line}>{line}</li>
        ))}
      </ul>
    </section>
  )
}
