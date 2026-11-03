import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { bodyOf, respond, stubFetch } from '../test/helpers.js'
import { RULES } from '../auth/passwordRules.js'
import { INVALID_LINK_MESSAGE, MISMATCH_MESSAGE, PASSWORD_SET_NOTICE } from './SetPassword.jsx'

// Deliberately recognisable, and long enough that a stray copy of it anywhere would be unmistakable.
const TOKEN = 'TOKEN-abc123_XYZ-9876543210-must-never-leak'

/** Opens /set-password as the emailed link does: the token in the fragment. The router is in memory, so the
 * app must read the browser's own address (window.location), as it does under BrowserRouter. */
function openLink(fragment = `#token=${TOKEN}`) {
  window.history.replaceState(null, '', `/set-password${fragment}`)
  return render(
    <StrictMode>
      <MemoryRouter initialEntries={['/set-password']}>
        <App />
      </MemoryRouter>
    </StrictMode>,
  )
}

const STRONG = 'Mango-Lorry-Sunrise-42'

// Pasted, not typed key by key: the tests about typing type; these are about what is sent.
async function fill(label, text) {
  await userEvent.click(screen.getByLabelText(label))
  await userEvent.paste(text)
}

async function submit(password, confirmation = password) {
  await fill('New password', password)
  await fill('Confirm new password', confirmation)
  await userEvent.click(screen.getByRole('button', { name: 'Set password' }))
}

function storageDump() {
  return JSON.stringify([{ ...window.localStorage }, { ...window.sessionStorage }])
}

