import { useCallback, useEffect, useState } from 'react'

import { deactivateAccount, listAccounts, reactivateAccount } from '../api.js'
import { DEACTIVATION_REASONS, consentLabel, formatDate, roleLabel, stateOf } from '../adminText.js'
import { ErrorMessage, cardClass, inputClass, secondaryButtonClass } from '../components/ui.jsx'
import { Select } from '../components/controls.jsx'
import { describe } from '../errors.js'

/** A cell that, below the `md` breakpoint, becomes a "label ... value" line; its label is its `data-label`. */
const STACKED_CELL =
  'max-md:flex max-md:justify-between max-md:gap-4 max-md:py-1 max-md:before:content-[attr(data-label)] max-md:before:text-text-secondary'

const STATES = [
  { value: 'all', label: 'Everyone' },
  { value: 'active', label: 'Active' },
  { value: 'waiting', label: 'Waiting for password' },
  { value: 'deactivated', label: 'Deactivated' },
]

// FR-09 / UC-09, screen AS2 (Decision 55, Part 4, as Decision 154 changed it): who can sign in, found by address or by state, a page at a
// time, with what the administrator needs to answer a student ("it will not let me in"): the state, whether the consent is current, and
// when the account was made. One button per student to deactivate, with a reason, or reactivate. There is no form to create an account
// for someone: a student makes their own and agrees to the consent statement themselves. Nothing here shows what a student has done.
export function AdminAccounts() {
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [actionError, setActionError] = useState(null)
  const [busyId, setBusyId] = useState(null)

  const [search, setSearch] = useState('')
  const [state, setState] = useState('all')
  const [applied, setApplied] = useState({ q: '', state: 'all', page: 0 })
  const [choosing, setChoosing] = useState(null)
  const [reason, setReason] = useState('')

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

  function submit(event) {
    event.preventDefault()
    setApplied({ q: search.trim(), state, page: 0 })
  }

  async function change(account, action) {
    setBusyId(account.id)
    setActionError(null)
    try {
      const updated = await action()
      setChoosing(null)
      setReason('')
      setData((current) => ({
        ...current,
        accounts: current.accounts.map((row) => (row.id === updated.id ? updated : row)),
      }))
    } catch (failure) {
      setActionError(describe(failure))
    } finally {
      setBusyId(null)
    }
  }

  const from = data && data.matching > 0 ? data.page * data.pageSize + 1 : 0
  const to = data ? data.page * data.pageSize + data.shown : 0

  return (
    <>
      <h1 className="text-title-1">Accounts</h1>

      <form noValidate onSubmit={submit} role="search" className={cardClass}>
        <h2 className="text-title-2">Find an account</h2>
        <div className="grid gap-4 md:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
          <div className="flex flex-col gap-2">
            <label htmlFor="account-search" className="font-semibold">
              Part of an address
            </label>
            <input
              id="account-search"
              type="search"
              autoComplete="off"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              className={inputClass}
            />
          </div>
          <div className="flex flex-col gap-2">
            <label htmlFor="account-state" className="font-semibold">
              Show
            </label>
            <Select id="account-state" value={state} onChange={(event) => setState(event.target.value)}>
              {STATES.map((choice) => (
                <option key={choice.value} value={choice.value}>
                  {choice.label}
                </option>
              ))}
            </Select>
          </div>
        </div>
        <button type="submit" className={`${secondaryButtonClass} self-start`}>
          Search
        </button>
      </form>

      <section aria-labelledby="accounts-list-title" className={cardClass}>
        <h2 id="accounts-list-title" className="text-title-2">
          Everyone who can sign in
        </h2>
        <div aria-live="polite">
          <ErrorMessage>{actionError}</ErrorMessage>
        </div>
        {loadError && (
          <div className="flex flex-col items-start gap-4">
            <ErrorMessage>{loadError}</ErrorMessage>
            <button type="button" onClick={load} className={secondaryButtonClass}>
              Try again
            </button>
          </div>
        )}
        {!loadError && data === null && <p className="text-text-secondary">Loading accounts…</p>}
        {data && data.accounts.length === 0 && (
          <p className="text-text-secondary">{applied.q || applied.state !== 'all' ? 'No account matches.' : 'There are no accounts yet.'}</p>
        )}
        {data && data.accounts.length > 0 && (
          // From the `md` breakpoint up this is a table. Below it each row stacks as a labelled block, so a phone reads every column without
          // scrolling sideways. The headings stay for screen readers, and the roles are explicit because some browsers drop table semantics
          // once a table is displayed as blocks.
          <div className="relative overflow-x-auto">
            <table role="table" className="w-full border-collapse text-left md:min-w-reading max-md:block">
              <caption className="pb-3 text-left text-text-secondary max-md:block">
                Showing {from} to {to} of {data.matching} {data.matching === 1 ? 'account' : 'accounts'}. {data.total} in all
                {data.pendingDeletion > 0 ? `, and ${data.pendingDeletion} waiting to be deleted, which are not listed` : ''}.
              </caption>
              <thead role="rowgroup" className="max-md:sr-only">
                <tr role="row" className="border-b border-separator">
                  {['Email', 'State', 'Consent', 'Created'].map((heading) => (
                    <th key={heading} role="columnheader" scope="col" className="py-2 pr-4 font-semibold">
                      {heading}
                    </th>
                  ))}
                  <th role="columnheader" scope="col" className="py-2 font-semibold">
                    <span className="sr-only">Action</span>
                  </th>
                </tr>
              </thead>
              <tbody role="rowgroup" className="max-md:block">
                {data.accounts.map((account) => (
                  <tr key={account.id} role="row" className="border-b border-separator max-md:block max-md:py-3">
                    <td role="cell" className="py-3 pr-4 break-all max-md:block max-md:py-1 max-md:font-semibold">
                      {account.email}
                      {account.role === 'ADMINISTRATOR' && <span className="text-text-secondary"> · {roleLabel(account.role)}</span>}
                    </td>
                    <td role="cell" data-label="State" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {stateOf(account)}
                    </td>
                    <td role="cell" data-label="Consent" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {consentLabel(account)}
                    </td>
                    <td role="cell" data-label="Created" className={`py-3 pr-4 ${STACKED_CELL}`}>
                      {formatDate(account.createdAt)}
                    </td>
                    <td role="cell" className="py-3 max-md:block max-md:pt-2 max-md:pb-0">
                      {account.role === 'STUDENT' && !account.active && (
                        <button
                          type="button"
                          disabled={busyId === account.id}
                          onClick={() => change(account, () => reactivateAccount(account.id))}
                          aria-label={`Reactivate ${account.email}`}
                          className={secondaryButtonClass}
                        >
                          Reactivate
                        </button>
                      )}
                      {account.role === 'STUDENT' && account.active && choosing !== account.id && (
                        <button
                          type="button"
                          onClick={() => {
                            setChoosing(account.id)
                            setReason('')
                          }}
                          aria-label={`Deactivate ${account.email}`}
                          className={secondaryButtonClass}
                        >
                          Deactivate
                        </button>
                      )}
                      {account.role === 'STUDENT' && account.active && choosing === account.id && (
                        <div className="flex flex-col gap-2">
                          <label htmlFor={`reason-${account.id}`} className="text-subhead font-semibold">
                            Reason for deactivating {account.email}
                          </label>
                          <Select id={`reason-${account.id}`} value={reason} onChange={(event) => setReason(event.target.value)}>
                            <option value="">Choose a reason</option>
                            {DEACTIVATION_REASONS.map((choice) => (
                              <option key={choice.value} value={choice.value}>
                                {choice.label}
                              </option>
                            ))}
                          </Select>
                          <div className="flex flex-wrap gap-2">
                            <button
                              type="button"
                              disabled={reason === '' || busyId === account.id}
                              onClick={() => change(account, () => deactivateAccount(account.id, reason))}
                              aria-label={`Confirm deactivating ${account.email}`}
                              className={secondaryButtonClass}
                            >
                              Confirm
                            </button>
                            <button type="button" onClick={() => setChoosing(null)} className={secondaryButtonClass}>
                              Cancel
                            </button>
                          </div>
                        </div>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {data && data.matching > data.pageSize && (
          <nav aria-label="Pages of accounts" className="flex flex-wrap items-center gap-3">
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
