import { useCallback, useEffect, useState } from 'react'

import { listAdminActions } from '../api.js'
import { ACTION_CHOICES, actionLabel, formatWhen, outcomeLabel, reasonLabel } from '../adminText.js'
import { ErrorMessage, cardClass, secondaryButtonClass } from '../components/ui.jsx'
import { Select } from '../components/controls.jsx'
import { describe } from '../errors.js'

const STACKED_CELL =
  'max-md:flex max-md:justify-between max-md:gap-4 max-md:py-1 max-md:before:content-[attr(data-label)] max-md:before:text-text-secondary'

/** What one row adds to its action: the reason a student was deactivated, how an import ended, how many a deletion removed. */
function detail(row) {
  const parts = []
  if (row.reason) {
    parts.push(reasonLabel(row.reason))
  }
  if (row.outcome) {
    parts.push(outcomeLabel(row.outcome))
  }
  if (row.count !== null && row.count !== undefined) {
    parts.push(`${row.count} ${row.count === 1 ? 'account' : 'accounts'}`)
  }
  return parts.join(' · ')
}

// Decision 154: the record of what administrators did, the newest first. A row names the administrator and the account by number, never by
// address, so it stays true after a student is deleted. It is read-only: nothing here changes or removes a row.
export function AdminActions() {
  const [action, setAction] = useState('')
  const [page, setPage] = useState(0)
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await listAdminActions({ action, page }))
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [action, page])

  useEffect(() => {
    load()
  }, [load])

  const from = data && data.matching > 0 ? data.page * data.pageSize + 1 : 0
  const to = data ? data.page * data.pageSize + data.actions.length : 0

  return (
    <>
      <h1 className="text-title-1">Admin actions</h1>
      <p className="text-text-secondary">
        What administrators did, newest first. A row names the administrator and the account by number, never by address.
      </p>
      <section aria-labelledby="actions-title" className={cardClass}>
        <h2 id="actions-title" className="sr-only">
          The record
        </h2>
        <div className="flex max-w-content flex-col gap-2">
          <label htmlFor="action-filter" className="font-semibold">
            Show
          </label>
          <Select
            id="action-filter"
            value={action}
            onChange={(event) => {
              setAction(event.target.value)
              setPage(0)
            }}
          >
            <option value="">Every action</option>
            {ACTION_CHOICES.map((choice) => (
              <option key={choice.value} value={choice.value}>
                {choice.label}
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
        {!loadError && data === null && <p className="text-text-secondary">Loading the record…</p>}
        {data && data.actions.length === 0 && <p className="text-text-secondary">Nothing has been recorded yet.</p>}
        {data && data.actions.length > 0 && (
          <div className="relative overflow-x-auto">
            <table role="table" className="w-full border-collapse text-left md:min-w-reading max-md:block">
              <caption className="pb-3 text-left text-text-secondary max-md:block">
                Showing {from} to {to} of {data.matching}.
              </caption>
              <thead role="rowgroup" className="max-md:sr-only">
                <tr role="row" className="border-b border-separator">
                  {['When', 'What', 'Detail', 'Account', 'Administrator'].map((heading) => (
                    <th key={heading} role="columnheader" scope="col" className="py-2 pr-4 font-semibold">
                      {heading}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody role="rowgroup" className="max-md:block">
                {data.actions.map((row) => (
                  <tr key={row.id} role="row" className="border-b border-separator max-md:block max-md:py-3">
                    <td role="cell" data-label="When" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {formatWhen(row.at)}
                    </td>
                    <td role="cell" data-label="What" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {actionLabel(row.action)}
                    </td>
                    <td role="cell" data-label="Detail" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {detail(row) || '—'}
                    </td>
                    <td role="cell" data-label="Account" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {row.targetId ?? '—'}
                    </td>
                    <td role="cell" data-label="Administrator" className={`py-3 ${STACKED_CELL}`}>
                      {row.adminId}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {data && data.matching > data.pageSize && (
          <nav aria-label="Pages of the record" className="flex flex-wrap gap-3">
            <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} className={secondaryButtonClass}>
              Newer
            </button>
            <button type="button" disabled={to >= data.matching} onClick={() => setPage(page + 1)} className={secondaryButtonClass}>
              Older
            </button>
          </nav>
        )}
      </section>
    </>
  )
}
