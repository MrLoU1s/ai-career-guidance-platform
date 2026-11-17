import { useCallback, useEffect, useState } from 'react'

import { getUsage } from '../api.js'
import { USES, tokens, useLabel } from '../adminText.js'
import { ErrorMessage, cardClass, inputClass, secondaryButtonClass } from '../components/ui.jsx'
import { Select } from '../components/controls.jsx'
import { describe } from '../errors.js'

const STACKED_CELL =
  'max-md:flex max-md:justify-between max-md:gap-4 max-md:py-1 max-md:before:content-[attr(data-label)] max-md:before:text-text-secondary'

const PERIODS = [
  { value: 1, label: 'Today' },
  { value: 7, label: 'The last 7 days' },
  { value: 30, label: 'The last 30 days' },
]
const FILTERS = [
  { value: 'all', label: 'Every account' },
  { value: 'used', label: 'Accounts that made calls' },
  { value: 'half', label: "Past half of today's allowance" },
  { value: 'new', label: 'New accounts (under 7 days)' },
  { value: 'deactivated', label: 'Deactivated accounts' },
]
const SORTS = [
  { value: 'today', label: "Today's tokens" },
  { value: 'range', label: "The period's tokens" },
  { value: 'calls', label: 'Calls' },
  { value: 'email', label: 'Address' },
  { value: 'created', label: 'Created' },
]

const START = { q: '', days: 7, use: '', filter: 'all', sort: 'today', dir: 'desc' }

