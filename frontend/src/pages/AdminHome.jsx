import { useCallback, useEffect, useState } from 'react'
import { CheckCircle2, ChevronRight, CircleAlert, Clock, Database, Gauge, Mail, PauseCircle, Trash2, UserSearch } from 'lucide-react'
import { Link } from 'react-router'

import { getOverview, setSignUp } from '../api.js'
import { ADMIN_ACCOUNTS, ADMIN_CAREERS, ADMIN_PERSON, ADMIN_USAGE } from '../adminRoutes.js'
import { fullness, tokens } from '../adminText.js'
import { Bars, DataList, Meter, PageIntro, Panel, Tile } from '../components/AdminParts.jsx'
import { Row, RowGroup } from '../components/ListRows.jsx'
import { Switch } from '../components/controls.jsx'
import { Loading, LoadFailed, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage } from '../components/ui.jsx'
import { describe } from '../errors.js'

const weekday = new Intl.DateTimeFormat('en-GB', { weekday: 'short' })
const longDate = new Intl.DateTimeFormat('en-GB', { weekday: 'long', day: 'numeric', month: 'long' })

/** What needs the administrator, in order, each a plain sentence with where to go; an empty list says so. */
export function attention(overview) {
  const items = []
  const { accounts, tokens: used, emails, signUp } = overview
  if (!signUp.open) {
    items.push({ key: 'signup', icon: PauseCircle, title: 'Sign-up is paused', detail: 'Nobody new can join until you open it again. People with accounts still sign in.' })
  }
  const tokenShare = fullness(used.usedToday, used.dailyBudget)
  if (tokenShare.share >= 0.5) {
    items.push({
      key: 'tokens',
      icon: Gauge,
      title: `Tokens are ${tokenShare.share >= 1 ? 'used up' : tokenShare.share >= 0.8 ? 'nearly used up' : 'over half used'} for today`,
      detail: `${tokens(used.usedToday)} of ${tokens(used.dailyBudget)}. See which accounts use the most.`,
      to: ADMIN_USAGE,
    })
  }
  const mailShare = fullness(emails.sentLastDay, emails.limit)
  if (mailShare.share >= 0.5) {
    items.push({
      key: 'emails',
      icon: Mail,
      title: `Account emails are ${mailShare.share >= 1 ? 'used up' : mailShare.share >= 0.8 ? 'nearly used up' : 'over half used'}`,
      detail: `${emails.sentLastDay} of ${emails.limit} in the last 24 hours. New sign-ups and password codes stop at the limit.`,
    })
  }
  if (accounts.waitingForPassword > 0) {
    items.push({
      key: 'waiting',
      icon: Clock,
      title: `${accounts.waitingForPassword} ${accounts.waitingForPassword === 1 ? 'student has' : 'students have'} not chosen a password`,
      detail: 'They started signing up and stopped. Nothing is needed from you.',
      to: `${ADMIN_ACCOUNTS}?show=waiting`,
    })
  }
  if (accounts.pendingDeletion > 0) {
    items.push({
      key: 'deletions',
      icon: Trash2,
      title: `${accounts.pendingDeletion} ${accounts.pendingDeletion === 1 ? 'student' : 'students'} asked to delete their account`,
      detail: 'Each is deleted on its own date. Until then the student can restore it. They are not listed on Accounts.',
    })
  }
  return items
}

