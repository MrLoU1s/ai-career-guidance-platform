import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { CONSENT_SECTIONS } from '../consent.js'
import { reply, stubApi } from '../test/helpers.js'

// FR-12 as Decision 134 changed it (sprint-8e-specification.md): Google, or a name and an email; consent as one sentence with a link
// and a box; then a six-digit code, and after it the password.
let api
function open(routes = {}, path = '/create-account') {
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
  window.history.replaceState(null, '', '/')
})

async function fill({ name = 'Wanjiru Kamau', email = 'wanjiru.kamau@gmail.com', consent = true } = {}) {
  if (name) {
    await userEvent.type(screen.getByLabelText('Name'), name)
  }
  if (email) {
    await userEvent.type(screen.getByLabelText('Email'), email)
  }
  if (consent) {
    await userEvent.click(screen.getByRole('checkbox', { name: /I have read the consent statement/ }))
  }
  await userEvent.click(screen.getByRole('button', { name: 'Send me a code' }))
}

describe('create an account (FR-12 as Decision 134 changed it)', () => {
  it('is short: a name, an email, one sentence of consent with its box and one button, and no password', async () => {
    open()
    expect(screen.getByRole('heading', { level: 1, name: 'Create your account' })).toBeInTheDocument()
    expect(screen.getByLabelText('Name')).toHaveAttribute('autocomplete', 'name')
    expect(screen.getByLabelText('Email')).toHaveAttribute('type', 'email')
    expect(document.querySelector('input[type="password"]')).toBeNull()
    expect(screen.getAllByRole('checkbox')).toHaveLength(1)
    expect(screen.getByText(/and agree to my data being stored and used as it describes\./)).toBeInTheDocument()
    // the statement is not on this page: the button is the last thing in the form, and the link goes to a page of its own
    expect(document.getElementById('consent-statement')).toBeNull()
    // with Google not offered there is no Google button
    await waitFor(() => expect(api.calls).toContain('GET /api/auth/providers'))
    expect(screen.queryByRole('link', { name: 'Continue with Google' })).not.toBeInTheDocument()
  })

  it('links to the full statement, a page of its own that anyone can read without signing in (Decision 140)', async () => {
    open()
    const link = screen.getByRole('link', { name: 'the consent statement' })
    expect(link).toHaveAttribute('href', '/consent')
    // a new tab, so that what has been typed is still here when the student comes back
    expect(link).toHaveAttribute('target', '_blank')
    expect(link).toHaveAttribute('rel', expect.stringContaining('noopener'))
  })

  it('reads the whole statement on /consent without signing in: the four points, and every heading with its line', async () => {
    open({}, '/consent')
    expect(await screen.findByRole('heading', { level: 1, name: 'Consent statement' })).toBeInTheDocument()
    const sheet = document.getElementById('consent-statement')
    for (const title of ['What we keep', 'What leaves Kenya', 'No training', 'You can leave']) {
      expect(within(sheet).getByText(title)).toBeInTheDocument()
    }
    for (const section of CONSENT_SECTIONS) {
      expect(within(sheet).getByRole('button', { name: section.heading.replace(/\.$/, '') })).toBeInTheDocument()
      expect(within(sheet).getByText(section.summary)).toBeInTheDocument()
    }
    expect(screen.getByRole('link', { name: 'Create an account' })).toHaveAttribute('href', '/create-account')
    // version 10 names Google, the codes and the title
    const text = CONSENT_SECTIONS.map((section) => section.text).join(' ')
    expect(text).toMatch(/If you sign in with Google, the email address and name Google gives/)
    expect(text).toMatch(/the codes that prove the address is yours/)
    expect(text).not.toMatch(/links for setting/)
    expect(text).toMatch(/to give the conversation a short title/)
    expect(text).toMatch(/marked as still to file, in your record, or for interviews only/)
  })

  it('says what is missing beside each field before anything is sent', async () => {
    open()
    await fill({ name: '', email: '', consent: false })
    expect(screen.getByText('Enter your name')).toBeInTheDocument()
    expect(screen.getByText('Enter your email address')).toBeInTheDocument()
    expect(screen.getByText('Tick the box to say you agree first.')).toBeInTheDocument()
    expect(screen.getByLabelText('Name')).toHaveFocus()
    expect(api.calls).not.toContain('POST /api/auth/register')
  })

  it('sends the name, the address and the consent, then asks for the code with the same words whatever the address', async () => {
    open({ 'POST /api/auth/register': reply(202) })
    await fill()
    expect(api.bodyOf('POST /api/auth/register')).toEqual({ name: 'Wanjiru Kamau', email: 'wanjiru.kamau@gmail.com', consentAccepted: true })
    expect(await screen.findByRole('heading', { level: 1, name: 'Enter your code' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(
      'If wanjiru.kamau@gmail.com can be used, we have sent it a 6-digit code. It works once and expires in 10 minutes.',
    )
    // nothing on the screen says whether the address has an account
    expect(document.body.textContent).not.toMatch(/already|exists|registered/i)
    const code = screen.getByLabelText('Code')
    expect(code).toHaveAttribute('autocomplete', 'one-time-code')
    expect(code).toHaveAttribute('inputmode', 'numeric')
    expect(code).toHaveFocus()
    // a new code waits a minute
    expect(screen.getByRole('button', { name: 'Send a new code' })).toBeDisabled()
    expect(screen.getByRole('timer')).toHaveTextContent('Send a new code in 60 seconds.')
  })

  it('proves the code with the name and the consent, and goes on to choose a password', async () => {
    open({ 'POST /api/auth/register': reply(202), 'POST /api/auth/code/verify': reply(200, { token: 'step-token' }) })
    await fill()
    await userEvent.type(await screen.findByLabelText('Code'), '482 913')
    await userEvent.click(screen.getByRole('button', { name: 'Verify' }))
    expect(await screen.findByRole('heading', { level: 1, name: /password/i })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/auth/code/verify')).toEqual({
      email: 'wanjiru.kamau@gmail.com',
      purpose: 'register',
      code: '482913',
      name: 'Wanjiru Kamau',
      consentAccepted: true,
    })
  })

  it("says a wrong or expired code in the server's one sentence, clears the box and offers a new one", async () => {
    open({
      'POST /api/auth/register': reply(202),
      'POST /api/auth/code/verify': reply(400, { status: 400, detail: 'That code is not right, or it has expired. Check it, or ask for a new one.' }),
    })
    await fill()
    await userEvent.click(await screen.findByRole('button', { name: 'Verify' }))
    expect(screen.getByText('Enter the 6-digit code from the email.')).toBeInTheDocument()
    expect(api.calls).not.toContain('POST /api/auth/code/verify')
    await userEvent.type(screen.getByLabelText('Code'), '000000')
    await userEvent.click(screen.getByRole('button', { name: 'Verify' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('That code is not right, or it has expired. Check it, or ask for a new one.')
    expect(screen.getByLabelText('Code')).toHaveValue('')
    expect(screen.getByRole('button', { name: 'Send a new code' })).toBeInTheDocument()
  })

  it('offers "Continue with Google" when the server offers it, as a link the server starts', async () => {
    open({ 'GET /api/auth/providers': reply(200, { google: true }) })
    expect(await screen.findByRole('link', { name: 'Continue with Google' })).toHaveAttribute('href', '/api/auth/google/start')
    expect(screen.getByText('or use your email')).toBeInTheDocument()
  })

  it('after a first Google sign-in, makes the account only when the consent is ticked and "Create my account" is pressed', async () => {
    const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
    window.history.replaceState(null, '', '/create-account#google=new&pending=p.sig&email=wanjiru.kamau%40gmail.com&name=Wanjiru%20Kamau')
    open({ 'POST /api/auth/google/complete': reply(200, { accessToken: 'g2', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' }) })
    expect(window.location.hash).toBe('')
    expect(screen.getByText('Wanjiru Kamau')).toBeInTheDocument()
    expect(screen.getByText('wanjiru.kamau@gmail.com')).toBeInTheDocument()
    expect(screen.queryByLabelText('Name')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Create my account' }))
    expect(screen.getByText('Tick the box to say you agree first.')).toBeInTheDocument()
    expect(api.calls).not.toContain('POST /api/auth/google/complete')
    await userEvent.click(screen.getByRole('checkbox', { name: /I have read the consent statement/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Create my account' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Assistant' })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/auth/google/complete')).toEqual({ pending: 'p.sig', consentAccepted: true })
    expect(JSON.parse(window.sessionStorage.getItem('careerguidance.session')).accessToken).toBe('g2')
  })
})
