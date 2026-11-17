import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { CONSENT_CHECKBOX_LABEL, CONSENT_NEEDED, CONSENT_SECTIONS, partsOf } from '../consent.js'
import { headingOf } from './ConsentStatement.jsx'
import { reply, stubApi } from '../test/helpers.js'
import { CONSENT_CHANGES, changesSince } from '../consentChanges.js'
import { RECONSENT_TITLE } from './ConsentGate.jsx'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: null, personalConstraints: [] }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={['/assistant']}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

// Decision 90, v2 plan 6.3: an account that agreed to version 1's statement is shown version 2's at its next sign-in.
describe('the re-consent screen (Decision 90; v2 plan 6.3)', () => {
  it('shows the new statement, in full, in place of the student screens to an account that has not agreed to it', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 2, agreed: false }) })

    expect(await screen.findByRole('heading', { name: RECONSENT_TITLE })).toBeInTheDocument()
    for (const section of CONSENT_SECTIONS) {
      expect(screen.getByRole('button', { name: headingOf(section) })).toBeInTheDocument()
    }
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Agree and continue' })).toBeEnabled()
  })

  it('opens on what has changed, and calls the statement the full statement, not a thing "before you create an account" (T-16)', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 8, agreed: false }) })

    expect(await screen.findByRole('heading', { level: 2, name: 'What has changed' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 2, name: 'The full statement' })).toBeInTheDocument()
    expect(screen.queryByText('Before you create an account')).not.toBeInTheDocument()
  })

  // Decision 131: the statement is the same words, dressed so that it is not one long block: a summary first, nine headings that open, and the
  // way to agree kept at the foot of the screen
  it('opens on a summary and the nine headings, all closed, and opens one or every one on request', async () => {
    const user = userEvent.setup()
    open({ 'GET /api/account/consent': reply(200, { version: 8, agreed: false }) })

    expect(await screen.findByRole('heading', { level: 2, name: 'In short' })).toBeInTheDocument()
    expect(screen.getByText(/A summary to help you read/)).toBeInTheDocument()
    const first = screen.getByRole('button', { name: headingOf(CONSENT_SECTIONS[0]) })
    const second = screen.getByRole('button', { name: headingOf(CONSENT_SECTIONS[1]) })
    // every heading starts closed, so that all nine lines can be read at once (Decision 140)
    expect(first).toHaveAttribute('aria-expanded', 'false')
    expect(second).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByText(partsOf(CONSENT_SECTIONS[0])[0].text)).not.toBeVisible()
    await user.click(first)
    expect(first).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByText(partsOf(CONSENT_SECTIONS[0])[0].text)).toBeVisible()
    expect(screen.getByText(partsOf(CONSENT_SECTIONS[1])[0].text)).not.toBeVisible()

    await user.click(second)
    expect(screen.getByText(partsOf(CONSENT_SECTIONS[1])[0].text)).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Open all' }))
    for (const section of CONSENT_SECTIONS) {
      expect(screen.getByText(partsOf(section)[0].text)).toBeVisible()
    }
    await user.click(screen.getByRole('button', { name: 'Close all' }))
    expect(screen.getByText(partsOf(CONSENT_SECTIONS[0])[0].text)).not.toBeVisible()
  })

  it('keeps the checkbox and "Agree and continue" together in one bar at the foot, with "Sign out instead" after the statement', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 8, agreed: false }) })

    const agree = await screen.findByRole('button', { name: 'Agree and continue' })
    const bar = agree.closest('.sticky')
    expect(bar).not.toBeNull()
    expect(bar).toContainElement(screen.getByLabelText(CONSENT_CHECKBOX_LABEL))
    expect(bar).not.toContainElement(screen.getByRole('button', { name: 'Sign out instead' }))
  })

  it('says what changed since the version the account last agreed to, one sentence for each version it missed (Decision 126)', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 8, agreed: false, agreedVersion: 6 }) })

    const changed = (await screen.findByRole('heading', { level: 2, name: 'What has changed' })).closest('section')
    const sentences = [...changed.querySelectorAll('li')].map((item) => item.textContent)
    expect(sentences).toEqual([CONSENT_CHANGES[7], CONSENT_CHANGES[8]])
  })

  it('says only the newest change, in a paragraph, when the server does not say which version the account agreed to', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 8, agreed: false }) })

    const changed = (await screen.findByRole('heading', { level: 2, name: 'What has changed' })).closest('section')
    expect(changed.querySelectorAll('li')).toHaveLength(0)
    expect(changed).toHaveTextContent(CONSENT_CHANGES[8])
  })

  it('keeps "Agree and continue" enabled and, pressed with the box unticked, says so under it and records nothing (T-03)', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 2, agreed: false }) })
    await screen.findByRole('heading', { name: RECONSENT_TITLE })

    await userEvent.click(screen.getByRole('button', { name: 'Agree and continue' }))

    expect(screen.getByText(CONSENT_NEEDED)).toBeInTheDocument()
    expect(screen.getByRole('checkbox')).toHaveFocus()
    expect(screen.getByRole('heading', { name: RECONSENT_TITLE })).toBeInTheDocument()
  })

  it('records the agreement only after the box is ticked, then shows the screens', async () => {
    open({
      'GET /api/account/consent': reply(200, { version: 2, agreed: false }),
      'POST /api/account/consent': reply(204),
    })
    await screen.findByRole('heading', { name: RECONSENT_TITLE })

    await userEvent.click(screen.getByLabelText(CONSENT_CHECKBOX_LABEL))
    await userEvent.click(screen.getByRole('button', { name: 'Agree and continue' }))

    expect(await screen.findByRole('navigation', { name: 'Main' })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/account/consent')).toEqual({ accepted: true })
    expect(screen.queryByRole('heading', { name: RECONSENT_TITLE })).not.toBeInTheDocument()
  })

  // The bug of 2026-11-15: the gate takes the student shell's navigation out while the statement shows and puts a new one in when the student
  // agrees, but the shell measured the bar once, on the one that was taken out, so --shell-bottom stayed 0 for the rest of the session and
  // the floating tab bar covered the foot of every screen and every pinned button until the page was reloaded.
  it('measures the navigation that is on the screen after the student agrees, so the foot of every screen clears it', async () => {
    // a browser reports a bar's size and place only while it is in the page; a removed one measures nothing
    Object.defineProperty(HTMLElement.prototype, 'offsetHeight', {
      configurable: true,
      get() {
        return this.isConnected && this.getAttribute('aria-label') === 'Main' ? 64 : 0
      },
    })
    const real = window.getComputedStyle
    window.getComputedStyle = (element, ...rest) =>
      // the shell reads only the position and the offset of the bar: a floating pill, 12 px off the bottom
      element.getAttribute?.('aria-label') === 'Main' && element.isConnected
        ? { position: 'fixed', bottom: '12px', getPropertyValue: () => '' }
        : real.call(window, element, ...rest)
    // and tells whoever watches it when it changes or goes, which a browser does on its next frame
    const watchers = []
    const RealObserver = globalThis.ResizeObserver
    globalThis.ResizeObserver = class {
      constructor(callback) {
        this.callback = callback
        watchers.push(this)
      }
      observe() {}
      disconnect() {
        this.callback = () => {}
      }
    }
    try {
      open({
        'GET /api/account/consent': reply(200, { version: 11, agreed: false }),
        'POST /api/account/consent': reply(204),
      })
      await screen.findByRole('heading', { name: RECONSENT_TITLE })
      await userEvent.click(screen.getByLabelText(CONSENT_CHECKBOX_LABEL))
      await userEvent.click(screen.getByRole('button', { name: 'Agree and continue' }))
      await screen.findByRole('navigation', { name: 'Main' })
      await act(async () => watchers.forEach((watcher) => watcher.callback([], watcher)))

      // the bar's 64 px and the 12 px it floats above the bottom, measured on the bar that is there now
      expect(document.documentElement.style.getPropertyValue('--shell-bottom')).toBe('76px')
    } finally {
      window.getComputedStyle = real
      globalThis.ResizeObserver = RealObserver
      delete HTMLElement.prototype.offsetHeight
    }
  })

  it('leaves an account that has agreed alone', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 2, agreed: true }) })

    expect(await screen.findByRole('navigation', { name: 'Main' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: RECONSENT_TITLE })).not.toBeInTheDocument()
  })

  it('offers sign-out as the way to decline, and never sends anything for it', async () => {
    open({ 'GET /api/account/consent': reply(200, { version: 2, agreed: false }) })

    await userEvent.click(await screen.findByRole('button', { name: 'Sign out instead' }))

    expect(api.count('POST /api/account/consent')).toBe(0)
  })
})

