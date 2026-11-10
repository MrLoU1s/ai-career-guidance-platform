import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { DELETE_ACCOUNT_TITLE, deletionDate, deletionNotice, deletionWarning } from '../components/AccountDeletionPanel.jsx'
import { reply, stubApi } from '../test/helpers.js'
import { restoreQuestion } from './SignIn.jsx'

// FR-14 (Decision 112(a); sprint-8b-specification.md): a student's own deletion, scheduled, and its restore at sign-in.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const due = '2026-11-18T19:00:00Z'
const EMPTY_PROFILE = {
  declaredSkills: [],
  interests: [],
  courseHistory: { programme: null, courses: [] },
  personalConstraints: [],
}

let api

afterEach(() => {
  expect(api.unexpected).toEqual([])
  window.sessionStorage.clear()
  window.localStorage.clear()
})

describe('Delete my account (FR-14 rules 1 and 2)', () => {
  it('names what is deleted and the date in a sheet that starts on Cancel, keeps everything on Cancel, and signs out with the date on the press', async () => {
    saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
    api = stubApi({
      'GET /api/profile': reply(200, EMPTY_PROFILE),
      'GET /api/account/deletion': reply(200, { deletionDueAt: due }),
      'POST /api/account/deletion': reply(200, { deletionDueAt: due }),
    })
    render(
      <MemoryRouter initialEntries={['/settings/delete']}>
        <App />
      </MemoryRouter>,
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Delete my account' }))
    // the confirming sheet names what goes and the date, starts on Cancel, and nothing is sent until the red button is pressed
    const sheet = await screen.findByRole('dialog', { name: DELETE_ACCOUNT_TITLE })
    expect(within(sheet).getByText(deletionWarning(deletionDate(due)))).toBeInTheDocument()
    expect(within(sheet).getByRole('button', { name: 'Keep my account' })).toHaveFocus()
    expect(api.count('POST /api/account/deletion')).toBe(0)
    await userEvent.click(within(sheet).getByRole('button', { name: 'Keep my account' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(api.count('POST /api/account/deletion')).toBe(0)

    await userEvent.click(screen.getByRole('button', { name: 'Delete my account' }))
    const again = await screen.findByRole('dialog', { name: DELETE_ACCOUNT_TITLE })
    await userEvent.click(within(again).getByRole('button', { name: 'Delete my account' }))
    expect(await screen.findByText(deletionNotice(deletionDate(due)))).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(api.count('POST /api/account/deletion')).toBe(1)
  })
})

describe('Restore my account at sign-in (FR-14 rules 3 and 4)', () => {
  it('offers to restore an account whose deletion is waiting, and restoring signs in', async () => {
    api = stubApi({
      'POST /api/auth/login': reply(409, {
        status: 409,
        detail: 'This account is due to be deleted. Restore it to sign in.',
        code: 'deletion-scheduled',
        deletionDueAt: due,
      }),
      'POST /api/auth/restore': reply(200, { accessToken: 't2', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' }),
      'GET /api/profile': reply(200, EMPTY_PROFILE),
    })
    render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    await userEvent.type(screen.getByLabelText('Email'), 'a.student@strathmore.edu')
    await userEvent.type(screen.getByLabelText('Password'), 'correct horse')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByText(restoreQuestion(deletionDate(due)))).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    // the card's one filled action is Restore: the plain "Sign in" steps aside while it is offered
    expect(screen.queryByRole('button', { name: 'Sign in' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Restore my account' }))
    expect(api.bodyOf('POST /api/auth/restore')).toEqual({
      email: 'a.student@strathmore.edu',
      password: 'correct horse',
      keepSignedIn: false,
    })
    expect(await screen.findByRole('heading', { level: 1, name: 'Assistant' })).toBeInTheDocument()
  })
})
