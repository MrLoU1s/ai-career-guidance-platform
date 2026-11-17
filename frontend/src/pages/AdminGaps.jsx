import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'

import { getGaps } from '../api.js'
import { ADMIN_CAREERS, ADMIN_GAPS, CONTENT_SECTIONS } from '../adminRoutes.js'
import { GAP_KINDS, formatDate, gapKindLabel } from '../adminText.js'
import { DataList, Meter, PageIntro } from '../components/AdminParts.jsx'
import { SectionSwitch } from '../components/SectionSwitch.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { EmptyState, Loading, LoadFailed, SkeletonRows } from '../components/states.jsx'
import { buttonClass } from '../components/controls.jsx'
import { describe } from '../errors.js'

const SPANS = [
  { value: '7', label: '7 days' },
  { value: '30', label: '30 days' },
  { value: '90', label: '90 days' },
]

/** What each kind asks the administrator to do about it, in one line: the list is a to-do list for the repository. */
const WHAT_TO_DO = {
  NOT_COVERED: 'Write a knowledge-base document for it.',
  UNHELPFUL: 'Check and improve the document the answer leaned on.',
  WEB: 'Consider adding it to the knowledge base so no search is needed.',
  DIRECTION: 'Consider adding this career to the catalogue.',
}

// Decision 154 (the gap log, design record X3): what students needed that the platform did not have, to decide what to add to the knowledge
// base and the careers catalogue next. Each line is a count by kind and topic; the log holds no student and no student text, so there is
// nothing here to identify anyone. It is read-only: the content changes only in the repository, and the other half of Content re-imports it.
export function AdminGaps() {
  const [days, setDays] = useState('7')
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await getGaps(Number(days)))
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [days])

  useEffect(() => {
    load()
  }, [load])

  const groups = data ? Object.keys(GAP_KINDS).map((kind) => ({ kind, rows: data.rows.filter((row) => row.kind === kind) })).filter((group) => group.rows.length > 0) : []

  return (
    <>
      <PageIntro
        title="What students need"
        lead="Where the platform fell short, counted by topic. It holds no student and no student text. Add what is missing in the repository, then re-import."
      />
      <SectionSwitch label="Content" items={CONTENT_SECTIONS} current={ADMIN_GAPS} />

      <div className="flex flex-col gap-2">
        <span className="px-1 text-subhead font-semibold">Period</span>
        <SegmentedControl label="Period" options={SPANS} value={days} onChange={setDays} />
      </div>

      {loadError && <LoadFailed onRetry={load} what="The list">{loadError}</LoadFailed>}
      {!loadError && data === null && (
        <Loading what="Loading…">
          <div className="rounded-card bg-grouped px-4">
            <SkeletonRows rows={4} />
          </div>
        </Loading>
      )}
      {data && (
        <>
          <dl className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
            {Object.keys(GAP_KINDS).map((kind) => (
              <div key={kind} className="flex min-w-0 flex-col gap-2 rounded-card bg-grouped p-4">
                <dt className="text-subhead text-text-secondary">{gapKindLabel(kind)}</dt>
                <dd className="text-title-1 tabular-nums">{data.totals[kind] ?? 0}</dd>
              </div>
            ))}
          </dl>

          {groups.length === 0 && <EmptyState>Nothing was recorded in this period. That is good news, or nobody asked.</EmptyState>}
          {groups.map((group) => {
            const top = Math.max(...group.rows.map((row) => row.total), 1)
            return (
              <section key={group.kind} aria-label={gapKindLabel(group.kind)} className="flex flex-col gap-2">
                <div className="flex flex-col gap-1 px-1">
                  <h2 className="text-title-3">{gapKindLabel(group.kind)}</h2>
                  <p className="text-subhead text-text-secondary">{WHAT_TO_DO[group.kind]}</p>
                </div>
                <DataList label={gapKindLabel(group.kind)}>
                  {group.rows.map((row) => (
                    <li key={`${row.kind}-${row.topic}`} className="flex flex-col gap-2 px-4 py-3 md:flex-row md:items-center md:gap-6">
                      <span className="min-w-0 grow font-semibold wrap-anywhere md:basis-1/2">{row.topic}</span>
                      <div className="flex min-w-0 flex-col gap-2 md:basis-1/2">
                        <div className="flex flex-wrap items-baseline justify-between gap-x-3 text-subhead text-text-secondary">
                          <span>
                            <span className="font-semibold text-text tabular-nums">{row.total}</span> {row.total === 1 ? 'time' : 'times'}
                          </span>
                          <span>
                            on {row.daysSeen} {row.daysSeen === 1 ? 'day' : 'days'} · last {formatDate(row.lastSeen)}
                          </span>
                        </div>
                        <Meter value={row.total} max={top} label={`${row.topic}: ${row.total} ${row.total === 1 ? 'time' : 'times'}`} />
                      </div>
                    </li>
                  ))}
                </DataList>
              </section>
            )
          })}

          <Link to={ADMIN_CAREERS} className={`${buttonClass('secondary')} self-start`}>
            Re-import after you add content
          </Link>
        </>
      )}
    </>
  )
}

