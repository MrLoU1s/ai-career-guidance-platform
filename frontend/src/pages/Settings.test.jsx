import { render, screen, within } from '@testing-library/react'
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
    open('/profile', { 'GET /api/record': reply(200, { entries: [], stories: [] }) })
    const main = within(await screen.findByRole('main'))
    const link = await main.findByRole('link', { name: 'Settings' })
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
    expect(screen.getByRole('link', { name: 'Back to Profile' })).toHaveAttribute('href', '/profile')
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Profile' })).toHaveAttribute('aria-current', 'true')
    expect(document.title).toBe('Settings · TunzaCV')
  })
})

describe('Appearance', () => {
  it('starts on the defaults: warm, matching the device, nothing sent', async () => {
    open()
    const section = await screen.findByRole('region', { name: 'Appearance' })
    expect(within(section).getByRole('radio', { name: /Warm/ })).toBeChecked()
    expect(within(within(section).getByRole('radiogroup', { name: 'Light or dark' })).getByRole('radio', { name: 'Automatic' })).toBeChecked()
    expect(within(within(section).getByRole('radiogroup', { name: 'Text size in conversations' })).getByRole('radio', { name: 'Default' })).toBeChecked()
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('applies a choice at once to the page and keeps it on the device, and a reset puts the defaults back', async () => {
    const user = userEvent.setup()
    open()
    const section = await screen.findByRole('region', { name: 'Appearance' })

    await user.click(within(section).getByRole('radio', { name: 'Dark' }))
    await user.click(within(section).getByRole('radio', { name: /Plain/ }))
    await user.click(within(section).getByRole('radio', { name: 'Largest' }))
    expect(root).toHaveAttribute('data-mode', 'dark')
    expect(root).toHaveAttribute('data-palette', 'plain')
    expect(root).toHaveAttribute('data-text', 'largest')
    expect(JSON.parse(window.localStorage.getItem(STORAGE_KEY))).toMatchObject({ mode: 'dark', palette: 'plain', text: 'largest' })

    await user.click(within(section).getByRole('button', { name: 'Reset to the defaults' }))
    expect(root).toHaveAttribute('data-mode', 'auto')
    expect(root).toHaveAttribute('data-palette', 'warm')
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull()
    expect(within(within(section).getByRole('radiogroup', { name: 'Light or dark' })).getByRole('radio', { name: 'Automatic' })).toBeChecked()
  })

  it('sets the typeface of the interface and of the answers apart, and motion', async () => {
    const user = userEvent.setup()
    open()
    const section = await screen.findByRole('region', { name: 'Appearance' })
    const answers = within(section).getByRole('radiogroup', { name: 'Font of answers' })
    await user.click(within(answers).getByRole('radio', { name: /Readable/ }))
    expect(root).toHaveAttribute('data-font-response', 'readable')
    expect(root).toHaveAttribute('data-font-ui', 'standard')
    await user.click(within(section).getByRole('radio', { name: 'Reduce motion' }))
    expect(root).toHaveAttribute('data-motion', 'reduced')
  })

  it('moves among the choices with the arrow keys, one Tab stop for each group', async () => {
    const user = userEvent.setup()
    open()
    const group = within(await screen.findByRole('region', { name: 'Appearance' })).getByRole('radiogroup', { name: 'Light or dark' })
    const radios = within(group).getAllByRole('radio')
    expect(radios.map((radio) => radio.tabIndex)).toEqual([0, -1, -1])
    radios[0].focus()
    await user.keyboard('{ArrowRight}')
    expect(radios[1]).toHaveFocus()
    expect(radios[1]).toBeChecked()
    expect(root).toHaveAttribute('data-mode', 'light')
  })

  it('draws each palette card in its own colours and a preview with the choices', async () => {
    open()
    const section = await screen.findByRole('region', { name: 'Appearance' })
    const cards = within(section).getByRole('radiogroup', { name: 'Colours' }).querySelectorAll('[role="radio"]')
    expect([...cards].map((card) => card.getAttribute('data-palette'))).toEqual(['warm', 'plain'])
    expect([...cards].every((card) => ['light', 'dark'].includes(card.getAttribute('data-mode')))).toBe(true)
    expect(section.querySelector('.transcript')).not.toBeNull()
  })
})

describe('the account (it was the Profile’s until Decision 128)', () => {
  it('asks once in the page, ends every sign-in through the server, and lands on the sign-in page', async () => {
    open('/settings', { 'POST /api/account/sign-out-everywhere': reply(204) })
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
    open('/settings', { 'POST /api/account/sign-out-everywhere': reply(500, { status: 500, detail: 'Something went wrong on our side.' }) })
    const panel = await screen.findByRole('region', { name: 'Signed-in devices' })
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out everywhere' }))
    expect(await within(panel).findByRole('alert')).toHaveTextContent('Something went wrong on our side.')
    expect(screen.getByRole('heading', { level: 1, name: 'Settings' })).toBeInTheDocument()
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