// The administrator's first screen (Decision 154's console, redesigned): what needs attention, today's figures with how full each limit is,
// the last seven days, the sign-up switch and the two tools that are not an area of their own. Everything is a count; nothing names a
// student or shows anything a student wrote.
export function AdminHome() {
  const [overview, setOverview] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [switchError, setSwitchError] = useState(null)
  const [switching, setSwitching] = useState(false)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setOverview(await getOverview())
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  async function toggleSignUp(open) {
    setSwitching(true)
    setSwitchError(null)
    try {
      const signUp = await setSignUp(open)
      setOverview((current) => ({ ...current, signUp }))
    } catch (failure) {
      setSwitchError(describe(failure))
    } finally {
      setSwitching(false)
    }
  }

  const items = overview ? attention(overview) : []
  const week = overview?.trend ?? []

  return (
    <>
      <PageIntro title="Overview" lead={`${longDate.format(new Date())}. How TunzaCV is doing today.`} />

      {loadError && <LoadFailed onRetry={load} what="Today's numbers">{loadError}</LoadFailed>}
      {!loadError && overview === null && (
        <Loading what="Loading today's numbers…">
          <SkeletonCard lines={3} />
          <SkeletonCard lines={3} />
        </Loading>
      )}

      {overview && (
        <>
          <section aria-labelledby="attention-title" className="flex flex-col gap-2">
            <h2 id="attention-title" className="px-1 text-subhead font-semibold text-text-secondary">
              Needs your attention
            </h2>
            <DataList label="Needs your attention">
              {items.length === 0 && (
                <li className="flex min-h-(--row-h) items-center gap-3 px-4 py-3">
                  <CheckCircle2 aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
                  <span>Nothing needs your attention. Limits are comfortable and sign-up is open.</span>
                </li>
              )}
              {items.map((item) => {
                const Icon = item.icon
                const body = (
                  <>
                    <Icon aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />
                    <span className="flex min-w-0 grow flex-col">
                      <span className="wrap-anywhere font-semibold">{item.title}</span>
                      <span className="text-subhead text-text-secondary">{item.detail}</span>
                    </span>
                    {item.to && <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-5 shrink-0 text-text-secondary" />}
                  </>
                )
                const rowClass = 'flex min-h-(--row-h) w-full items-center gap-3 px-4 py-3 text-left'
                return (
                  <li key={item.key}>
                    {item.to ? (
                      <Link to={item.to} className={`${rowClass} transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0`}>
                        {body}
                      </Link>
                    ) : (
                      <div className={rowClass}>{body}</div>
                    )}
                  </li>
                )
              })}
            </DataList>
          </section>

          <Panel title="Today" lead="Counted from midnight. The limits start again each day.">
            <div className="grid grid-cols-2 gap-3 xl:grid-cols-4">
              <Tile
                label="Tokens used"
                value={tokens(overview.tokens.usedToday)}
                of={`of ${tokens(overview.tokens.dailyBudget)}`}
                meter={<Meter value={overview.tokens.usedToday} max={overview.tokens.dailyBudget} label="Tokens used today" />}
                note={`${fullness(overview.tokens.usedToday, overview.tokens.dailyBudget).word} · ${overview.tokens.callsToday} calls`}
                to={ADMIN_USAGE}
              />
              <Tile
                label="Account emails"
                value={overview.emails.sentLastDay}
                of={`of ${overview.emails.limit}`}
                meter={<Meter value={overview.emails.sentLastDay} max={overview.emails.limit} label="Account emails in the last 24 hours" />}
                note={`${fullness(overview.emails.sentLastDay, overview.emails.limit).word} · last 24 hours`}
              />
              <Tile label="New accounts" value={overview.accounts.newToday} note={`${overview.accounts.newLast7Days} in the last 7 days`} to={ADMIN_ACCOUNTS} />
              <Tile
                label="Students"
                value={overview.accounts.students}
                note={`${overview.accounts.deactivated} deactivated · ${overview.accounts.waitingForPassword} without a password`}
                to={ADMIN_ACCOUNTS}
              />
            </div>
          </Panel>

          {week.length > 0 && (
            <Panel title="The last 7 days" lead="Today is the dark bar. The dashed line is the day's token allowance.">
              <div className="grid gap-6 md:grid-cols-2">
                <div className="flex flex-col gap-2">
                  <h3 className="text-headline">Tokens used</h3>
                  <Bars
                    caption={`Tokens used each day: ${week.map((day) => `${weekday.format(new Date(`${day.day}T12:00:00`))} ${tokens(day.tokens)}`).join(', ')}`}
                    data={week.map((day) => ({ label: weekday.format(new Date(`${day.day}T12:00:00`)), value: day.tokens, display: tokens(day.tokens) }))}
                    max={overview.tokens.dailyBudget}
                    limit={overview.tokens.dailyBudget}
                  />
                </div>
                <div className="flex flex-col gap-2">
                  <h3 className="text-headline">New student accounts</h3>
                  <Bars
                    caption={`New student accounts each day: ${week.map((day) => `${weekday.format(new Date(`${day.day}T12:00:00`))} ${day.newAccounts}`).join(', ')}`}
                    data={week.map((day) => ({ label: weekday.format(new Date(`${day.day}T12:00:00`)), value: day.newAccounts, display: String(day.newAccounts) }))}
                    max={0}
                  />
                </div>
              </div>
            </Panel>
          )}

          <Panel
            title="Sign-up"
            lead="Close it in a flood. It takes effect on the next request and needs no restart."
          >
            <div className="rounded-card bg-page px-4 py-2">
              <Switch id="sign-up-switch" checked={overview.signUp.open} disabled={switching} onChange={toggleSignUp}>
                <span className="font-semibold">Anyone can create an account</span>
                <span className="block text-subhead text-text-secondary">
                  {overview.signUp.open
                    ? 'Sign-up is open.'
                    : 'Sign-up is paused. People with accounts still sign in. Everyone who tries to join sees the same message.'}
                  {overview.signUp.setHere ? ' Set here, so it overrides the server setting.' : ' This is the server setting.'}
                </span>
              </Switch>
            </div>
            <div aria-live="polite" className="empty:hidden">
              <ErrorMessage>{switchError}</ErrorMessage>
            </div>
          </Panel>

          <RowGroup label="Tools">
            <Row to={ADMIN_PERSON} icon={UserSearch} title="Look up a person" subtitle="Find an account by address, and delete one student's data" />
            <Row to={ADMIN_CAREERS} icon={Database} title="Re-import careers and knowledge base" subtitle="Load the repository copy after a content change" />
          </RowGroup>

          <p className="flex items-center gap-2 px-1 text-footnote text-text-secondary">
            <CircleAlert aria-hidden="true" strokeWidth={1.75} className="size-4 shrink-0" />
            <span>
              Knowledge base {overview.versions.knowledgeBase ?? 'not loaded'} · careers {overview.versions.careers ?? 'not loaded'} · consent version{' '}
              {overview.versions.consent}
            </span>
          </p>
        </>
      )}
    </>
  )
}
