import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { PURGE_PHRASE, deletedMany, deletedOne } from '../adminText.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const LIST = 'GET /api/admin/accounts'
const LOOKUP = 'POST /api/admin/personal-data/lookup'
const PURGE = 'POST /api/admin/students/purge'

/** Only the count matters on this screen; the rows are the Accounts screen's business. */
const students = (count) => reply(200, { accounts: [], total: count + 1, students: count, shown: 0 })

const WANJIRU = { id: 3, email: 'wanjiru.kamau@strathmore.edu', role: 'STUDENT', active: true, passwordSet: true, consentCurrent: true, deletionDueAt: null }

function open() {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  return render(
    <MemoryRouter initialEntries={['/admin/personal-data']}>
      <App />
    </MemoryRouter>,
  )
}

async function lookUp(address = 'Wanjiru.Kamau@Strathmore.edu') {
  await userEvent.type(screen.getByLabelText('Email address'), address)
  await userEvent.click(screen.getByRole('button', { name: 'Look up' }))
}

const sheet = () => within(screen.getByRole('dialog'))

describe('look up a person (FR-10, UC-10; screen AS3, redesigned)', () => {
  it('is a pushed screen from Accounts, says what it can and cannot show, and shows how many students there are when the purge is on', async () => {
    stubApi({ [LIST]: students(12) })
    open()
    expect(await screen.findByRole('heading', { name: 'Look up a person' })).toBeInTheDocument()
    expect(screen.getByText(/You cannot see anything they wrote\./)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to Accounts' })).toHaveAttribute('href', '/admin/accounts')
    expect(await screen.findByText(/12 student accounts will be deleted, with everything held for them\./)).toBeInTheDocument()
  })

  it('reads the singular correctly, and offers nothing to purge when there are no students', async () => {
    stubApi({ [LIST]: [students(1)] })
    open()
    expect(await screen.findByText(/1 student account will be deleted, with everything held for it\./)).toBeInTheDocument()
  })

  it('offers no purge when there are no student accounts', async () => {
    stubApi({ [LIST]: students(0) })
    open()
    expect(await screen.findByText('There are no student accounts to delete.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete all students' })).not.toBeInTheDocument()
  })

  it('leaves "Delete all students" out when the server has switched it off (Decision 153), and keeps deleting one person', async () => {
    stubApi({ [LIST]: reply(200, { accounts: [], total: 13, students: 12, shown: 0, purgeEnabled: false }) })
    open()
    expect(await screen.findByRole('heading', { name: 'Look up a person' })).toBeInTheDocument()
    expect(screen.getByLabelText('Email address')).toBeInTheDocument()
    // let the count arrive: nothing about deleting everyone is ever drawn
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(screen.queryByText(/student accounts will be deleted/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete all students' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: /Delete all students/ })).not.toBeInTheDocument()
  })

  // ----- one person -------------------------------------------------------------------------------------------

  it('finds a person by address in the request body, never in a URL, and shows only account facts', async () => {
    const api = stubApi({ [LIST]: students(1), [LOOKUP]: reply(200, WANJIRU) })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp()

    expect(await screen.findByRole('heading', { name: 'This account' })).toBeInTheDocument()
    expect(screen.getByText('wanjiru.kamau@strathmore.edu')).toBeInTheDocument()
    expect(screen.getByText('Active')).toBeInTheDocument()
    expect(screen.getByText('Consent is current')).toBeInTheDocument()
    expect(api.bodyOf(LOOKUP)).toEqual({ email: 'Wanjiru.Kamau@Strathmore.edu' })
    for (const url of api.fetchMock.mock.calls.map((call) => call[0])) {
      expect(url).not.toMatch(/@|\?|wanjiru/i)
    }
    expect(screen.queryByText(/conversation|question asked|profile/i)).not.toBeInTheDocument()
  })

  it('says when their consent is out of date and when their own deletion is due', async () => {
    stubApi({
      [LIST]: students(1),
      [LOOKUP]: reply(200, { ...WANJIRU, consentCurrent: false, deletionDueAt: '2026-12-03T03:00:00Z' }),
    })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp()
    expect(await screen.findByText('Will be asked to agree again')).toBeInTheDocument()
    expect(screen.getByText(/It is deleted on 3 Dec 2026, unless they restore it\./)).toBeInTheDocument()
  })

  it('asks for the address again in a sheet, refuses a different one, then deletes by id', async () => {
    const api = stubApi({
      [LIST]: [students(2), students(1)],
      [LOOKUP]: reply(200, WANJIRU),
      'DELETE /api/admin/students/3': reply(204),
    })
    open()
    await screen.findByText(/2 student accounts will be deleted/)
    await lookUp()
    await screen.findByRole('heading', { name: 'This account' })

    await userEvent.click(screen.getByRole('button', { name: 'Delete account and data' }))
    expect(sheet().getByText(/goes for good\. It cannot be undone\./)).toBeInTheDocument()
    await userEvent.type(sheet().getByLabelText('Type the address again to confirm'), 'someone.else@strathmore.edu')
    await userEvent.click(sheet().getByRole('button', { name: 'Delete account and data' }))
    expect(await sheet().findByRole('alert')).toHaveTextContent('Type the address exactly as shown')
    expect(api.count('DELETE /api/admin/students/3')).toBe(0)

    await userEvent.clear(sheet().getByLabelText('Type the address again to confirm'))
    await userEvent.type(sheet().getByLabelText('Type the address again to confirm'), 'wanjiru.kamau@strathmore.edu')
    await userEvent.click(sheet().getByRole('button', { name: 'Delete account and data' }))

    expect(await screen.findByText(deletedOne('wanjiru.kamau@strathmore.edu'))).toBeInTheDocument()
    expect(api.count('DELETE /api/admin/students/3')).toBe(1)
    // The sheet closes, the found account goes, the form clears and the student count is read again.
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'This account' })).not.toBeInTheDocument()
    expect(screen.getByLabelText('Email address')).toHaveValue('')
    expect(await screen.findByText(/1 student account will be deleted/)).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('keeping it closes the sheet and deletes nothing', async () => {
    const api = stubApi({ [LIST]: students(1), [LOOKUP]: reply(200, WANJIRU) })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp()
    await screen.findByRole('heading', { name: 'This account' })
    await userEvent.click(screen.getByRole('button', { name: 'Delete account and data' }))
    await userEvent.click(sheet().getByRole('button', { name: 'Keep it' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(api.calls.filter((call) => call.startsWith('DELETE'))).toEqual([])
  })

  it('says nothing was found, and offers nothing to delete', async () => {
    stubApi({ [LIST]: students(1), [LOOKUP]: reply(404, { status: 404, detail: 'Account not found.' }) })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp('nobody@strathmore.edu')
    expect(await screen.findByText('No account has that address. Nothing was deleted.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete account and data' })).not.toBeInTheDocument()
  })

  it('refuses to offer deletion of an administrator account', async () => {
    stubApi({
      [LIST]: students(1),
      [LOOKUP]: reply(200, { id: 1, email: 'admin@strathmore.edu', role: 'ADMINISTRATOR', active: true, passwordSet: true, consentCurrent: false }),
    })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp('admin@strathmore.edu')
    expect(await screen.findByText('This is an administrator account and cannot be deleted here.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete account and data' })).not.toBeInTheDocument()
  })

  it('shows a malformed address under the field as the server said it', async () => {
    stubApi({
      [LIST]: students(1),
      [LOOKUP]: reply(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [{ field: 'email', message: 'must be a well-formed email address' }],
      }),
    })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp('not-an-address')
    expect(await screen.findByText('must be a well-formed email address')).toBeInTheDocument()
  })

  it("keeps the sheet open and shows the server's words when a deletion fails", async () => {
    stubApi({
      [LIST]: students(1),
      [LOOKUP]: reply(200, WANJIRU),
      'DELETE /api/admin/students/3': reply(500, { status: 500, detail: 'Something went wrong. Please try again.' }),
    })
    open()
    await screen.findByText(/1 student account will be deleted/)
    await lookUp()
    await screen.findByRole('heading', { name: 'This account' })
    await userEvent.click(screen.getByRole('button', { name: 'Delete account and data' }))
    await userEvent.type(sheet().getByLabelText('Type the address again to confirm'), 'wanjiru.kamau@strathmore.edu')
    await userEvent.click(sheet().getByRole('button', { name: 'Delete account and data' }))

    expect(await sheet().findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })

  // ----- everyone ---------------------------------------------------------------------------------------------

  it('asks for the phrase in a sheet, exactly and in lower case, before anything is sent', async () => {
    const api = stubApi({ [LIST]: students(3) })
    open()
    await screen.findByText(/3 student accounts will be deleted/)
    await userEvent.click(screen.getByRole('button', { name: 'Delete all students' }))
    const field = sheet().getByLabelText(`Type "${PURGE_PHRASE}" to confirm`)

    await userEvent.type(field, 'Delete all students')
    await userEvent.click(sheet().getByRole('button', { name: 'Delete all students' }))
    expect(await sheet().findByRole('alert')).toHaveTextContent('Type "delete all students" exactly as shown')
    expect(api.count(PURGE)).toBe(0)
  })

  it('sends the count it showed, reports how many went, and then shows there are none', async () => {
    const api = stubApi({
      [LIST]: [students(3), students(0)],
      [PURGE]: reply(200, { deleted: 3 }),
    })
    open()
    await screen.findByText(/3 student accounts will be deleted/)
    await userEvent.click(screen.getByRole('button', { name: 'Delete all students' }))
    await userEvent.type(sheet().getByLabelText(`Type "${PURGE_PHRASE}" to confirm`), PURGE_PHRASE)
    await userEvent.click(sheet().getByRole('button', { name: 'Delete all students' }))

    expect(await screen.findByText(deletedMany(3))).toBeInTheDocument()
    expect(api.bodyOf(PURGE)).toEqual({ expectedCount: 3 })
    expect(await screen.findByText('There are no student accounts to delete.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete all students' })).not.toBeInTheDocument()
    // The phrase is a safeguard for the person typing it; it is not sent.
    expect(JSON.stringify(api.bodyOf(PURGE))).not.toContain('delete all')
    expect(api.unexpected).toEqual([])
  })

  it('words a purge of one student in the singular', () => {
    expect(deletedMany(1)).toBe('1 student account and all personal data held for it were deleted.')
    expect(deletedMany(12)).toBe('12 student accounts and all personal data held for them were deleted.')
  })

  it('tells the administrator to look again when the number changed, and shows the new number', async () => {
    const api = stubApi({
      [LIST]: [students(3), students(4)],
      [PURGE]: reply(409, {
        status: 409,
        detail: 'The number of student accounts changed. Look again before deleting.',
      }),
    })
    open()
    await screen.findByText(/3 student accounts will be deleted/)
    await userEvent.click(screen.getByRole('button', { name: 'Delete all students' }))
    await userEvent.type(sheet().getByLabelText(`Type "${PURGE_PHRASE}" to confirm`), PURGE_PHRASE)
    await userEvent.click(sheet().getByRole('button', { name: 'Delete all students' }))

    expect(await sheet().findByRole('alert')).toHaveTextContent('The number of student accounts changed. Look again before deleting.')
    expect(await screen.findByText(/4 student accounts will be deleted/)).toBeInTheDocument()
    expect(api.count(PURGE)).toBe(1)
  })

  it('offers no export, undo or schedule', async () => {
    stubApi({ [LIST]: students(2) })
    open()
    await screen.findByText(/2 student accounts will be deleted/)
    expect(screen.queryByText(/export|download|undo|restore|schedule/i)).not.toBeInTheDocument()
  })
})
