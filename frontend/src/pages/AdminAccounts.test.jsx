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
  consentVersion: 11, consentCurrent: true, createdAt: '2026-09-29T09:00:00Z',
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

function open() {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  return render(
    <MemoryRouter initialEntries={['/admin/accounts']}>
      <App />
    </MemoryRouter>,
  )
}

const FIRST = 'GET /api/admin/accounts?state=all&page=0'

function rows() {
  return within(screen.getByRole('table')).getAllByRole('row').slice(1)
}

describe('administrator accounts (FR-09, UC-09; screen AS2, as Decision 154 changed it)', () => {
  it('lists each account with its state, whether its consent is current and when it was made, and a button on students only', async () => {
    const api = stubApi({ [FIRST]: list([DEACTIVATED, OLDER, WAITING, WANJIRU, ADMIN], { pendingDeletion: 2, total: 7 }) })
    open()

    expect(await screen.findByRole('heading', { name: 'Accounts' })).toBeInTheDocument()
    await screen.findByRole('table')
    expect(screen.getByText(/Showing 1 to 5 of 5 accounts\. 7 in all, and 2 waiting to be deleted, which are not listed\./)).toBeInTheDocument()
    expect(within(screen.getByRole('table')).getAllByRole('columnheader').map((h) => h.textContent)).toEqual([
      'Email', 'State', 'Consent', 'Created', 'Action',
    ])
    const [gone, older, waiting, wanjiru, admin] = rows().map((row) => within(row).getAllByRole('cell').map((c) => c.textContent))
    expect(gone.slice(0, 3)).toEqual(['gone.student@strathmore.edu', 'Deactivated', 'Current'])
    expect(older[2]).toBe('Asked again at next sign-in (agreed to version 3)')
    expect(waiting.slice(0, 2)).toEqual(['waiting.student@strathmore.edu', 'Waiting for password'])
    expect(wanjiru[3]).toMatch(/29 Sep/)
    expect(admin).toEqual(['admin@strathmore.edu · Administrator', 'Active', '—', '—', ''])

    expect(screen.getByRole('button', { name: 'Reactivate gone.student@strathmore.edu' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /admin@strathmore.edu/ })).not.toBeInTheDocument()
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
    await screen.findByRole('table')
    expect(screen.queryByText(/Create a student account|Create account/)).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/shown this student the consent statement/)).not.toBeInTheDocument()
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.getByRole('searchbox', { name: 'Part of an address' })).toBeInTheDocument()
    expect(screen.queryByText(/conversation|question|profile|CV review|interview/i)).not.toBeInTheDocument()
  })

  it('searches by address and state, and asks the server for exactly that', async () => {
    const api = stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'GET /api/admin/accounts?q=wanjiru&state=waiting&page=0': list([WAITING]),
    })
    open()
    await screen.findByRole('table')

    await userEvent.type(screen.getByRole('searchbox', { name: 'Part of an address' }), ' wanjiru ')
    await userEvent.selectOptions(screen.getByLabelText('Show'), 'waiting')
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))

    expect(await screen.findByText('waiting.student@strathmore.edu')).toBeInTheDocument()
    expect(screen.queryByText('wanjiru.kamau@strathmore.edu')).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('says so when nothing matches', async () => {
    stubApi({ [FIRST]: list([ADMIN]), 'GET /api/admin/accounts?q=nobody&state=all&page=0': list([], { matching: 0, total: 1 }) })
    open()
    await screen.findByRole('table')
    await userEvent.type(screen.getByRole('searchbox'), 'nobody')
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(await screen.findByText('No account matches.')).toBeInTheDocument()
  })

  it('pages: the next page is asked for and the buttons say where they are', async () => {
    const api = stubApi({
      [FIRST]: list([WANJIRU], { matching: 60, shown: 50, pageSize: 50, total: 60 }),
      'GET /api/admin/accounts?state=all&page=1': list([WAITING], { matching: 60, shown: 10, page: 1, pageSize: 50, total: 60 }),
    })
    open()
    await screen.findByRole('table')
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled()

    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))

    expect(await screen.findByText('waiting.student@strathmore.edu')).toBeInTheDocument()
    expect(screen.getByText(/Showing 51 to 60 of 60 accounts/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled()
    expect(api.unexpected).toEqual([])
  })

  it('deactivates only after a reason is chosen, and sends that reason', async () => {
    const api = stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'POST /api/admin/accounts/3/deactivate': reply(200, { ...WANJIRU, active: false }),
    })
    open()
    await screen.findByRole('table')

    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))
    const confirm = screen.getByRole('button', { name: 'Confirm deactivating wanjiru.kamau@strathmore.edu' })
    expect(confirm).toBeDisabled()
    await userEvent.selectOptions(screen.getByLabelText('Reason for deactivating wanjiru.kamau@strathmore.edu'), 'ABUSE')
    await userEvent.click(confirm)

    expect(await screen.findByRole('button', { name: 'Reactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/admin/accounts/3/deactivate')).toEqual({ reason: 'ABUSE' })
    expect(rows()[0]).toHaveTextContent('Deactivated')
    expect(api.unexpected).toEqual([])
  })

  it('cancelling the reason changes nothing', async () => {
    const api = stubApi({ [FIRST]: list([WANJIRU, ADMIN]) })
    open()
    await screen.findByRole('table')
    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([])
  })

  it('reactivates in one press', async () => {
    const api = stubApi({
      [FIRST]: list([DEACTIVATED, ADMIN]),
      'POST /api/admin/accounts/5/reactivate': reply(200, { ...DEACTIVATED, active: true }),
    })
    open()
    await screen.findByRole('table')
    await userEvent.click(screen.getByRole('button', { name: 'Reactivate gone.student@strathmore.edu' }))
    expect(await screen.findByRole('button', { name: 'Deactivate gone.student@strathmore.edu' })).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('says what the server refused with, and keeps the row as it was', async () => {
    stubApi({
      [FIRST]: list([WANJIRU, ADMIN]),
      'POST /api/admin/accounts/3/deactivate': reply(409, { status: 409, detail: 'Only student accounts can be changed here.' }),
    })
    open()
    await screen.findByRole('table')
    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))
    await userEvent.selectOptions(screen.getByLabelText(/Reason for deactivating/), 'TEST')
    await userEvent.click(screen.getByRole('button', { name: /Confirm deactivating/ }))
    expect(await screen.findByText('Only student accounts can be changed here.')).toBeInTheDocument()
  })

  it('offers a retry when the list cannot be read', async () => {
    stubApi({ [FIRST]: [reply(500, { status: 500, detail: 'Something went wrong.' }), list([WANJIRU, ADMIN])] })
    open()
    expect(await screen.findByText('Something went wrong.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('wanjiru.kamau@strathmore.edu')).toBeInTheDocument()
  })

  it('keeps the table and its hidden heading inside one scrolling, positioned box, so a phone scrolls the table and not the page', async () => {
    stubApi({ [FIRST]: list([WANJIRU, ADMIN]) })
    open()
    const table = await screen.findByRole('table')
    const scroller = table.parentElement
    expect(scroller).toHaveClass('overflow-x-auto')
    expect(scroller).toHaveClass('relative')
    expect(scroller).toContainElement(table.querySelector('.sr-only'))
  })

  it('labels each cell the narrow layout stacks with the same words as its column heading', async () => {
    stubApi({ [FIRST]: list([WANJIRU, ADMIN]) })
    open()
    const table = await screen.findByRole('table')
    const headings = within(table).getAllByRole('columnheader').map((heading) => heading.textContent)
    expect(within(rows()[0]).getAllByRole('cell').map((cell) => cell.getAttribute('data-label'))).toEqual([
      null, headings[1], headings[2], headings[3], null,
    ])
  })
})