describe('set password (FR-11 step 2, shared with FR-12; screen S4)', { timeout: 30_000 }, () => {
  it("keeps the invalid-link message identical to the backend's (InvalidLinkException.MESSAGE)", () => {
    const java = readFileSync(
      join(
        import.meta.dirname,
        '../../../backend/src/main/java/com/careerguidance/backend/account/InvalidLinkException.java',
      ),
      'utf8',
    )
    expect(java.match(/MESSAGE = "([^"]+)"/)[1]).toBe(INVALID_LINK_MESSAGE)
  })

  it('takes the token out of the address bar and history as soon as the page opens', () => {
    openLink()
    expect(window.location.hash).toBe('')
    expect(window.location.href).not.toContain(TOKEN)
    expect(window.location.pathname).toBe('/set-password')
  })

  it('keeps the token out of storage, the console and every request but the one POST body', async () => {
    const console_ = ['log', 'info', 'warn', 'error', 'debug'].map((method) => vi.spyOn(console, method))
    const fetchMock = stubFetch(respond(204))
    openLink()
    await submit(STRONG)

    // The one request: to the fixed path, with the token in its JSON body and nowhere in the URL or headers.
    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/password')
    expect(init.method).toBe('POST')
    expect(bodyOf(fetchMock)).toEqual({ token: TOKEN, newPassword: STRONG })
    expect(url).not.toContain(TOKEN)
    expect(JSON.stringify(init.headers)).not.toContain(TOKEN)

    // Nowhere else.
    await screen.findByRole('heading', { name: 'Sign in' })
    expect(storageDump()).not.toContain(TOKEN)
    expect(window.location.href).not.toContain(TOKEN)
    for (const spy of console_) {
      expect(JSON.stringify(spy.mock.calls)).not.toContain(TOKEN)
    }
    expect(document.body.innerHTML).not.toContain(TOKEN)
  })

  it('does not sign the student in: after a success it shows the sign-in page with a notice (FR-11 rule 11)', async () => {
    stubFetch(respond(204))
    openLink()
    await submit(STRONG)
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(PASSWORD_SET_NOTICE)
    expect(storageDump()).not.toContain('accessToken')
  })

  it("shows the server's refusal under its field, keeps the link usable, and the same token then works", async () => {
    const common = 'This password is too common or too easy to guess. Choose a different one.'
    const fetchMock = stubFetch(
      respond(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [{ field: 'newPassword', message: common }],
      }),
      respond(204),
    )
    openLink()
    await submit('Password123!')
    expect(await screen.findByText(common, { selector: '#password-error' })).toBeInTheDocument()
    expect(screen.getByLabelText('New password')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByText(INVALID_LINK_MESSAGE)).not.toBeInTheDocument()

    await userEvent.clear(screen.getByLabelText('New password'))
    await userEvent.clear(screen.getByLabelText('Confirm new password'))
    await submit(STRONG)
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(bodyOf(fetchMock, 0).token).toBe(TOKEN)
    expect(bodyOf(fetchMock, 1).token).toBe(TOKEN)
  })

  it.each([
    ['a reused, expired or superseded link', { status: 400, detail: INVALID_LINK_MESSAGE }],
    ['an altered link the server rejects by size', {
      status: 400,
      detail: 'One or more fields are invalid.',
      errors: [{ field: 'token', message: 'size must be between 0 and 100' }],
    }],
  ])('shows the one invalid-link message for %s, drops the form and offers a way out', async (_case, problem) => {
    stubFetch(respond(400, problem))
    openLink()
    await submit(STRONG)
    expect(await screen.findByRole('alert')).toHaveTextContent(INVALID_LINK_MESSAGE)
    expect(screen.queryByLabelText('New password')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Forgot password?' })).toHaveAttribute('href', '/forgot-password')
  })

  it.each([
    ['no fragment at all', ''],
    ['a fragment without a token', '#other=value'],
    ['an empty token', '#token='],
  ])('shows the invalid-link message without any request for %s', (_case, fragment) => {
    const fetchMock = stubFetch()
    openLink(fragment)
    expect(screen.getByRole('alert')).toHaveTextContent(INVALID_LINK_MESSAGE)
    expect(screen.queryByLabelText('New password')).not.toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it("names the rule in the server's own words (PasswordRules.java)", () => {
    const java = readFileSync(
      join(import.meta.dirname, '../../../backend/src/main/java/com/careerguidance/backend/auth/PasswordRules.java'),
      'utf8',
    )
    const serverWords = [...java.matchAll(/^\s+[A-Z]+\("([^"]+)"\)/gm)].map((match) => match[1])
    const capitalise = (text) => text.charAt(0).toUpperCase() + text.slice(1)
    expect(serverWords.map(capitalise)).toEqual(RULES.map((rule) => rule.label))
  })

  it('ticks each rule as it is met, and keeps the button off until every rule is met and the two match', async () => {
    openLink()
    const button = screen.getByRole('button', { name: 'Set password' })
    const rules = within(screen.getByRole('list', { name: 'Your password needs' }))
    expect(button).toBeDisabled()
    expect(rules.getByText('12 to 64 characters')).toHaveTextContent('(not yet)')

    await userEvent.type(screen.getByLabelText('New password'), 'mango')
    expect(rules.getByText('A lower-case letter')).toHaveTextContent('(done)')
    expect(rules.getByText('An upper-case letter')).toHaveTextContent('(not yet)')
    await userEvent.type(screen.getByLabelText('New password'), '-Lorry-Sunrise-42')
    for (const rule of RULES) {
      expect(rules.getByText(rule.label)).toHaveTextContent('(done)')
    }
    expect(button).toBeDisabled()

    await userEvent.type(screen.getByLabelText('Confirm new password'), 'mango-Lorry-Sunrise-43')
    expect(screen.getByText(MISMATCH_MESSAGE)).toBeInTheDocument()
    expect(screen.getByLabelText('Confirm new password')).toHaveAttribute('aria-invalid', 'true')
    expect(button).toBeDisabled()

    await userEvent.clear(screen.getByLabelText('Confirm new password'))
    await userEvent.type(screen.getByLabelText('Confirm new password'), 'mango-Lorry-Sunrise-42')
    expect(screen.queryByText(MISMATCH_MESSAGE)).not.toBeInTheDocument()
    expect(button).toBeEnabled()
  })

  it('never submits a mismatch or a password that breaks the rule, even by Enter', async () => {
    const fetchMock = stubFetch(respond(204))
    openLink()
    await userEvent.type(screen.getByLabelText('New password'), STRONG)
    await userEvent.type(screen.getByLabelText('Confirm new password'), `${STRONG}x{Enter}`)
    await userEvent.clear(screen.getByLabelText('New password'))
    await userEvent.clear(screen.getByLabelText('Confirm new password'))
    await userEvent.type(screen.getByLabelText('New password'), 'short')
    await userEvent.type(screen.getByLabelText('Confirm new password'), 'short{Enter}')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('shows and hides each password with its own toggle', async () => {
    openLink()
    const field = screen.getByLabelText('New password')
    const confirm = screen.getByLabelText('Confirm new password')
    expect(field).toHaveAttribute('type', 'password')
    await userEvent.click(screen.getByRole('button', { name: 'Show new password' }))
    expect(field).toHaveAttribute('type', 'text')
    expect(confirm).toHaveAttribute('type', 'password')
    expect(screen.getByRole('button', { name: 'Hide new password' })).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(screen.getByRole('button', { name: 'Show confirmation' }))
    expect(confirm).toHaveAttribute('type', 'text')
  })

  it('works the meter out in the browser and sends nothing while the student types', async () => {
    const fetchMock = stubFetch()
    openLink()
    await userEvent.type(screen.getByLabelText('New password'), 'Kilifi')
    expect(screen.getByText(/Strength:/)).toHaveTextContent('Strength: Weak')
    await userEvent.type(screen.getByLabelText('New password'), '#Mango7')
    expect(screen.getByText(/Strength:/)).toHaveTextContent('Strength: Medium')
    await userEvent.type(screen.getByLabelText('New password'), ' and two lorries')
    expect(screen.getByText(/Strength:/)).toHaveTextContent('Strength: Strong')
    await userEvent.type(screen.getByLabelText('Confirm new password'), 'Kilifi#Mango7')
    expect(fetchMock).not.toHaveBeenCalled()
  })
})
