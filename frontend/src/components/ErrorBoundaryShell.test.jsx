import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { stubApi } from '../test/helpers.js'
import { SCREEN_FAILED } from './ErrorBoundary.jsx'

// A screen that cannot draw (T-26): Profile is replaced by one that throws, so the shell around it is the thing under test.
vi.mock('../pages/Profile.jsx', () => ({
  Profile: () => {
    throw new Error('a render error, with a name the student must never see')
  },
}))

let stub

afterEach(() => {
  expect(stub.unexpected).toEqual([])
})

describe('a screen that fails inside the student shell (T-26)', () => {
  it('leaves the navigation working, and a tab leaves the failure behind', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    saveSession({ accessToken: 't', expiresAt: new Date(Date.now() + 3_600_000).toISOString(), role: 'STUDENT' }, false)
    stub = stubApi({})
    render(
      <MemoryRouter initialEntries={['/profile']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('heading', { level: 1, name: SCREEN_FAILED })).toBeInTheDocument()
    expect(screen.queryByText(/render error/)).not.toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Main' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'Assistant' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Assistant' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: SCREEN_FAILED })).not.toBeInTheDocument()
  })
})
