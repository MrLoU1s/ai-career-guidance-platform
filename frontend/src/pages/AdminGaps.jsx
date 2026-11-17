import { useCallback, useEffect, useState } from 'react'

import { getGaps } from '../api.js'
import { GAP_KINDS, formatDate, gapKindLabel } from '../adminText.js'
import { ErrorMessage, cardClass, secondaryButtonClass } from '../components/ui.jsx'
import { Select } from '../components/controls.jsx'
import { describe } from '../errors.js'

const STACKED_CELL =
  'max-md:flex max-md:justify-between max-md:gap-4 max-md:py-1 max-md:before:content-[attr(data-label)] max-md:before:text-text-secondary'

const SPANS = [
  { value: 7, label: 'The last 7 days' },
  { value: 30, label: 'The last 30 days' },
  { value: 90, label: 'The last 90 days' },
]

// Decision 154 (the gap log, design record X3): what students needed that the platform did not have, to decide what to add to the knowledge
// base and the careers catalogue next. Each line is a count by kind and topic; the log holds no student and no student text, so there is
// nothing here to identify anyone. It is read-only: the content changes only in the repository.
export function AdminGaps() {
  const [days, setDays] = useState(7)
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await getGaps(days))
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [days])

  useEffect(() => {
    load()
  }, [load])

  return (
    <>
      <h1 className="text-title-1">What students need</h1>
      <p className="text-text-secondary">
        Where the platform fell short, counted by topic. It holds no student and no student text. Add to the knowledge base or the careers
        catalogue in the repository, then re-import.
      </p>
      <section aria-labelledby="gaps-title" className={cardClass}>
        <h2 id="gaps-title" className="sr-only">
          The gaps
        </h2>
        <div className="flex max-w-content flex-col gap-2">
          <label htmlFor="gap-days" className="font-semibold">
            Period
          </label>
          <Select id="gap-days" value={days} onChange={(event) => setDays(Number(event.target.value))}>
            {SPANS.map((span) => (
              <option key={span.value} value={span.value}>
                {span.label}
              </option>
            ))}
          </Select>
        </div>
        {loadError && (
          <div className="flex flex-col items-start gap-4">
            <ErrorMessage>{loadError}</ErrorMessage>
            <button type="button" onClick={load} className={secondaryButtonClass}>
              Try again
            </button>
          </div>
        )}
        {!loadError && data === null && <p className="text-text-secondary">Loading…</p>}
        {data && (
          <>
            <dl className="grid grid-cols-[repeat(auto-fit,minmax(13rem,1fr))] gap-3">
              {Object.keys(GAP_KINDS).map((kind) => (
                <div key={kind} className="flex min-w-0 flex-col gap-1 rounded-card bg-page p-4">
                  <dt className="text-subhead text-text-secondary">{gapKindLabel(kind)}</dt>
                  <dd className="text-title-3 tabular-nums">{data.totals[kind] ?? 0}</dd>
                </div>
              ))}
            </dl>
            {data.rows.length === 0 && <p className="text-text-secondary">Nothing was recorded in this period.</p>}
            {data.rows.length > 0 && (
              <div className="relative overflow-x-auto">
                <table role="table" className="w-full border-collapse text-left md:min-w-reading max-md:block">
                  <thead role="rowgroup" className="max-md:sr-only">
                    <tr role="row" className="border-b border-separator">
                      {['Kind', 'Topic', 'Times', 'On days', 'Last seen'].map((heading) => (
                        <th key={heading} role="columnheader" scope="col" className="py-2 pr-4 font-semibold">
                          {heading}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody role="rowgroup" className="max-md:block">
                    {data.rows.map((row) => (
                      <tr key={`${row.kind}-${row.topic}`} role="row" className="border-b border-separator max-md:block max-md:py-3">
                        <td role="cell" data-label="Kind" className={`py-3 pr-4 ${STACKED_CELL}`}>
                          {gapKindLabel(row.kind)}
                        </td>
                        <td role="cell" data-label="Topic" className={`py-3 pr-4 break-words ${STACKED_CELL}`}>
                          {row.topic}
                        </td>
                        <td role="cell" data-label="Times" className={`py-3 pr-4 tabular-nums ${STACKED_CELL}`}>
                          {row.total}
                        </td>
                        <td role="cell" data-label="On days" className={`py-3 pr-4 tabular-nums ${STACKED_CELL}`}>
                          {row.daysSeen}
                        </td>
                        <td role="cell" data-label="Last seen" className={`py-3 ${STACKED_CELL}`}>
                          {formatDate(row.lastSeen)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
      </section>
    </>
  )
}
