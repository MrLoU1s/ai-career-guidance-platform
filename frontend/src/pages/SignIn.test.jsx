import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'

const KEY = 'careerguidance.session'
const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

function stubFetch(status, body) {
  const fetchMock = vi.fn(() => Promise.resolve(new Response(JSON.stringify(body), { status })))
  vi.stubGlobal('fetch', fetchMock)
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
    stubFetch(200, { accessToken: 't3', tokenType: 'Bearer', expiresAt: future, role: 'ADMINISTRATOR' })
    await signIn()
    expect(await screen.findByRole('heading', { name: /Signed in as an administrator/ })).toBeInTheDocument()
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
    expect(await screen.findByRole('heading', { name: 'Create an account' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'Back to sign in' }))
    await userEvent.click(screen.getByRole('link', { name: 'Forgot password?' }))
    expect(await screen.findByRole('heading', { name: 'Reset your password' })).toBeInTheDocument()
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
