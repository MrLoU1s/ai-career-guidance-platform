import { useCallback, useEffect, useState } from 'react'
import { Database, LogIn, PauseCircle, PlayCircle, ShieldAlert, Trash2, UserCheck, UserPlus, UserSearch, UserX } from 'lucide-react'

import { listAdminActions } from '../api.js'
import { ACTION_CHOICES, actionLabel, outcomeLabel, reasonLabel } from '../adminText.js'
import { PageIntro } from '../components/AdminParts.jsx'
import { Select } from '../components/controls.jsx'
import { EmptyState, Loading, LoadFailed, SkeletonRows } from '../components/states.jsx'
import { secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'

const ICONS = {
  CREATE_ACCOUNT: UserPlus,
  DEACTIVATE: UserX,
  REACTIVATE: UserCheck,
  LOOK_UP: UserSearch,
  DELETE_STUDENT: Trash2,
  PURGE_STUDENTS: Trash2,
  IMPORT_DATASETS: Database,
  SIGN_UP_PAUSED: PauseCircle,
  SIGN_UP_RESUMED: PlayCircle,
  ADMIN_SIGN_IN: LogIn,
  ADMIN_SIGN_IN_FAILED: ShieldAlert,
}

// a failed sign-in's icon is an error: red on the page's colour in a ring, never red on a fill (design-system.md §2.3 rule 1)
const ICON = 'inline-flex size-10 shrink-0 items-center justify-center rounded-full bg-fill text-text-secondary'
const ICON_FAILED = 'inline-flex size-10 shrink-0 items-center justify-center rounded-full border border-danger text-danger'

const time = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit' })
const dayLabel = new Intl.DateTimeFormat('en-GB', { weekday: 'long', day: 'numeric', month: 'long' })

/** "Today", "Yesterday" or "Sunday 16 November": the day a group of rows belongs to. */
function dayOf(iso) {
  const day = new Date(iso)
  const start = (date) => new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()
  const gone = Math.round((start(new Date()) - start(day)) / 86_400_000)
  return gone === 0 ? 'Today' : gone === 1 ? 'Yesterday' : dayLabel.format(day)
}

/** What one row adds to its action: the reason a student was deactivated, how an import ended, how many a deletion removed, which account. */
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
  if (row.targetId !== null && row.targetId !== undefined) {
    parts.push(`Account ${row.targetId}`)
  }
  return parts.join(' · ')
}

// Decision 154: the record of what administrators did, newest first, grouped by day. A row names the administrator and the account by number,
// never by address, so it stays true after a student is deleted. It is read-only: nothing here changes or removes a row.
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

  const days = []
  for (const row of data?.actions ?? []) {
    const label = dayOf(row.at)
    const last = days[days.length - 1]
    if (last && last.label === label) {
      last.rows.push(row)
    } else {
      days.push({ label, rows: [row] })
    }
  }
  const from = data && data.matching > 0 ? data.page * data.pageSize + 1 : 0
  const to = data ? data.page * data.pageSize + data.actions.length : 0

  return (
    <>
      <PageIntro title="Activity" lead="What administrators did, newest first. A row names the administrator and the account by number, never by address." />

      <div className="flex max-w-content flex-col gap-2">
        <label htmlFor="action-filter" className="px-1 text-subhead font-semibold">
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

      {loadError && <LoadFailed onRetry={load} what="The record">{loadError}</LoadFailed>}
      {!loadError && data === null && (
        <Loading what="Loading the record…">
          <div className="rounded-card bg-grouped px-4">
            <SkeletonRows rows={5} />
          </div>
        </Loading>
      )}
      {data && data.actions.length === 0 && <EmptyState>Nothing has been recorded yet. Sign-ins, deactivations and imports appear here.</EmptyState>}
      {days.map((day) => (
        <section key={day.label} aria-label={day.label} className="flex flex-col gap-2">
          <h2 className="px-1 text-subhead font-semibold text-text-secondary">{day.label}</h2>
          <ul className="overflow-hidden rounded-card bg-grouped [&>li+li]:border-t [&>li+li]:border-separator">
            {day.rows.map((row) => {
              const Icon = ICONS[row.action] ?? UserSearch
              const failed = row.action === 'ADMIN_SIGN_IN_FAILED'
              return (
                <li key={row.id} className="flex items-center gap-3 px-4 py-3">
                  <span aria-hidden="true" className={failed ? ICON_FAILED : ICON}>
                    <Icon strokeWidth={1.75} className="size-5" />
                  </span>
                  <span className="flex min-w-0 grow flex-col">
                    <span className={`font-semibold wrap-anywhere ${failed ? 'text-danger' : ''}`}>{actionLabel(row.action)}</span>
                    {detail(row) && <span className="text-subhead text-text-secondary wrap-anywhere">{detail(row)}</span>}
                  </span>
                  <span className="shrink-0 text-subhead text-text-secondary tabular-nums">{time.format(new Date(row.at))}</span>
                </li>
              )
            })}
          </ul>
        </section>
      ))}

      {data && data.matching > 0 && (
        <nav aria-label="Pages of the record" className="flex flex-wrap items-center justify-between gap-3">
          <p className="text-subhead text-text-secondary">
            Showing {from} to {to} of {data.matching}
          </p>
          {data.matching > data.pageSize && (
            <div className="flex gap-2">
              <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} className={secondaryButtonClass}>
                Newer
              </button>
              <button type="button" disabled={to >= data.matching} onClick={() => setPage(page + 1)} className={secondaryButtonClass}>
                Older
              </button>
            </div>
          )}
        </nav>
      )}
    </>
  )
}
