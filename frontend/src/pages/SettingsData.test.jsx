import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'
import { DATA_DOWNLOADED } from './SettingsScreens.jsx'

// "Download my data" (Decision 154): the student's own copy, asked for in Settings. The server says when it needs a fresh sign-in or a wait.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let created

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  const api = stubApi({
    'GET /api/account/deletion': reply(200, { deletionDueAt: null }),
    ...routes,
  })
  render(
    <MemoryRouter initialEntries={['/settings/data']}>
      <App />
    </MemoryRouter>,
  )
  return api
}

beforeEach(() => {
  created = []
  URL.createObjectURL = vi.fn((blob) => {
    created.push(blob)
    return 'blob:copy'
  })
  URL.revokeObjectURL = vi.fn()
})

afterEach(() => {
  window.localStorage.clear()
  window.sessionStorage.clear()
})

describe('Download my data (Decision 154)', () => {
  it('is a row under Privacy and data in Settings', async () => {
    saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
    stubApi({ 'GET /api/account/deletion': reply(200, { deletionDueAt: null }) })
    render(
      <MemoryRouter initialEntries={['/settings']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('link', { name: /Download my data/ })).toHaveAttribute('href', '/settings/data')
  })

  it('says what is in the copy and what is not, then hands over the file', async () => {
    const api = open({ 'GET /api/account/data-export': reply(200, { about: 'A copy', parts: [] }) })

    expect(await screen.findByText(/It holds no password and nothing about anyone else\./)).toBeInTheDocument()
    expect(screen.getByText(/signed in within the last 15 minutes, and you can download it once an hour/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Download my data' }))

    expect(await screen.findByText(DATA_DOWNLOADED)).toBeInTheDocument()
    expect(created).toHaveLength(1)
    expect(await created[0].text()).toContain('A copy')
    expect(api.count('GET /api/account/data-export')).toBe(1)
    expect(api.unexpected).toEqual([])
  })

  it('shows the server\'s words and offers to sign out when a fresher sign-in is needed', async () => {
    open({
      'GET /api/account/data-export': reply(403, {
        status: 403,
        detail: 'To download your data, sign in again first. This keeps your data safe if you left a session open somewhere.',
      }),
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Download my data' }))
    expect(await screen.findByText(/sign in again first/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sign out to sign in again' })).toBeInTheDocument()
    expect(created).toHaveLength(0)
  })

  it('shows the wait when it was asked for a moment ago, without a sign-out button', async () => {
    open({
      'GET /api/account/data-export': reply(429, { status: 429, detail: 'You downloaded your data a moment ago. You can download it again in an hour.' }),
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Download my data' }))
    expect(await screen.findByText(/again in an hour/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Sign out to sign in again' })).not.toBeInTheDocument()
  })
})
