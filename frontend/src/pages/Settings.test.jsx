import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { DEFAULTS, STORAGE_KEY, applyAppearance, resetAppearance } from '../appearance.js'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

// Settings (design-system.md §24; Decision 128): Appearance, then the account, the signed-in devices and deleting the account.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

function open(path = '/settings', routes = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/account/deletion': reply(200, { deletionDueAt: null }),
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: null, personalConstraints: [] }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const root = document.documentElement

beforeEach(() => {
  resetAppearance()
})

afterEach(() => {
  window.localStorage.clear()
  window.sessionStorage.clear()
  for (const attribute of [...root.attributes].filter((one) => one.name.startsWith('data-'))) {
    root.removeAttribute(attribute.name)
  }
})

describe('reaching Settings', () => {
  it('is a link on the Profile, with the gear, and the Profile no longer holds the account', async () => {
    open('/you', { 'GET /api/record': reply(200, { entries: [], stories: [] }) })
    const bar = within(await screen.findByRole('banner'))
    const link = await bar.findByRole('link', { name: 'Settings' })
    expect(link).toHaveAttribute('href', '/settings')
    // and the sidebar's foot has it too, from 1024 px
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Settings' })).toHaveAttribute('href', '/settings')
    expect(link.querySelector('svg')).toHaveAttribute('aria-hidden', 'true')
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Signed-in devices' })).not.toBeInTheDocument()
  })

  it('has its heading, its arrow back to the Profile in the bar, and leaves the Profile tab marked', async () => {
    open()
    expect(await screen.findByRole('heading', { level: 1, name: 'Settings' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to You' })).toHaveAttribute('href', '/you')
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getAllByRole('link', { name: 'You' })[0]).toHaveAttribute('aria-current', 'true')
    expect(document.title).toBe('Settings · TunzaCV')
  })
})

describe('the index (the redesign, phase 5)', () => {
  it('groups its rows, each opening a short screen, and puts Sign out and Delete last and apart', async () => {
    open('/settings')
    await screen.findByRole('heading', { level: 1, name: 'Settings' })
    const names = screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent)
    expect(names).toEqual(['Personalise', 'Privacy and data', 'About'])
    const link = (name) => within(screen.getByRole('main')).getByRole('link', { name: new RegExp(name) })
    expect(link('Account')).toHaveAttribute('href', '/settings/account')
    expect(link('Appearance')).toHaveAttribute('href', '/settings/appearance')
    expect(link('Memory')).toHaveAttribute('href', '/settings/memory')
    expect(link('Signed-in devices')).toHaveAttribute('href', '/settings/devices')
    expect(link('Consent statement')).toHaveAttribute('href', '/settings/consent')
    expect(link('Sources and credits')).toHaveAttribute('href', '/sources')
    expect(link('TunzaCV')).toHaveAttribute('href', '/settings/about')
    expect(link('Delete my account')).toHaveAttribute('href', '/settings/delete')
    expect(screen.getByRole('button', { name: /Sign out/ })).toBeInTheDocument()
    // Decision 154: a student can download their own data, from Privacy and data; the platform still has no notifications to switch
    expect(link('Download my data')).toHaveAttribute('href', '/settings/data')
    expect(screen.queryByText(/Notifications/)).not.toBeInTheDocument()
  })

  it('signs out from its row', async () => {
    open('/settings')
    await userEvent.click(await screen.findByRole('button', { name: /Sign out/ }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })
})

describe('Appearance', () => {
  it('starts on the defaults: warm, matching the device, nothing sent', async () => {
    open('/settings/appearance')
    const looks = await screen.findByRole('radiogroup', { name: 'Look' })
    expect(within(looks).getByRole('radio', { name: /Warm/ })).toBeChecked()
    expect(within(screen.getByRole('radiogroup', { name: 'Light or dark' })).getByRole('radio', { name: 'Automatic' })).toBeChecked()
    expect(within(screen.getByRole('radiogroup', { name: 'Text size in conversations' })).getByRole('radio', { name: 'Default' })).toBeChecked()
    expect(screen.getByRole('radio', { name: 'Forest' })).toBeChecked()
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('applies a choice at once to the page and keeps it on the device, and a reset puts the defaults back', async () => {
    const user = userEvent.setup()
    open('/settings/appearance')
    await screen.findByRole('radiogroup', { name: 'Look' })

    await user.click(screen.getByRole('radio', { name: 'Dark' }))
    await user.click(screen.getByRole('radio', { name: /Cool/ }))
    await user.click(screen.getByRole('radio', { name: 'Plum' }))
    await user.click(within(screen.getByRole('radiogroup', { name: 'Text size in conversations' })).getByRole('radio', { name: 'Largest' }))
    await user.click(within(screen.getByRole('radiogroup', { name: 'Headings' })).getByRole('radio', { name: 'Large' }))
    await user.click(screen.getByRole('radio', { name: 'Compact' }))
    await user.click(screen.getByRole('radio', { name: 'Flat' }))
    expect(root).toHaveAttribute('data-mode', 'dark')
    expect(root).toHaveAttribute('data-scheme', 'dark')
    expect(root).toHaveAttribute('data-palette', 'cool')
    expect(root).toHaveAttribute('data-accent', 'plum')
    expect(root).toHaveAttribute('data-text', 'largest')
    expect(root).toHaveAttribute('data-headings', 'large')
    expect(root).toHaveAttribute('data-density', 'compact')
    expect(root).toHaveAttribute('data-chat', 'flat')
    expect(JSON.parse(window.localStorage.getItem(STORAGE_KEY))).toMatchObject({ mode: 'dark', palette: 'cool', accent: 'plum', text: 'largest' })

    await user.click(screen.getByRole('switch', { name: /Show the assistant’s avatar/ }))
    expect(root).toHaveAttribute('data-avatar', 'off')

    await user.click(screen.getByRole('button', { name: 'Reset to the defaults' }))
    expect(root).toHaveAttribute('data-mode', 'auto')
    expect(root).toHaveAttribute('data-palette', 'warm')
    expect(root).toHaveAttribute('data-accent', 'auto')
    expect(root).toHaveAttribute('data-headings', 'default')
    expect(root).toHaveAttribute('data-fields', 'on')
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('sets the typeface for the interface and the answers together, each row in its own face, and motion', async () => {
    const user = userEvent.setup()
    open('/settings/appearance')
    const faces = await screen.findByRole('radiogroup', { name: 'Typeface' })
    expect(within(faces).getAllByRole('radio').map((radio) => radio.textContent)).toEqual([
      expect.stringContaining('Standard'),
      expect.stringContaining('Inter'),
      expect.stringContaining('Nunito'),
      expect.stringContaining('Lora'),
      expect.stringContaining('Atkinson Hyperlegible'),
    ])
    await user.click(within(faces).getByRole('radio', { name: /Lora/ }))
    expect(root).toHaveAttribute('data-font-response', 'lora')
    expect(root).toHaveAttribute('data-font-ui', 'lora')
    await user.click(screen.getByRole('radio', { name: 'Reduce motion' }))
    expect(root).toHaveAttribute('data-motion', 'reduced')
  })

  it('moves among the choices with the arrow keys, one Tab stop for each group', async () => {
    const user = userEvent.setup()
    open('/settings/appearance')
    const group = await screen.findByRole('radiogroup', { name: 'Light or dark' })
    const radios = within(group).getAllByRole('radio')
    expect(radios.map((radio) => radio.tabIndex)).toEqual([0, -1, -1])
    radios[0].focus()
    await user.keyboard('{ArrowRight}')
    expect(radios[1]).toHaveFocus()
    expect(radios[1]).toBeChecked()
    expect(root).toHaveAttribute('data-mode', 'light')
  })

  it('offers four looks and twelve accents, and draws a live preview of a message and an answer', async () => {
    open('/settings/appearance')
    const looks = await screen.findByRole('radiogroup', { name: 'Look' })
    expect(within(looks).getAllByRole('radio').map((radio) => radio.textContent)).toEqual([
      expect.stringContaining('Warm'),
      expect.stringContaining('Plain'),
      expect.stringContaining('Cool'),
      expect.stringContaining('High contrast'),
    ])
    expect(within(screen.getByRole('radiogroup', { name: 'Accent' })).getAllByRole('radio')).toHaveLength(12)
    expect(screen.getByRole('region', { name: 'Preview' })).toHaveClass('transcript')
  })
})

describe('Account', () => {
  it('shows the name and email, saves a changed name, and sends a link rather than changing a password in the page', async () => {
    const user = userEvent.setup()
    open('/settings/account', {
      'GET /api/account/me': reply(200, { email: 'amina@students.example', name: 'Amina', addressAs: 'FIRST_NAME' }),
      'PUT /api/account/me': reply(200, { email: 'amina@students.example', name: 'Amina Wanjiru', addressAs: 'FIRST_NAME' }),
      'POST /api/auth/password-reset': reply(202),
    })
    const name = await screen.findByLabelText('Name')
    await waitFor(() => expect(name).toHaveValue('Amina'))
    expect(screen.getByText('amina@students.example')).toBeInTheDocument()
    await user.clear(name)
    await user.type(name, 'Amina Wanjiru{Enter}')
    await waitFor(() => expect(api.count('PUT /api/account/me')).toBe(1))
    expect(api.bodyOf('PUT /api/account/me')).toEqual({ name: 'Amina Wanjiru', addressAs: 'FIRST_NAME' })

    await user.click(screen.getByRole('radio', { name: 'Nothing' }))
    await waitFor(() => expect(api.count('PUT /api/account/me')).toBe(2))

    await user.click(screen.getByRole('button', { name: /Password/ }))
    // a code, not a link (Decision 134): the next step asks for it in place
    expect(await screen.findByRole('heading', { level: 1, name: 'Enter your code' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(/we have sent it a 6-digit code/)
    expect(api.bodyOf('POST /api/auth/password-reset')).toEqual({ email: 'amina@students.example' })
  })
})

describe('the account screens (they were the Profile’s until Decision 128)', () => {
  it('asks once in the page, ends every sign-in through the server, and lands on the sign-in page', async () => {
    open('/settings/devices', { 'POST /api/account/sign-out-everywhere': reply(204) })
    const panel = await screen.findByRole('region', { name: 'Signed-in devices' })

    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    expect(within(panel).getByText('This ends every sign-in, on this device too. Your data stays as it is.')).toBeInTheDocument()
    await userEvent.click(within(panel).getByRole('button', { name: 'Cancel' }))
    expect(api.count('POST /api/account/sign-out-everywhere')).toBe(0)

    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out everywhere' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('You are signed out on every device. Sign in again to carry on.')
    expect(api.count('POST /api/account/sign-out-everywhere')).toBe(1)
  })

  it('says why when the server cannot be reached, and stays signed in', async () => {
    open('/settings/devices', { 'POST /api/account/sign-out-everywhere': reply(500, { status: 500, detail: 'Something went wrong on our side.' }) })
    const panel = await screen.findByRole('region', { name: 'Signed-in devices' })
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out everywhere' }))
    expect(await within(panel).findByRole('alert')).toHaveTextContent('Something went wrong on our side.')
  })

  it('shows the consent statement as it stands', async () => {
    open('/settings/consent')
    expect(await screen.findByRole('heading', { level: 1, name: 'Consent statement' })).toBeInTheDocument()
    expect(screen.getByText('The full statement')).toBeInTheDocument()
  })
})

describe('what is applied (appearance.js)', () => {
  it('writes every choice as an attribute of the root, and falls back to the default for a value that does not exist', () => {
    applyAppearance({ ...DEFAULTS, mode: 'dark', width: 'wide' })
    expect(root).toHaveAttribute('data-mode', 'dark')
    expect(root).toHaveAttribute('data-width', 'wide')
    expect(root).toHaveAttribute('data-font-ui', 'standard')
  })
})
