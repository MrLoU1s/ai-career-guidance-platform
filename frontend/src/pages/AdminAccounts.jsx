import { useCallback, useEffect, useState } from 'react'

import { createAccount, deactivateAccount, listAccounts, reactivateAccount } from '../api.js'
import { CONSENT_CONFIRMATION_LABEL, createdMessage, roleLabel, stateOf } from '../adminText.js'
import {
  ErrorMessage,
  FieldError,
  PrimaryButton,
  cardClass,
  inputClass,
  secondaryButtonClass,
} from '../components/ui.jsx'
import { describe } from '../errors.js'

const consentDate = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })

/** The date consent was recorded, or a dash for an administrator, who never gave it. */
function consentedOn(account) {
  return account.consentedAt ? consentDate.format(new Date(account.consentedAt)) : '—'
}

// FR-09 / UC-09, screen AS2 (Decision 55, Part 4): who can sign in, a form to create a student account, and one
// button per student to deactivate or reactivate. There is no search, filter, sort, edit or detail view, and
// nothing about what a student has done: the administrator sees accounts, not content (Decision 54(b)).
export function AdminAccounts() {
  const [data, setData] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [actionError, setActionError] = useState(null)
  const [busyId, setBusyId] = useState(null)

  const [email, setEmail] = useState('')
  const [confirmed, setConfirmed] = useState(false)
  const [creating, setCreating] = useState(false)
  const [createError, setCreateError] = useState(null)
  const [fieldErrors, setFieldErrors] = useState({})
  const [created, setCreated] = useState(null)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setData(await listAccounts())
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [])

  // The list is read on arrival and after each create; a row's own button updates that row.
  useEffect(() => {
    load()
  }, [load])

  async function create(event) {
    event.preventDefault()
    setCreating(true)
    setCreateError(null)
    setFieldErrors({})
    setCreated(null)
    try {
      const account = await createAccount(email, confirmed)
      setCreated(createdMessage(account.email))
      setEmail('')
      setConfirmed(false)
      await load()
    } catch (failure) {
      setCreateError(describe(failure))
      setFieldErrors(failure.fieldErrors ?? {})
    } finally {
      setCreating(false)
    }
  }

  async function change(account, action) {
    setBusyId(account.id)
    setActionError(null)
    try {
      const updated = await action(account.id)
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

  return (
    <>
      <h1 className="text-3xl">Accounts</h1>

      <form noValidate onSubmit={create} className={cardClass}>
        <h2 className="text-2xl">Create a student account</h2>
        <div aria-live="polite" className="flex flex-col gap-2">
          <ErrorMessage>{createError}</ErrorMessage>
          {created && (
            <p role="status" className="rounded-lg bg-muted-bg px-4 py-2 text-ink">
              {created}
            </p>
          )}
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="new-account-email" className="font-semibold">
            Email address
          </label>
          <input
            id="new-account-email"
            type="email"
            autoComplete="off"
            required
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            aria-invalid={Boolean(fieldErrors.email)}
            aria-describedby={fieldErrors.email ? 'new-account-email-error' : undefined}
            className={inputClass}
          />
          <FieldError id="new-account-email-error">{fieldErrors.email}</FieldError>
        </div>
        <div className="flex flex-col gap-2">
          <label htmlFor="new-account-consent" className="flex items-start gap-2">
            <input
              id="new-account-consent"
              type="checkbox"
              checked={confirmed}
              onChange={(event) => setConfirmed(event.target.checked)}
              aria-invalid={Boolean(fieldErrors.consentConfirmed)}
              aria-describedby={fieldErrors.consentConfirmed ? 'new-account-consent-error' : undefined}
              className="mt-1 size-4 shrink-0 accent-primary"
            />
            {CONSENT_CONFIRMATION_LABEL}
          </label>
          <FieldError id="new-account-consent-error">{fieldErrors.consentConfirmed}</FieldError>
        </div>
        <PrimaryButton type="submit" disabled={creating || email.trim() === '' || !confirmed} className="self-start">
          {creating ? 'Creating…' : 'Create account'}
        </PrimaryButton>
      </form>

      <section aria-labelledby="accounts-list-title" className={cardClass}>
        <h2 id="accounts-list-title" className="text-2xl">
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
        {!loadError && data === null && <p className="text-muted-ink">Loading accounts…</p>}
        {data && data.accounts.length === 0 && <p className="text-muted-ink">There are no accounts yet.</p>}
        {data && data.accounts.length > 0 && (
          // `relative` keeps the visually hidden "Action" heading (absolutely positioned) inside this scroller, so a
          // phone scrolls the table instead of widening the page.
          <div className="relative overflow-x-auto">
            <table className="w-full min-w-[36rem] border-collapse text-left">
              <caption className="pb-3 text-left text-muted-ink">
                Showing {data.shown} of {data.total} accounts.
              </caption>
              <thead>
                <tr className="border-b border-border-tint">
                  <th scope="col" className="py-2 pr-4 font-semibold">
                    Email
                  </th>
                  <th scope="col" className="py-2 pr-4 font-semibold">
                    Role
                  </th>
                  <th scope="col" className="py-2 pr-4 font-semibold">
                    State
                  </th>
                  <th scope="col" className="py-2 pr-4 font-semibold">
                    Consent recorded
                  </th>
                  <th scope="col" className="py-2 font-semibold">
                    <span className="sr-only">Action</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {data.accounts.map((account) => (
                  <tr key={account.id} className="border-b border-border-tint">
                    <td className="py-3 pr-4 break-all">{account.email}</td>
                    <td className="py-3 pr-4">{roleLabel(account.role)}</td>
                    <td className="py-3 pr-4">{stateOf(account)}</td>
                    <td className="py-3 pr-4">{consentedOn(account)}</td>
                    <td className="py-3">
                      {account.role === 'STUDENT' && (
                        <button
                          type="button"
                          disabled={busyId === account.id}
                          onClick={() => change(account, account.active ? deactivateAccount : reactivateAccount)}
                          aria-label={`${account.active ? 'Deactivate' : 'Reactivate'} ${account.email}`}
                          className={secondaryButtonClass}
                        >
                          {account.active ? 'Deactivate' : 'Reactivate'}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  )
}
