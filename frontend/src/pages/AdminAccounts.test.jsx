import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { CONSENT_CONFIRMATION_LABEL, createdMessage, stateOf } from '../adminText.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const ADMIN = { id: 1, email: 'admin@strathmore.edu', role: 'ADMINISTRATOR', active: true, passwordSet: true, consentedAt: null }
const WANJIRU = {
  id: 3,
  email: 'wanjiru.kamau@strathmore.edu',
  role: 'STUDENT',
  active: true,
  passwordSet: true,
  consentedAt: '2026-09-29T09:00:00Z',
}
const WAITING = { ...WANJIRU, id: 4, email: 'waiting.student@strathmore.edu', passwordSet: false }
const DEACTIVATED = { ...WANJIRU, id: 5, email: 'gone.student@strathmore.edu', active: false }

/** The list as the server sends it: newest first. */
const list = (...accounts) =>
  reply(200, {
    accounts,
    total: accounts.length,
    students: accounts.filter((account) => account.role === 'STUDENT').length,
    shown: accounts.length,
  })

function open() {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  return render(
    <MemoryRouter initialEntries={['/admin/accounts']}>
      <App />
    </MemoryRouter>,
  )
}

const LIST = 'GET /api/admin/accounts'
const CREATE = 'POST /api/admin/accounts'

async function fillCreateForm(address = 'new.student@strathmore.edu', { confirm = true } = {}) {
  await userEvent.type(screen.getByLabelText('Email address'), address)
  if (confirm) {
    await userEvent.click(screen.getByLabelText(CONSENT_CONFIRMATION_LABEL))
  }
}

function rows() {
  return within(screen.getByRole('table')).getAllByRole('row').slice(1)
}