describe('changesSince (Decision 126)', () => {
  it('lists the versions after the one agreed to, up to the current one, oldest first', () => {
    expect(changesSince(1, 9)).toEqual([2, 3, 4, 5, 6, 7, 8, 9].map((version) => CONSENT_CHANGES[version]))
    expect(changesSince(7, 8)).toEqual([CONSENT_CHANGES[8]])
  })

  it('names a version that has no sentence of its own with a general one, never with nothing', () => {
    expect(changesSince(12, 13)).toEqual(['The statement has changed. The full statement is below.'])
    // version 10 has its own sentence: Google, codes, skills in the record, titles
    expect(changesSince(9, 10)).toEqual([CONSENT_CHANGES[10]])
    expect(CONSENT_CHANGES[10]).toMatch(/Google/)
    // version 11 has its own sentence: the interest check's later questions written for the student (Decision 151)
    expect(changesSince(10, 11)).toEqual([CONSENT_CHANGES[11]])
    expect(CONSENT_CHANGES[11]).toMatch(/interest check/)
    // version 12 has its own sentence: the usage counts, what the administrator sees, the student's own download (Decision 154)
    expect(changesSince(11, 12)).toEqual([CONSENT_CHANGES[12]])
    expect(CONSENT_CHANGES[12]).toMatch(/download a copy of your own data/)
  })

  it('has a sentence for every version the platform has had since 2', () => {
    expect(Object.keys(CONSENT_CHANGES).map(Number)).toEqual([2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12])
  })
})
