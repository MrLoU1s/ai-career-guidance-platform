import { useCallback, useEffect, useState } from 'react'
import { CircleCheck, Clock, FileClock, ShieldCheck, UserX, UserSearch } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'

import { deactivateAccount, listAccounts, reactivateAccount } from '../api.js'
import { ADMIN_PERSON } from '../adminRoutes.js'
import { DEACTIVATION_REASONS, formatDate } from '../adminText.js'
import { DataList, Initials, PageIntro, Pager, Panel, SearchField, StatusChip } from '../components/AdminParts.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { Sheet, KEEP } from '../components/Sheet.jsx'
import { Button, Radio, choiceRowClass } from '../components/controls.jsx'
import { EmptyState, Loading, LoadFailed, SkeletonRows } from '../components/states.jsx'
import { ErrorMessage, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'

const STATES = [
  { value: 'all', label: 'Everyone' },
  { value: 'active', label: 'Active' },
  { value: 'waiting', label: 'Waiting for password' },
  { value: 'deactivated', label: 'Deactivated' },
]
const KNOWN = new Set(STATES.map((state) => state.value))

/** The words that say where an account stands, as chips: a state said in words with an icon, never in a colour alone. */
function Standing({ account }) {
  if (account.role === 'ADMINISTRATOR') {
    return <StatusChip icon={ShieldCheck}>Administrator</StatusChip>
  }
  return (
    <>
      {!account.active && <StatusChip icon={UserX}>Deactivated</StatusChip>}
      {account.active && !account.passwordSet && <StatusChip icon={Clock}>Waiting for a password</StatusChip>}
      {account.active && account.passwordSet && <StatusChip icon={CircleCheck}>Active</StatusChip>}
      {!account.consentCurrent && (
        <StatusChip icon={FileClock}>Will be asked to agree again (version {account.consentVersion})</StatusChip>
      )}
    </>
  )
}

/** The sheet that asks why before an account is deactivated: a fixed list, one reason kept in the administrator's record. */
function DeactivateSheet({ account, onClose, onDone }) {
  const [reason, setReason] = useState('')
  const [failure, setFailure] = useState(null)

  async function press() {
    if (reason === '') {
      setFailure('Choose a reason first. It is kept in the record of what administrators did.')
      return
    }
    setFailure(null)
    try {
      await onDone(reason)
    } catch (error) {
      setFailure(describe(error))
    }
  }

  return (
    <Sheet
      title={`Deactivate ${account.email}?`}
      onClose={onClose}
      footer={
        <div className="grid grid-cols-2 gap-2">
          <Button onClick={onClose}>{KEEP}</Button>
          <Button kind="destructive-confirm" onClick={press} aria-label={`Confirm deactivating ${account.email}`}>
            Deactivate
          </Button>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        <p className="text-text-secondary">
          They are signed out at once and cannot sign in. Nothing they saved is deleted, and you can reactivate the account whenever you like.
        </p>
        <fieldset className="flex flex-col">
          <legend className="pb-2 font-semibold">Reason for deactivating {account.email}</legend>
          {DEACTIVATION_REASONS.map((choice) => (
            <label key={choice.value} className={choiceRowClass}>
              <Radio name="reason" value={choice.value} checked={reason === choice.value} onChange={() => setReason(choice.value)} />
              {choice.label}
            </label>
          ))}
        </fieldset>
        <div aria-live="polite" className="empty:hidden">
          <ErrorMessage>{failure}</ErrorMessage>
        </div>
      </div>
    </Sheet>
  )
}

// FR-09 / UC-09, screen AS2 (Decision 55, 154), redesigned: who can sign in. Search as you type, narrowed by state; each person is a row with
// their state said in words, whether their consent is current and when they joined. The administrator can deactivate a student (with a
// reason, in a sheet) or reactivate one. There is no form to create an account for someone: a student makes their own and agrees to the
// consent statement themselves. Nothing here shows what a student has done or wrote.
export function AdminAccounts() {
  const [params] = useSearchParams()
  const asked = params.get('show')
  const [text, setText] = useState('')
  const [state, setState] = useState(KNOWN.has(asked) ? asked : 'all')
  const [applied, setApplied] = useState({ q: '', state: KNOWN.has(asked) ? asked : 'all', page: 0 })
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [actionError, setActionError] = useState(null)
  const [done, setDone] = useState('')
  const [deactivating, setDeactivating] = useState(null)
  const [busyId, setBusyId] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await listAccounts(applied))
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [applied])

  useEffect(() => {
    load()
  }, [load])

  // Search as the administrator types (search-fields.md: "start search immediately when a person types"), a moment after the last key
  useEffect(() => {
    const typed = text.trim()
    if (typed === applied.q) {
      return undefined
    }
    const wait = setTimeout(() => setApplied((current) => ({ ...current, q: typed, page: 0 })), 300)
    return () => clearTimeout(wait)
  }, [text, applied.q])

  function show(next) {
    setState(next)
    setApplied((current) => ({ ...current, state: next, page: 0 }))
  }

  function replace(updated) {
    setData((current) => ({ ...current, accounts: current.accounts.map((row) => (row.id === updated.id ? updated : row)) }))
  }

  async function reactivate(account) {
    setBusyId(account.id)
    setActionError(null)
    try {
      replace(await reactivateAccount(account.id))
      setDone(`${account.email} was reactivated.`)
    } catch (failure) {
      setActionError(describe(failure))
    } finally {
      setBusyId(null)
    }
  }

  async function deactivate(reason) {
    const account = deactivating
    replace(await deactivateAccount(account.id, reason))
    setDone(`${account.email} was deactivated.`)
    setDeactivating(null)
  }

  const filtered = applied.q !== '' || applied.state !== 'all'

  return (
    <>
      <PageIntro title="Accounts" lead="Everyone who can sign in. Search by address, and see who needs help signing in.">
        <Link to={ADMIN_PERSON} className={secondaryButtonClass}>
          <UserSearch aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          Look up a person
        </Link>
      </PageIntro>

      <Panel title="Find an account">
        <div className="grid gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,1.4fr)] md:items-start">
          <SearchField label="Search by address" placeholder="Part of an email address" value={text} onChange={setText} />
          <div className="flex flex-col gap-2">
            <span id="accounts-show-label" className="text-subhead font-semibold">
              Show
            </span>
            <SegmentedControl label="Show" options={STATES} value={state} onChange={show} />
          </div>
        </div>
      </Panel>

      <div aria-live="polite" className="empty:hidden">
        {done && <p role="status" className="px-1 text-subhead text-text-secondary">{done}</p>}
        <ErrorMessage>{actionError}</ErrorMessage>
      </div>

      {loadError && <LoadFailed onRetry={load} what="The accounts">{loadError}</LoadFailed>}
      {!loadError && data === null && (
        <Loading what="Loading accounts…">
          <div className="rounded-card bg-grouped px-4">
            <SkeletonRows rows={5} />
          </div>
        </Loading>
      )}
      {data && data.accounts.length === 0 && (
        <EmptyState>{filtered ? 'No account matches. Try fewer letters, or choose Everyone.' : 'There are no accounts yet.'}</EmptyState>
      )}
      {data && data.accounts.length > 0 && (
        <section aria-label="Accounts" className="flex flex-col gap-3">
          <p className="px-1 text-subhead text-text-secondary">
            {data.total} {data.total === 1 ? 'account' : 'accounts'} in all
            {data.pendingDeletion > 0 ? `. ${data.pendingDeletion} waiting to be deleted, which ${data.pendingDeletion === 1 ? 'is' : 'are'} not listed` : ''}.
          </p>
          <DataList label="Accounts">
            {data.accounts.map((account) => (
              <li key={account.id} className="flex flex-wrap items-center gap-x-3 gap-y-2 px-4 py-3 md:flex-nowrap">
                <Initials address={account.email} />
                <div className="flex min-w-0 grow basis-48 flex-col gap-2">
                  <span className="font-semibold break-all">{account.email}</span>
                  <span className="flex flex-wrap items-center gap-2">
                    <Standing account={account} />
                    <span className="text-footnote text-text-secondary">Joined {formatDate(account.createdAt)}</span>
                  </span>
                </div>
                {account.role === 'STUDENT' && !account.active && (
                  <Button disabled={busyId === account.id} onClick={() => reactivate(account)} aria-label={`Reactivate ${account.email}`}>
                    Reactivate
                  </Button>
                )}
                {account.role === 'STUDENT' && account.active && (
                  <Button
                    onClick={() => setDeactivating(account)}
                    aria-label={`Deactivate ${account.email}`}
                  >
                    Deactivate
                  </Button>
                )}
              </li>
            ))}
          </DataList>
          <Pager
            page={data.page}
            pageSize={data.pageSize}
            shown={data.shown}
            matching={data.matching}
            noun="accounts"
            buttonClass={secondaryButtonClass}
            onPage={(page) => setApplied((current) => ({ ...current, page }))}
          />
        </section>
      )}

      {deactivating && <DeactivateSheet account={deactivating} onClose={() => setDeactivating(null)} onDone={deactivate} />}
    </>
  )
}