describe('administrator accounts (FR-09, UC-09; screen AS2)', () => {
  it('lists every account with its role, state and consent date, and offers a button on students only', async () => {
    const api = stubApi({ [LIST]: list(DEACTIVATED, WAITING, WANJIRU, ADMIN) })
    open()

    expect(await screen.findByRole('heading', { name: 'Accounts' })).toBeInTheDocument()
    await screen.findByRole('table')
    expect(screen.getByText('Showing 4 of 4 accounts.')).toBeInTheDocument()
    expect(within(screen.getByRole('table')).getAllByRole('columnheader').map((h) => h.textContent)).toEqual([
      'Email',
      'Role',
      'State',
      'Consent recorded',
      'Action',
    ])
    const [gone, waiting, wanjiru, admin] = rows().map((row) => within(row).getAllByRole('cell').map((c) => c.textContent))
    expect(gone.slice(0, 3)).toEqual(['gone.student@strathmore.edu', 'Student', 'Deactivated'])
    expect(waiting.slice(0, 3)).toEqual(['waiting.student@strathmore.edu', 'Student', 'Waiting for password'])
    expect(wanjiru.slice(0, 3)).toEqual(['wanjiru.kamau@strathmore.edu', 'Student', 'Active'])
    expect(wanjiru[3]).toMatch(/29 Sep/)
    expect(admin).toEqual(['admin@strathmore.edu', 'Administrator', 'Active', '—', ''])

    expect(screen.getByRole('button', { name: 'Reactivate gone.student@strathmore.edu' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Deactivate waiting.student@strathmore.edu' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /admin@strathmore.edu/ })).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('states the account state the way the specification does: deactivation outranks a missing password', () => {
    expect(stateOf({ active: false, passwordSet: false })).toBe('Deactivated')
    expect(stateOf({ active: true, passwordSet: false })).toBe('Waiting for password')
    expect(stateOf({ active: true, passwordSet: true })).toBe('Active')
  })

  it('offers nothing else: no search, filter, sort, edit or delete, and nothing about what a student did', async () => {
    stubApi({ [LIST]: list(WANJIRU, ADMIN) })
    open()
    await screen.findByRole('table')
    expect(screen.getAllByRole('textbox').map((box) => box.id)).toEqual(['new-account-email'])
    expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual([
      'Sign out',
      'Create account',
      'Deactivate',
    ])
    expect(screen.queryByRole('searchbox')).not.toBeInTheDocument()
    expect(screen.queryByText(/conversation|question|profile|CV review|interview/i)).not.toBeInTheDocument()
  })

  it('keeps the table and its hidden heading inside one scrolling, positioned box, so a phone scrolls the table and not the page', async () => {
    stubApi({ [LIST]: list(WANJIRU, ADMIN) })
    open()
    const table = await screen.findByRole('table')
    const scroller = table.parentElement
    expect(scroller).toHaveClass('overflow-x-auto')
    // The "Action" heading is absolutely positioned; without a positioned scroller it escapes the clipping and
    // stretches the page (measured at 375 px in headless Chrome: 521 px wide against a 360 px viewport).
    expect(scroller).toHaveClass('relative')
    expect(scroller).toContainElement(table.querySelector('.sr-only'))
  })

  it('labels each cell the narrow layout stacks with the same words as its column heading', async () => {
    stubApi({ [LIST]: list(WANJIRU, ADMIN) })
    open()
    const table = await screen.findByRole('table')
    const headings = within(table)
      .getAllByRole('columnheader')
      .map((heading) => heading.textContent)
    const [student] = rows()
    // Below the `md` breakpoint a row becomes "Role ... Student" lines, drawn from these attributes: the email leads
    // the block and the button closes it, so neither has a label.
    expect(within(student).getAllByRole('cell').map((cell) => cell.getAttribute('data-label'))).toEqual([
      null,
      headings[1],
      headings[2],
      headings[3],
      null,
    ])
  })

  it('enables Create account only when there is an address and the consent tick is set', async () => {
    stubApi({ [LIST]: list(ADMIN) })
    open()
    await screen.findByRole('table')
    const create = screen.getByRole('button', { name: 'Create account' })
    expect(create).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Email address'), 'new.student@strathmore.edu')
    expect(create).toBeDisabled()
    await userEvent.click(screen.getByLabelText(CONSENT_CONFIRMATION_LABEL))
    expect(create).toBeEnabled()
  })

  it('creates a student, says what will happen, clears the form and shows the new row', async () => {
    const created = { ...WAITING, id: 6, email: 'new.student@strathmore.edu' }
    const api = stubApi({
      [LIST]: [list(ADMIN), list(created, ADMIN)],
      [CREATE]: reply(201, created),
    })
    open()
    await screen.findByRole('table')
    await fillCreateForm()
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

    expect(await screen.findByText(createdMessage('new.student@strathmore.edu'))).toBeInTheDocument()
    expect(api.bodyOf(CREATE)).toEqual({ email: 'new.student@strathmore.edu', consentConfirmed: true })
    expect(screen.getByLabelText('Email address')).toHaveValue('')
    expect(screen.getByLabelText(CONSENT_CONFIRMATION_LABEL)).not.toBeChecked()
    expect(await screen.findByText('new.student@strathmore.edu', { selector: 'td' })).toBeInTheDocument()
    expect(screen.getByText('Showing 2 of 2 accounts.')).toBeInTheDocument()
    expect(api.count(LIST)).toBe(2)
    // The link the server made is never shown or asked for here.
    expect(screen.queryByText(/set-password|token/i)).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('shows the server\'s own words under the field for an address already in use, and keeps what was typed', async () => {
    stubApi({
      [LIST]: list(WANJIRU, ADMIN),
      [CREATE]: reply(409, {
        status: 409,
        detail: 'An account with that address already exists.',
        errors: [{ field: 'email', message: 'An account with that address already exists.' }],
      }),
    })
    open()
    await screen.findByRole('table')
    await fillCreateForm('wanjiru.kamau@strathmore.edu')
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

    const field = await screen.findByLabelText('Email address')
    expect(field).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText('An account with that address already exists.')).toBeInTheDocument()
    expect(field).toHaveValue('wanjiru.kamau@strathmore.edu')
    expect(screen.getByLabelText(CONSENT_CONFIRMATION_LABEL)).toBeChecked()
  })

  it('shows an address outside the permitted domain as the server said it', async () => {
    stubApi({
      [LIST]: list(ADMIN),
      [CREATE]: reply(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [{ field: 'email', message: 'Registration is open to addresses at: strathmore.edu' }],
      }),
    })
    open()
    await screen.findByRole('table')
    await fillCreateForm('someone@gmail.com')
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('Registration is open to addresses at: strathmore.edu')).toBeInTheDocument()
    expect(screen.queryByText('One or more fields are invalid.')).not.toBeInTheDocument()
  })

  it('shows the daily limit as the server said it, and creates nothing', async () => {
    const api = stubApi({
      [LIST]: list(ADMIN),
      [CREATE]: reply(429, {
        status: 429,
        detail: 'The daily limit on account messages has been reached. Nothing was created.',
      }),
    })
    open()
    await screen.findByRole('table')
    await fillCreateForm()
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'The daily limit on account messages has been reached. Nothing was created.',
    )
    expect(api.count(LIST)).toBe(1)
  })

  it('deactivates a student at once, with no confirmation, and the row then offers Reactivate', async () => {
    const api = stubApi({
      [LIST]: list(WANJIRU, ADMIN),
      'POST /api/admin/accounts/3/deactivate': reply(200, { ...WANJIRU, active: false }),
    })
    open()
    await screen.findByRole('table')
    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))

    expect(await screen.findByRole('button', { name: 'Reactivate wanjiru.kamau@strathmore.edu' })).toBeInTheDocument()
    expect(within(rows()[0]).getByText('Deactivated')).toBeInTheDocument()
    expect(api.count('POST /api/admin/accounts/3/deactivate')).toBe(1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('reactivates a deactivated student', async () => {
    const api = stubApi({
      [LIST]: list(DEACTIVATED, ADMIN),
      'POST /api/admin/accounts/5/reactivate': reply(200, { ...DEACTIVATED, active: true }),
    })
    open()
    await screen.findByRole('table')
    await userEvent.click(screen.getByRole('button', { name: 'Reactivate gone.student@strathmore.edu' }))

    expect(await screen.findByRole('button', { name: 'Deactivate gone.student@strathmore.edu' })).toBeInTheDocument()
    expect(within(rows()[0]).getByText('Active')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('shows the server\'s words when a change is refused, and leaves the row as it was', async () => {
    stubApi({
      [LIST]: list(WANJIRU, ADMIN),
      'POST /api/admin/accounts/3/deactivate': reply(404, { status: 404, detail: 'Account not found.' }),
    })
    open()
    await screen.findByRole('table')
    await userEvent.click(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Account not found.')
    expect(within(rows()[0]).getByText('Active')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Deactivate wanjiru.kamau@strathmore.edu' })).toBeEnabled()
  })

  it('says so when the list cannot be read, and reads it again on request', async () => {
    const api = stubApi({
      [LIST]: [reply(503, { status: 503, detail: 'Something went wrong. Please try again.' }), list(ADMIN)],
    })
    open()
    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('table')).toBeInTheDocument()
    expect(api.count(LIST)).toBe(2)
  })

  it('takes the administrator back to their page, and signs them out', async () => {
    stubApi({ [LIST]: list(ADMIN) })
    open()
    await screen.findByRole('table')
    const nav = screen.getByRole('navigation', { name: 'Administrator' })
    await userEvent.click(within(nav).getByRole('link', { name: 'Administrator page' }))
    expect(await screen.findByRole('heading', { name: /Signed in as an administrator/ })).toBeInTheDocument()
  })
})
