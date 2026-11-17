import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'

const KEY = 'careerguidance.session'
const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

/**
 * One answer for every call but the page's own question of which other sign-in ways are offered (Decision 134), which is answered
 * outside the mock, so a test's call numbers are those of what the student did. `google` says whether Google is offered.
 */
function stubFetch(status, body, google = false) {
  const fetchMock = vi.fn(() => Promise.resolve(new Response(JSON.stringify(body), { status })))
  vi.stubGlobal('fetch', (url, init) =>
    url === '/api/auth/providers' ? Promise.resolve(new Response(JSON.stringify({ google }), { status: 200 })) : fetchMock(url, init),
  )
  return fetchMock
}

async function signIn({ keep = false } = {}) {
  render(
    <MemoryRouter initialEntries={['/sign-in']}>
      <App />
    </MemoryRouter>,
  )
  await userEvent.type(screen.getByLabelText('Email'), 'a.student@strathmore.edu')
  await userEvent.type(screen.getByLabelText('Password'), 'correct horse')
  if (keep) {
    await userEvent.click(screen.getByLabelText('Keep me signed in'))
  }
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

describe('sign-in (FR-01; Figure 4.9)', () => {
  it('says what is missing beside an empty field, in plain words, and sends nothing (T-16, W-03)', async () => {
    const fetchMock = stubFetch(200, {})
    render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Enter your email address')).toBeInTheDocument()
    expect(screen.getByText('Enter your password')).toBeInTheDocument()
    expect(screen.getByLabelText('Email')).toHaveFocus()
    expect(screen.queryByText(/must not be/)).not.toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('sends keepSignedIn and lands a student on the assistant, token in sessionStorage', async () => {
    const fetchMock = stubFetch(200, { accessToken: 't1', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' })
    await signIn()
    expect(JSON.parse(fetchMock.mock.calls[0][1].body).keepSignedIn).toBe(false)
    expect(await screen.findByRole('heading', { level: 1, name: 'Assistant' })).toBeInTheDocument()
    expect(window.sessionStorage.getItem(KEY)).not.toBeNull()
    expect(window.localStorage.getItem(KEY)).toBeNull()
  })

  it('keeps the token in localStorage when "Keep me signed in" is ticked', async () => {
    const fetchMock = stubFetch(200, { accessToken: 't2', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' })
    await signIn({ keep: true })
    expect(JSON.parse(fetchMock.mock.calls[0][1].body).keepSignedIn).toBe(true)
    await screen.findByRole('heading', { level: 1, name: 'Assistant' })
    expect(window.localStorage.getItem(KEY)).not.toBeNull()
    expect(window.sessionStorage.getItem(KEY)).toBeNull()
  })

  it('lands an administrator on the administrator page', async () => {
    // The administrator's home reads today's numbers (Decision 154), so that request is answered with the shape the server sends
    const overview = {
      accounts: { total: 1, students: 0, newToday: 0, newLast7Days: 0, pendingDeletion: 0, deactivated: 0, waitingForPassword: 0 },
      tokens: { usedToday: 0, dailyBudget: 3000000, perStudentBudget: 400000, callsToday: 0 },
      emails: { sentLastDay: 0, limit: 80 },
      signUp: { open: true, setHere: false },
      versions: { knowledgeBase: '0.48.0', careers: '1.4.0', consent: 12 },
    }
    vi.stubGlobal('fetch', (url) =>
      Promise.resolve(
        url === '/api/auth/providers'
          ? new Response(JSON.stringify({ google: false }), { status: 200 })
          : url === '/api/admin/overview'
            ? new Response(JSON.stringify(overview), { status: 200 })
            : new Response(JSON.stringify({ accessToken: 't3', tokenType: 'Bearer', expiresAt: future, role: 'ADMINISTRATOR' }), { status: 200 }),
      ),
    )
    await signIn()
    // the administrator lands on the overview, in the administrator's shell
    expect(await screen.findByRole('heading', { name: 'Overview' })).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Administrator' })).toBeInTheDocument()
    expect(await screen.findByText('Tokens used')).toBeInTheDocument()
  })

  it("shows the server's one sign-in message as sent, and stores nothing", async () => {
    stubFetch(401, { status: 401, detail: 'Email or password is incorrect.' })
    await signIn()
    expect(await screen.findByRole('alert')).toHaveTextContent(/^Email or password is incorrect\.$/)
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0)
  })

  it('offers "Forgot password?" and "Create account", the two links Figure 4.9 gains (FR-11, FR-12)', async () => {
    render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    expect(screen.getByRole('link', { name: 'Forgot password?' })).toHaveAttribute('href', '/forgot-password')
    expect(screen.getByRole('link', { name: 'Create account' })).toHaveAttribute('href', '/create-account')
    await userEvent.click(screen.getByRole('link', { name: 'Create account' }))
    expect(await screen.findByRole('heading', { name: 'Create your account' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'Sign in' }))
    await userEvent.click(screen.getByRole('link', { name: 'Forgot password?' }))
    expect(await screen.findByRole('heading', { name: 'Reset your password' })).toBeInTheDocument()
  })

  it('offers "Continue with Google" only when the server says Google is offered, as a link the server starts (Decision 134)', async () => {
    stubFetch(200, {}, true)
    const view = render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('link', { name: 'Continue with Google' })).toHaveAttribute('href', '/api/auth/google/start')
    view.unmount()
    stubFetch(200, {}, false)
    render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    await screen.findByRole('heading', { name: 'Sign in' })
    expect(screen.queryByRole('link', { name: 'Continue with Google' })).not.toBeInTheDocument()
  })

  it('takes the session a return from Google left in the address, removes it from the address, and lands on the assistant', async () => {
    stubFetch(200, [])
    window.history.replaceState(null, '', `/sign-in#google=ok&token=g1&expiresAt=${encodeURIComponent(future)}&role=STUDENT`)
    render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('heading', { level: 1, name: 'Assistant' })).toBeInTheDocument()
    expect(JSON.parse(window.sessionStorage.getItem(KEY)).accessToken).toBe('g1')
    expect(window.localStorage.getItem(KEY)).toBeNull()
    expect(window.location.hash).toBe('')
  })

  it('says only that Google sign-in did not work when it did not, with no reason', async () => {
    stubFetch(200, {})
    window.history.replaceState(null, '', '/sign-in#google=failed')
    render(
      <MemoryRouter initialEntries={['/sign-in']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('alert')).toHaveTextContent('Google sign-in did not work. Try again, or use your email address.')
    expect(window.location.hash).toBe('')
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0)
  })

  it('shows a field message under the field it names', async () => {
    stubFetch(400, {
      status: 400,
      detail: 'One or more fields are invalid.',
      errors: [{ field: 'email', message: 'must be a well-formed email address' }],
    })
    await signIn()
    expect(await screen.findByText('must be a well-formed email address')).toBeInTheDocument()
    expect(screen.getByLabelText('Email')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
