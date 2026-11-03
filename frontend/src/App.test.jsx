import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import * as api from './api.js'
import { App } from './App.jsx'
import { loadSession, saveSession } from './auth/session.js'
import { reply, stubApi } from './test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

function signedInAs(role, keep = false) {
  saveSession({ accessToken: `token-${role}`, expiresAt: future, role }, keep)
}

function renderAt(path) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

function stubFetch(status, body) {
  const fetchMock = vi.fn(() =>
    Promise.resolve(new Response(body === undefined ? null : JSON.stringify(body), { status })),
  )
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

describe('role routing (NFR-05, client half; the specification rule R5)', () => {
  it('sends a signed-out visitor to sign-in from any student or administrator screen', () => {
    renderAt('/dashboard')
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('sends a signed-out visitor to sign-in from /admin', () => {
    renderAt('/admin')
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('keeps a student out of the administrator page', () => {
    signedInAs('STUDENT')
    renderAt('/admin')
    expect(screen.getByRole('heading', { name: 'Welcome' })).toBeInTheDocument()
    expect(screen.queryByText(/Signed in as an administrator/)).not.toBeInTheDocument()
  })

  it('links the three administrator screens (Decisions 54, 55, 56)', () => {
    signedInAs('ADMINISTRATOR')
    renderAt('/admin')
    const main = screen.getByRole('main')
    expect(within(main).getByText('Choose an administrator function.')).toBeInTheDocument()
    expect(within(main).getByRole('link', { name: 'Accounts' })).toHaveAttribute('href', '/admin/accounts')
    expect(within(main).getByRole('link', { name: 'Personal data' })).toHaveAttribute('href', '/admin/personal-data')
    expect(within(main).getByRole('link', { name: 'Careers data and knowledge base' })).toHaveAttribute(
      'href',
      '/admin/careers',
    )
    expect(within(main).getAllByRole('link')).toHaveLength(3)
    expect(within(main).queryByText('Not available yet')).not.toBeInTheDocument()
    expect(within(main).getAllByRole('button').map((button) => button.textContent)).toEqual(['Sign out'])
  })

  it.each(['/admin/accounts', '/admin/personal-data', '/admin/careers'])('sends a signed-out visitor from %s to sign-in', (path) => {
    renderAt(path)
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it.each(['/admin/accounts', '/admin/personal-data', '/admin/careers'])('keeps a student out of %s', (path) => {
    signedInAs('STUDENT')
    renderAt(path)
    expect(screen.getByRole('heading', { name: 'Welcome' })).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Administrator' })).not.toBeInTheDocument()
  })

  it.each(['/create-account', '/forgot-password'])('sends a signed-in user away from %s to their home', (path) => {
    signedInAs('STUDENT')
    renderAt(path)
    expect(screen.getByRole('heading', { name: 'Welcome' })).toBeInTheDocument()
  })

  it('keeps an administrator out of the student screens', () => {
    signedInAs('ADMINISTRATOR')
    renderAt('/dashboard')
    expect(screen.getByRole('heading', { name: /Signed in as an administrator/ })).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
  })

  it('sends a signed-in user away from sign-in to their home', () => {
    signedInAs('STUDENT')
    renderAt('/sign-in')
    expect(screen.getByRole('heading', { name: 'Welcome' })).toBeInTheDocument()
  })

  // Interview Practice lives at /interview (item G3, see its own test files); these addresses are not routes.
  it.each(['/interview-practice', '/nowhere'])(
    'has no page at %s: it redirects home',
    (path) => {
      signedInAs('STUDENT')
      renderAt(path)
      expect(screen.getByRole('heading', { name: 'Welcome' })).toBeInTheDocument()
    },
  )
})

describe('the navigation (Figures 4.10, 4.11, 4.15; Decision 53, D1)', () => {
  it('lists every student screen in the drawn order, each a link, none marked as unavailable', () => {
    signedInAs('STUDENT')
    renderAt('/dashboard')
    const nav = screen.getByRole('navigation', { name: 'Main' })
    const links = within(nav)
      .getAllByRole('link')
      .map((link) => link.textContent)
    expect(links).toEqual(['Dashboard', 'Guidance', 'Recommendations', 'CV Coaching', 'Interview Practice', 'Profile'])
    expect(within(nav).getByRole('link', { name: 'Recommendations' })).toHaveAttribute('href', '/recommendations')
    expect(within(nav).getByRole('link', { name: 'CV Coaching' })).toHaveAttribute('href', '/cv-coaching')
    // Interview Practice is built (item G3): a link to its screen, and no module is labelled "Not available yet".
    expect(within(nav).getByRole('link', { name: 'Interview Practice' })).toHaveAttribute('href', '/interview')
    expect(nav.textContent).not.toContain('Not available yet')
    expect(nav.querySelector('[aria-disabled="true"]')).toBeNull()
  })

  it('shows four dashboard tiles and the interest check, all of them links', () => {
    signedInAs('STUDENT')
    renderAt('/dashboard')
    const main = screen.getByRole('main')
    expect(within(main).getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
      '/guidance',
      '/recommendations',
      '/cv-coaching',
      '/interview',
      // Decision 83(d): the interest check is reached from the Dashboard, apart from the four modules
      '/interests',
    ])
    expect(main.textContent).not.toContain('Not available yet')
    expect(main.querySelector('[aria-disabled="true"]')).toBeNull()
  })

  it('opens the CV Coaching screen from its navigation entry', async () => {
    stubApi({ 'GET /api/careers': reply(200, []), 'GET /api/profile': reply(200, {}) })
    signedInAs('STUDENT')
    renderAt('/dashboard')
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'CV Coaching' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'CV coaching' })).toBeInTheDocument()
  })

  it('shows the saved programme, loaded from the profile (UC-01; the Figure 4.10 interpretation)', async () => {
    stubFetch(200, { declaredSkills: [], interests: [], courseHistory: { programme: 'BSc Informatics', courses: [] }, personalConstraints: [] })
    signedInAs('STUDENT')
    renderAt('/dashboard')
    expect(await screen.findByText('BSc Informatics. Choose where to continue.')).toBeInTheDocument()
  })

  it('shows no name, since none is stored (D11)', () => {
    signedInAs('STUDENT')
    renderAt('/dashboard')
    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Welcome')
  })
})

describe('sign-out and ended sessions (FR-01 rules 4, 5 and 8)', () => {
  it('signs a student out by discarding the token, with no server call', async () => {
    const fetchMock = stubFetch(200, {})
    signedInAs('STUDENT', true)
    renderAt('/dashboard')
    await screen.findByRole('heading', { name: 'Welcome' })
    const callsBefore = fetchMock.mock.calls.length
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(loadSession()).toBeNull()
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0)
    // The dashboard's own reads may still be landing; signing out itself sends nothing (a sign-out call would not be a GET).
    expect(fetchMock.mock.calls.slice(callsBefore).filter(([, init]) => (init?.method ?? 'GET') !== 'GET')).toEqual([])
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('signs an administrator out the same way', async () => {
    signedInAs('ADMINISTRATOR')
    renderAt('/admin')
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(loadSession()).toBeNull()
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('returns to sign-in with a notice when the server refuses the token (a tampered or revoked token)', async () => {
    stubFetch(401, { status: 401, detail: 'A valid sign-in is required.' })
    signedInAs('STUDENT', true)
    renderAt('/dashboard')
    await act(() => api.getProfile().catch(() => {}))
    expect(loadSession()).toBeNull()
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Your session has ended. Sign in again.')
  })
})
