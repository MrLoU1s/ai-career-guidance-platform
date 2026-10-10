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

  // Interview Practice (Sprint 4) has no page yet; CV Review does since task 5.4 (see its own test file).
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
  it('lists every student screen in the drawn order, with the module not built yet as text, not a link', () => {
    signedInAs('STUDENT')
    renderAt('/dashboard')
    const nav = screen.getByRole('navigation', { name: 'Main' })
    const links = within(nav)
      .getAllByRole('link')
      .map((link) => link.textContent)
    expect(links).toEqual(['Dashboard', 'Guidance', 'Recommendations', 'CV Review', 'Profile'])
    expect(within(nav).getByRole('link', { name: 'Recommendations' })).toHaveAttribute('href', '/recommendations')
    expect(within(nav).getByRole('link', { name: 'CV Review' })).toHaveAttribute('href', '/cv-review')
    // Interview Practice is Sprint 4: shown, disabled and labelled, never a link.
    const item = within(nav).getByText('Interview Practice')
    expect(item.closest('a')).toBeNull()
    expect(item.closest('[aria-disabled="true"]')).toHaveTextContent('Not available yet')
    // CV Review is built, so it carries no such label.
    expect(within(nav).getByText('CV Review').closest('[aria-disabled="true"]')).toBeNull()
  })

  it('shows four dashboard tiles, of which Career Guidance, Career Recommendations and CV Review are links', () => {
    signedInAs('STUDENT')
    renderAt('/dashboard')
    const main = screen.getByRole('main')
    expect(within(main).getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
      '/guidance',
      '/recommendations',
      '/cv-review',
    ])
    expect(within(main).getByText('CV Review').closest('[aria-disabled="true"]')).toBeNull()
    expect(within(main).getByText('Interview Practice').closest('[aria-disabled="true"]')).toHaveTextContent(
      'Not available yet',
    )
  })

  it('opens the CV Review screen from its navigation entry', async () => {
    stubApi({ 'GET /api/careers': reply(200, []), 'GET /api/profile': reply(200, {}) })
    signedInAs('STUDENT')
    renderAt('/dashboard')
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'CV Review' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'CV review' })).toBeInTheDocument()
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
    expect(fetchMock.mock.calls.length).toBe(callsBefore)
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
