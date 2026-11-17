import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { consentLabel, stateOf } from '../adminText.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const ADMIN = {
  id: 1, email: 'admin@strathmore.edu', role: 'ADMINISTRATOR', active: true, passwordSet: true, consentedAt: null,
  consentVersion: 1, consentCurrent: false, createdAt: null,
}
const WANJIRU = {
  id: 3, email: 'wanjiru.kamau@strathmore.edu', role: 'STUDENT', active: true, passwordSet: true, consentedAt: '2026-09-29T09:00:00Z',
  consentVersion: 12, consentCurrent: true, createdAt: '2026-09-29T09:00:00Z',
}
const WAITING = { ...WANJIRU, id: 4, email: 'waiting.student@strathmore.edu', passwordSet: false }
const DEACTIVATED = { ...WANJIRU, id: 5, email: 'gone.student@strathmore.edu', active: false }
const OLDER = { ...WANJIRU, id: 6, email: 'older.consent@strathmore.edu', consentVersion: 3, consentCurrent: false }

/** The list as the server sends it: newest first. */
const list = (accounts, extra = {}) =>
  reply(200, {
    accounts,
    total: accounts.length,
    students: accounts.filter((account) => account.role === 'STUDENT').length,
    matching: accounts.length,
    shown: accounts.length,
    page: 0,
    pageSize: 50,
    pendingDeletion: 0,
    purgeEnabled: false,
    ...extra,
  })

