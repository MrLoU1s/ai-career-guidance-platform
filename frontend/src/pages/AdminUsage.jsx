import { useCallback, useEffect, useState } from 'react'
import { Sprout, UserX } from 'lucide-react'

import { getUsage } from '../api.js'
import { USES, tokens, useLabel } from '../adminText.js'
import { DataList, Initials, Labelled, Meter, PageIntro, Pager, Panel, SearchField, StatusChip, Tile } from '../components/AdminParts.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { Disclosure } from '../components/Disclosure.jsx'
import { Select } from '../components/controls.jsx'
import { EmptyState, Loading, LoadFailed, SkeletonRows } from '../components/states.jsx'
import { secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { useWide } from '../wide.js'

const PERIODS = [
  { value: '1', label: 'Today' },
  { value: '7', label: '7 days' },
  { value: '30', label: '30 days' },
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
  { value: 'created', label: 'Newest accounts' },
]
const ORDER = [
  { value: 'desc', label: 'Highest first' },
  { value: 'asc', label: 'Lowest first' },
]

const START = { q: '', days: 7, use: '', filter: 'all', sort: 'today', dir: 'desc', page: 0 }

// Decision 154: how many tokens each account used, so the account behind a spike can be found and dealt with. Counts only: tokens, calls and
// which kind of work. Nothing a student wrote is here, and nor is anything the assistant answered. The list answers as the administrator
// changes a control; there is no button to press. Accounts since deleted fall into one line above the list, because their rows lose their
// owner by design.
export function AdminUsage() {
  const [query, setQuery] = useState(START)
  const [text, setText] = useState('')
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const wide = useWide()

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await getUsage(query))
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [query])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    const typed = text.trim()
    if (typed === query.q) {
      return undefined
    }
    const wait = setTimeout(() => setQuery((current) => ({ ...current, q: typed, page: 0 })), 300)
    return () => clearTimeout(wait)
  }, [text, query.q])

  const change = (key) => (event) => setQuery((current) => ({ ...current, [key]: event.target.value, page: 0 }))
  const periodLabel = query.days === 1 ? 'today' : `in ${query.days} days`

  return (
    <>
      <PageIntro title="Usage" lead="Tokens each student account used. Counts only: never what a student wrote or what the assistant answered." />

      {data && (
        <section aria-label="Totals" className="grid grid-cols-3 gap-3">
          <Tile tone="grouped" label="Everyone today" value={tokens(data.platformToday)} note="Tokens used by all the platform's calls" />
          <Tile tone="grouped" label="Each student may use" value={tokens(data.perStudentBudget)} note="Tokens a day" />
          <Tile tone="grouped" label="Without an account" value={tokens(data.withoutAnAccount)} note={`Deleted accounts and background work, ${periodLabel}`} />
        </section>
      )}

      <Panel title="Find an account">
        <div className="grid gap-4 md:grid-cols-2">
          <SearchField label="Search by address" placeholder="Part of an email address" value={text} onChange={setText} />
          <div className="flex flex-col gap-2">
            <span className="text-subhead font-semibold">Period</span>
            <SegmentedControl
              label="Period"
              options={PERIODS}
              value={String(query.days)}
              onChange={(value) => setQuery((current) => ({ ...current, days: Number(value), page: 0 }))}
            />
          </div>
        </div>
      </Panel>

      <Disclosure
        title="Filter and sort"
        level="h2"
        titleClass="text-headline"
        open={wide}
        status={`${FILTERS.find((filter) => filter.value === query.filter)?.label} · ${
          query.use ? useLabel(query.use) : 'all kinds'
        } · by ${SORTS.find((sort) => sort.value === query.sort)?.label.toLowerCase()}, ${query.dir === 'desc' ? 'highest first' : 'lowest first'}`}
      >
        <div className="grid gap-4 md:grid-cols-2">
          <Labelled label="Show" htmlFor="usage-filter">
            <Select id="usage-filter" value={query.filter} onChange={change('filter')}>
              {FILTERS.map((filter) => (
                <option key={filter.value} value={filter.value}>
                  {filter.label}
                </option>
              ))}
            </Select>
          </Labelled>
          <Labelled label="Kind of work" htmlFor="usage-use">
            <Select id="usage-use" value={query.use} onChange={change('use')}>
              <option value="">All kinds</option>
              {USES.map((use) => (
                <option key={use.value} value={use.value}>
                  {use.label}
                </option>
              ))}
            </Select>
          </Labelled>
          <Labelled label="Sort by" htmlFor="usage-sort">
            <Select id="usage-sort" value={query.sort} onChange={change('sort')}>
              {SORTS.map((sort) => (
                <option key={sort.value} value={sort.value}>
                  {sort.label}
                </option>
              ))}
            </Select>
          </Labelled>
          <div className="flex flex-col gap-2">
            <span className="text-subhead font-semibold">Order</span>
            <SegmentedControl
              label="Order"
              options={ORDER}
              value={query.dir}
              onChange={(value) => setQuery((current) => ({ ...current, dir: value, page: 0 }))}
            />
          </div>
        </div>
      </Disclosure>

      {loadError && <LoadFailed onRetry={load} what="Usage">{loadError}</LoadFailed>}
      {!loadError && data === null && (
        <Loading what="Loading usage…">
          <div className="rounded-card bg-grouped px-4">
            <SkeletonRows rows={5} />
          </div>
        </Loading>
      )}
      {data && data.rows.length === 0 && <EmptyState>No account matches. Try fewer letters, or choose Every account.</EmptyState>}
      {data && data.rows.length > 0 && (
        <section aria-label="Accounts" className="flex flex-col gap-3">
          <DataList label="Usage by account">
            {data.rows.map((row) => {
              const kinds = Object.entries(row.byUse)
              return (
                <li key={row.userId} className="flex flex-col gap-3 px-4 py-3 md:flex-row md:items-center md:gap-6">
                  <div className="flex min-w-0 grow items-center gap-3 md:basis-1/2">
                    <Initials address={row.email} />
                    <div className="flex min-w-0 flex-col gap-2">
                      <span className="font-semibold break-all">{row.email}</span>
                      <span className="flex flex-wrap items-center gap-2">
                        {row.isNew && <StatusChip icon={Sprout}>New</StatusChip>}
                        {!row.active && <StatusChip icon={UserX}>Deactivated</StatusChip>}
                        <span className="text-footnote text-text-secondary">
                          {kinds.length === 0 ? 'No calls in this period' : kinds.map(([use, count]) => `${useLabel(use)} ${tokens(count)}`).join(' · ')}
                        </span>
                      </span>
                    </div>
                  </div>
                  <div className="flex min-w-0 flex-col gap-2 md:basis-1/2">
                    <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                      <span>
                        <span className="font-semibold tabular-nums">{tokens(row.today)}</span>
                        <span className="text-subhead text-text-secondary"> of {tokens(data.perStudentBudget)} today</span>
                      </span>
                      <span className="text-subhead text-text-secondary tabular-nums">
                        {tokens(row.inRange)} {periodLabel} · {row.calls} {row.calls === 1 ? 'call' : 'calls'}
                      </span>
                    </div>
                    <Meter value={row.today} max={data.perStudentBudget} label={`Tokens used today by ${row.email}`} />
                  </div>
                </li>
              )
            })}
          </DataList>
          <Pager
            page={data.page}
            pageSize={data.pageSize}
            shown={data.rows.length}
            matching={data.matching}
            noun="usage"
            buttonClass={secondaryButtonClass}
            onPage={(page) => setQuery((current) => ({ ...current, page }))}
          />
        </section>
      )}
    </>
  )
}