// Decision 154: how many tokens each account used, so the account behind a spike can be found and dealt with. It is counts only: how many
// tokens, in how many calls, for which kind of work. Nothing a student wrote is here, and the model's answers are not either. Accounts since
// deleted fall into one line above the table, because their rows lose their owner by design.
export function AdminUsage() {
  const [form, setForm] = useState(START)
  const [applied, setApplied] = useState({ ...START, page: 0 })
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await getUsage(applied))
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [applied])

  useEffect(() => {
    load()
  }, [load])

  const set = (key) => (event) =>
    setForm((current) => ({ ...current, [key]: key === 'days' ? Number(event.target.value) : event.target.value }))
  const from = data && data.matching > 0 ? data.page * data.pageSize + 1 : 0
  const to = data ? data.page * data.pageSize + data.rows.length : 0

  return (
    <>
      <h1 className="text-title-1">Usage</h1>
      <p className="text-text-secondary">
        Tokens used by each student account. Counts only: nothing a student wrote and nothing the model answered.
      </p>

      <form
        noValidate
        role="search"
        onSubmit={(event) => {
          event.preventDefault()
          setApplied({ ...form, q: form.q.trim(), page: 0 })
        }}
        className={cardClass}
      >
        <h2 className="text-title-2">Choose what to see</h2>
        <div className="grid gap-4 md:grid-cols-2">
          <div className="flex flex-col gap-2">
            <label htmlFor="usage-search" className="font-semibold">
              Part of an address
            </label>
            <input id="usage-search" type="search" autoComplete="off" value={form.q} onChange={set('q')} className={inputClass} />
          </div>
          <div className="flex flex-col gap-2">
            <label htmlFor="usage-days" className="font-semibold">
              Period
            </label>
            <Select id="usage-days" value={form.days} onChange={set('days')}>
              {PERIODS.map((period) => (
                <option key={period.value} value={period.value}>
                  {period.label}
                </option>
              ))}
            </Select>
          </div>
          <div className="flex flex-col gap-2">
            <label htmlFor="usage-use" className="font-semibold">
              Kind of work
            </label>
            <Select id="usage-use" value={form.use} onChange={set('use')}>
              <option value="">All kinds</option>
              {USES.map((use) => (
                <option key={use.value} value={use.value}>
                  {use.label}
                </option>
              ))}
            </Select>
          </div>
          <div className="flex flex-col gap-2">
            <label htmlFor="usage-filter" className="font-semibold">
              Show
            </label>
            <Select id="usage-filter" value={form.filter} onChange={set('filter')}>
              {FILTERS.map((filter) => (
                <option key={filter.value} value={filter.value}>
                  {filter.label}
                </option>
              ))}
            </Select>
          </div>
          <div className="flex flex-col gap-2">
            <label htmlFor="usage-sort" className="font-semibold">
              Sort by
            </label>
            <Select id="usage-sort" value={form.sort} onChange={set('sort')}>
              {SORTS.map((sort) => (
                <option key={sort.value} value={sort.value}>
                  {sort.label}
                </option>
              ))}
            </Select>
          </div>
          <div className="flex flex-col gap-2">
            <label htmlFor="usage-dir" className="font-semibold">
              Order
            </label>
            <Select id="usage-dir" value={form.dir} onChange={set('dir')}>
              <option value="desc">Highest first</option>
              <option value="asc">Lowest first</option>
            </Select>
          </div>
        </div>
        <button type="submit" className={`${secondaryButtonClass} self-start`}>
          Show usage
        </button>
      </form>

      <section aria-labelledby="usage-list-title" className={cardClass}>
        <h2 id="usage-list-title" className="text-title-2">
          Accounts
        </h2>
        {loadError && (
          <div className="flex flex-col items-start gap-4">
            <ErrorMessage>{loadError}</ErrorMessage>
            <button type="button" onClick={load} className={secondaryButtonClass}>
              Try again
            </button>
          </div>
        )}
        {!loadError && data === null && <p className="text-text-secondary">Loading usage…</p>}
        {data && (
          <p className="text-text-secondary">
            Everyone today: {tokens(data.platformToday)} tokens. Each student may use {tokens(data.perStudentBudget)} a day. Calls with no
            account (deleted accounts and background work) in this period: {tokens(data.withoutAnAccount)} tokens.
          </p>
        )}
        {data && data.rows.length === 0 && <p className="text-text-secondary">No account matches.</p>}
        {data && data.rows.length > 0 && (
          <div className="relative overflow-x-auto">
            <table role="table" className="w-full border-collapse text-left md:min-w-reading max-md:block">
              <caption className="pb-3 text-left text-text-secondary max-md:block">
                Showing {from} to {to} of {data.matching} {data.matching === 1 ? 'account' : 'accounts'}.
              </caption>
              <thead role="rowgroup" className="max-md:sr-only">
                <tr role="row" className="border-b border-separator">
                  {['Email', 'Today', `Last ${data.days === 1 ? 'day' : `${data.days} days`}`, 'Calls', 'By kind'].map((heading) => (
                    <th key={heading} role="columnheader" scope="col" className="py-2 pr-4 font-semibold">
                      {heading}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody role="rowgroup" className="max-md:block">
                {data.rows.map((row) => (
                  <tr key={row.userId} role="row" className="border-b border-separator max-md:block max-md:py-3">
                    <td role="cell" className="py-3 pr-4 break-all max-md:block max-md:py-1 max-md:font-semibold">
                      {row.email}
                      {row.isNew && <span className="text-text-secondary"> · New</span>}
                      {!row.active && <span className="text-text-secondary"> · Deactivated</span>}
                    </td>
                    <td role="cell" data-label="Today" className={`py-3 pr-4 tabular-nums ${STACKED_CELL}`}>
                      {tokens(row.today)}
                    </td>
                    <td role="cell" data-label="Period" className={`py-3 pr-4 tabular-nums ${STACKED_CELL}`}>
                      {tokens(row.inRange)}
                    </td>
                    <td role="cell" data-label="Calls" className={`py-3 pr-4 tabular-nums ${STACKED_CELL}`}>
                      {row.calls}
                    </td>
                    <td role="cell" data-label="By kind" className={`py-3 ${STACKED_CELL}`}>
                      <span className="text-right md:text-left">
                        {Object.entries(row.byUse).length === 0
                          ? '—'
                          : Object.entries(row.byUse)
                              .map(([use, count]) => `${useLabel(use)} ${tokens(count)}`)
                              .join(' · ')}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {data && data.matching > data.pageSize && (
          <nav aria-label="Pages of usage" className="flex flex-wrap gap-3">
            <button
              type="button"
              disabled={data.page === 0}
              onClick={() => setApplied((current) => ({ ...current, page: current.page - 1 }))}
              className={secondaryButtonClass}
            >
              Previous page
            </button>
            <button
              type="button"
              disabled={to >= data.matching}
              onClick={() => setApplied((current) => ({ ...current, page: current.page + 1 }))}
              className={secondaryButtonClass}
            >
              Next page
            </button>
          </nav>
        )}
      </section>
    </>
  )
}