function open(path = '/admin/accounts') {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const FIRST = 'GET /api/admin/accounts?state=all&page=0'

const rows = () => within(screen.getByRole('list', { name: 'Accounts' })).getAllByRole('listitem')
const sheet = () => within(screen.getByRole('dialog'))

describe('administrator accounts (FR-09, UC-09; screen AS2, redesigned)', () => {
  it('lists each person with their state, whether their consent is current and when they joined, and a button on students only', async () => {
    const api = stubApi({ [FIRST]: list([DEACTIVATED, OLDER, WAITING, WANJIRU, ADMIN], { pendingDeletion: 2, total: 7 }) })
    open()

    expect(await screen.findByRole('heading', { name: 'Accounts' })).toBeInTheDocument()
    await screen.findByRole('list', { name: 'Accounts' })
    expect(screen.getByText('7 accounts in all. 2 waiting to be deleted, which are not listed.')).toBeInTheDocument()
    expect(screen.getByText('Showing 1 to 5 of 5')).toBeInTheDocument()

    const [gone, older, waiting, wanjiru, admin] = rows()
    expect(gone).toHaveTextContent('gone.student@strathmore.edu')
    expect(within(gone).getByText('Deactivated')).toBeInTheDocument()
    expect(within(older).getByText('Will be asked to agree again (version 3)')).toBeInTheDocument()
    expect(within(waiting).getByText('Waiting for a password')).toBeInTheDocument()
    expect(within(wanjiru).getByText('Active')).toBeInTheDocument()
    expect(within(wanjiru).queryByText(/asked to agree again/)).not.toBeInTheDocument()
    expect(wanjiru).toHaveTextContent(/Joined 29 Sep/)
    expect(within(admin).getByText('Administrator')).toBeInTheDocument()

    expect(screen.getByRole('button', { name: 'Reactivate gone.student@strathmore.edu' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(within(admin).queryByRole('button')).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('states the account state and the consent the way the administrator reads them', () => {
    expect(stateOf({ active: false, passwordSet: false })).toBe('Deactivated')
    expect(stateOf({ active: true, passwordSet: false })).toBe('Waiting for password')
    expect(stateOf({ active: true, passwordSet: true })).toBe('Active')
    expect(consentLabel({ role: 'STUDENT', consentCurrent: true })).toBe('Current')
    expect(consentLabel({ role: 'ADMINISTRATOR' })).toBe('—')
  })

  it('has no form to create an account, and nothing about what a student did', async () => {
    stubApi({ [FIRST]: list([WANJIRU, ADMIN]) })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    expect(screen.queryByText(/Create a student account|Create account/)).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/shown this student the consent statement/)).not.toBeInTheDocument()
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.getByRole('searchbox', { name: 'Search by address' })).toBeInTheDocument()
    expect(screen.queryByText(/conversation|question|profile|CV review|interview/i)).not.toBeInTheDocument()
  })

  it('is part of the administrator shell: five areas in a named navigation, Accounts the current one', async () => {
    stubApi({ [FIRST]: list([WANJIRU, ADMIN]) })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    const nav = screen.getByRole('navigation', { name: 'Administrator' })
    expect(within(within(nav).getByRole('list')).getAllByRole('link').map((link) => link.textContent)).toEqual(['Overview', 'Accounts', 'Usage', 'Content', 'Activity'])
    expect(within(nav).getByRole('link', { name: 'Accounts' })).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
  })

  it('searches as the administrator types, narrows by state, and asks the server for exactly that', async () => {
    const api = stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'GET /api/admin/accounts?q=wanjiru&state=all&page=0': list([WANJIRU], { matching: 1, total: 128 }),
      'GET /api/admin/accounts?q=wanjiru&state=waiting&page=0': list([WAITING], { matching: 1, total: 128 }),
    })
    open()
    await screen.findByRole('list', { name: 'Accounts' })

    await userEvent.type(screen.getByRole('searchbox', { name: 'Search by address' }), ' wanjiru ')
    await screen.findByText('Showing 1 to 1 of 1')
    expect(api.count('GET /api/admin/accounts?q=wanjiru&state=all&page=0')).toBe(1)

    await userEvent.click(screen.getByRole('radio', { name: 'Waiting for password' }))
    expect(await screen.findByText('waiting.student@strathmore.edu')).toBeInTheDocument()
    expect(screen.queryByText('wanjiru.kamau@strathmore.edu')).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('clears the search with one press', async () => {
    stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'GET /api/admin/accounts?q=zzz&state=all&page=0': list([], { matching: 0, total: 2 }),
    })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    await userEvent.type(screen.getByRole('searchbox'), 'zzz')
    expect(await screen.findByText('No account matches. Try fewer letters, or choose Everyone.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Clear the search' }))
    expect(await screen.findByRole('list', { name: 'Accounts' })).toBeInTheDocument()
    expect(screen.getByRole('searchbox')).toHaveValue('')
  })

  it('opens already narrowed when the address says which state to show (the overview links here)', async () => {
    const api = stubApi({ 'GET /api/admin/accounts?state=waiting&page=0': list([WAITING]) })
    open('/admin/accounts?show=waiting')
    expect(await screen.findByText('waiting.student@strathmore.edu')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Waiting for password' })).toBeChecked()
    expect(api.unexpected).toEqual([])
  })

  it('pages: the next page is asked for and the buttons say where they are', async () => {
    const api = stubApi({
      [FIRST]: list([WANJIRU], { matching: 60, shown: 50, pageSize: 50, total: 60 }),
      'GET /api/admin/accounts?state=all&page=1': list([WAITING], { matching: 60, shown: 10, page: 1, pageSize: 50, total: 60 }),
    })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled()

    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))

    expect(await screen.findByText('waiting.student@strathmore.edu')).toBeInTheDocument()
    expect(screen.getByText('Showing 51 to 60 of 60')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled()
    expect(api.unexpected).toEqual([])
  })

  it('asks why in a sheet before deactivating, and sends the reason that was chosen', async () => {
    const api = stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'POST /api/admin/accounts/3/deactivate': reply(200, { ...WANJIRU, active: false }),
    })
    open()
    await screen.findByRole('list', { name: 'Accounts' })

    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))
    expect(screen.getByRole('dialog', { name: 'Deactivate wanjiru.kamau@strathmore.edu?' })).toBeInTheDocument()
    // pressing without a reason says why nothing happened, and sends nothing
    await userEvent.click(sheet().getByRole('button', { name: 'Confirm deactivating wanjiru.kamau@strathmore.edu' }))
    expect(await sheet().findByRole('alert')).toHaveTextContent('Choose a reason first.')
    expect(api.count('POST /api/admin/accounts/3/deactivate')).toBe(0)

    await userEvent.click(sheet().getByRole('radio', { name: 'Abuse of the platform' }))
    await userEvent.click(sheet().getByRole('button', { name: 'Confirm deactivating wanjiru.kamau@strathmore.edu' }))

    expect(await screen.findByRole('button', { name: 'Reactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/admin/accounts/3/deactivate')).toEqual({ reason: 'ABUSE' })
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByText('wanjiru.kamau@strathmore.edu was deactivated.')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('keeping the account active closes the sheet and changes nothing', async () => {
    const api = stubApi({ [FIRST]: list([WANJIRU, ADMIN]) })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))
    await userEvent.click(sheet().getByRole('button', { name: 'Keep it' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([])
  })

  it('reactivates in one press and says so', async () => {
    const api = stubApi({
      [FIRST]: list([DEACTIVATED, ADMIN]),
      'POST /api/admin/accounts/5/reactivate': reply(200, { ...DEACTIVATED, active: true }),
    })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    await userEvent.click(screen.getByRole('button', { name: 'Reactivate gone.student@strathmore.edu' }))
    expect(await screen.findByRole('button', { name: 'Deactivate gone.student@strathmore.edu' })).toBeInTheDocument()
    expect(screen.getByText('gone.student@strathmore.edu was reactivated.')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('says what the server refused with, inside the sheet, and keeps the row as it was', async () => {
    stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'POST /api/admin/accounts/3/deactivate': reply(409, { status: 409, detail: 'Only student accounts can be changed here.' }),
    })
    open()
    await screen.findByRole('list', { name: 'Accounts' })
    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))
    await userEvent.click(sheet().getByRole('radio', { name: 'A test account' }))
    await userEvent.click(sheet().getByRole('button', { name: /Confirm deactivating/ }))
    expect(await sheet().findByText('Only student accounts can be changed here.')).toBeInTheDocument()
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })

  it('offers a retry when the list cannot be read', async () => {
    stubApi({ [FIRST]: [reply(500, { status: 500, detail: 'Something went wrong.' }), list([WANJIRU, ADMIN])] })
    open()
    expect(await screen.findByText('Something went wrong.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('wanjiru.kamau@strathmore.edu')).toBeInTheDocument()
  })
})
