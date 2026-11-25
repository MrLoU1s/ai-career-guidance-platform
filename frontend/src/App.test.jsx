import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import * as api from './api.js'
import { App } from './App.jsx'
import { loadSession, saveSession } from './auth/session.js'
import { reply, stubApi } from './test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

function signedInAs(role, keep = false) {
  saveSession({ accessToken: `token-${role}`, expiresAt: future, role }, keep)
}

/** Shows where the router is, so a test can see where an address ended up. */
function Where() {
  const { pathname, search, hash } = useLocation()
  return <p data-testid="where">{`${pathname}${search}${hash}`}</p>
}

function renderAt(path) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
      <Where />
    </MemoryRouter>,
  )
}

const where = () => screen.getByTestId('where').textContent

function stubFetch(status, body) {
  const fetchMock = vi.fn(() =>
    Promise.resolve(new Response(body === undefined ? null : JSON.stringify(body), { status })),
  )
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

let stub

afterEach(() => {
  if (stub) {
    expect(stub.unexpected).toEqual([])
    stub = null
  }
})

/** What the assistant's empty screen reads, for a test that is only about where a student lands. */
function stubAssistant(extra = {}) {
  stub = stubApi({ 'GET /api/conversations': reply(200, []), ...extra })
}

/** The administrator's home reads today's numbers (Decision 154); a test that is only about where an administrator lands gets quiet ones. */
function stubAdminHome() {
  stub = stubApi({
    'GET /api/admin/overview': reply(200, {
      accounts: { total: 1, students: 0, newToday: 0, newLast7Days: 0, pendingDeletion: 0, deactivated: 0, waitingForPassword: 0 },
      tokens: { usedToday: 0, dailyBudget: 3000000, perStudentBudget: 400000, callsToday: 0 },
      emails: { sentLastDay: 0, limit: 80 },
      signUp: { open: true, setHere: false },
      versions: { knowledgeBase: '0.48.0', careers: '1.4.0', consent: 11 },
    }),
  })
}

const assistantHeading = () => screen.findByRole('heading', { level: 1, name: 'Assistant' })

describe('role routing (NFR-05, client half; the specification rule R5)', () => {
  it('sends a signed-out visitor to sign-in from any student or administrator screen', () => {
    renderAt('/assistant')
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('sends a signed-out visitor to sign-in from /admin', () => {
    renderAt('/admin')
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('keeps a student out of the administrator page', async () => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt('/admin')
    expect(await assistantHeading()).toBeInTheDocument()
    expect(screen.queryByText(/Signed in as an administrator/)).not.toBeInTheDocument()
  })

  it('draws the administrator shell: five areas in a named navigation and the overview, with no student navigation (Decisions 54, 55, 56, 154)', async () => {
    stubAdminHome()
    signedInAs('ADMINISTRATOR')
    renderAt('/admin')
    const nav = await screen.findByRole('navigation', { name: 'Administrator' })
    const areas = within(within(nav).getByRole('list'))
    for (const [name, href] of [['Overview', '/admin'], ['Accounts', '/admin/accounts'], ['Usage', '/admin/usage'], ['Content', '/admin/gaps'], ['Activity', '/admin/actions']]) {
      expect(areas.getByRole('link', { name })).toHaveAttribute('href', href)
    }
    expect(areas.getByRole('link', { name: 'Overview' })).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
    const main = screen.getByRole('main')
    // the screen itself is fetched when first opened, so it arrives a moment after the shell
    expect(await within(main).findByRole('heading', { name: 'Overview' })).toBeInTheDocument()
    for (const [name, href] of [['Look up a person', '/admin/personal-data'], ['Re-import careers and knowledge base', '/admin/careers']]) {
      expect(await within(main).findByRole('link', { name: new RegExp(name) })).toHaveAttribute('href', href)
    }
    expect(await within(main).findByRole('switch', { name: /Anyone can create an account/ })).toBeInTheDocument()
    expect(within(main).queryByText('Not available yet')).not.toBeInTheDocument()
  })

  it.each(['/admin/accounts', '/admin/personal-data', '/admin/careers'])('sends a signed-out visitor from %s to sign-in', (path) => {
    renderAt(path)
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it.each(['/admin/accounts', '/admin/personal-data', '/admin/careers'])('keeps a student out of %s', async (path) => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt(path)
    expect(await assistantHeading()).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Administrator' })).not.toBeInTheDocument()
  })

  it.each(['/create-account', '/forgot-password', '/sign-in'])('sends a signed-in user away from %s to their home', async (path) => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt(path)
    expect(await assistantHeading()).toBeInTheDocument()
    expect(where()).toBe('/assistant')
  })

  it('keeps an administrator out of the student screens', () => {
    stubAdminHome()
    signedInAs('ADMINISTRATOR')
    renderAt('/assistant')
    expect(screen.getByRole('navigation', { name: 'Administrator' })).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
  })

  it('opens a student on the assistant from "/"', async () => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt('/')
    expect(await assistantHeading()).toBeInTheDocument()
    expect(where()).toBe('/assistant')
    // the landing page is for a visitor who is not signed in (Decision 159) and is never drawn for a student
    expect(screen.queryByRole('heading', { level: 1, name: 'Find your direction, then get ready for it.' })).not.toBeInTheDocument()
  })

  it('opens an administrator on the console from "/"', async () => {
    stubAdminHome()
    signedInAs('ADMINISTRATOR')
    renderAt('/')
    expect(await screen.findByRole('navigation', { name: 'Administrator' })).toBeInTheDocument()
    expect(where()).toBe('/admin')
    expect(screen.queryByRole('heading', { level: 1, name: 'Find your direction, then get ready for it.' })).not.toBeInTheDocument()
  })

  it('shows a visitor who is not signed in the landing page at "/", and keeps /sign-in, /create-account and /consent as they were (Decision 159)', async () => {
    renderAt('/')
    expect(screen.getByRole('heading', { level: 1, name: 'Find your direction, then get ready for it.' })).toBeInTheDocument()
    expect(where()).toBe('/')
    await userEvent.click(screen.getAllByRole('link', { name: 'Sign in' })[0])
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(where()).toBe('/sign-in')
  })
})

describe('an address nothing answers (T-17, IA-17)', () => {
  // Interview Practice lives at /interview (item G3, see its own test files); these addresses are not routes.
  it.each(['/interview-practice', '/nowhere', '/cv/record/extra/path'])('says "Page not found" at %s, in the shell, with a way home', async (path) => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt(path)
    expect(await screen.findByRole('heading', { level: 1, name: 'Page not found' })).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Main' })).toBeInTheDocument()
    expect(document.title).toBe('Page not found · TunzaCV')
    await userEvent.click(screen.getByRole('link', { name: 'Go to the assistant' }))
    expect(await assistantHeading()).toBeInTheDocument()
    expect(where()).toBe('/assistant')
  })

  it('sends a signed-out visitor from an unknown address to sign-in, not to a page that says it is missing', () => {
    renderAt('/nowhere')
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })
})

describe('the navigation (T-01; design-system.md §5 and §19)', () => {
  it('is five areas, each a link to the address of its tab, in order, with none marked as unavailable', async () => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt('/assistant')
    await assistantHeading()
    const nav = screen.getByRole('navigation', { name: 'Main' })
    const links = within(nav).getAllByRole('link')
    // the first link is the product's name, which heads the sidebar and goes home; then the five tabs (the last is the student); at the
    // sidebar's foot from 1024 px the student again, with Settings beside (Sprint 8E.1: CSS hides the one that does not apply)
    expect(links.slice(1, 6).map((link) => [link.textContent, link.getAttribute('href')])).toEqual([
      ['Assistant', '/assistant'],
      ['Careers', '/careers'],
      ['CV', '/cv'],
      ['Interview', '/interview'],
      ['You', '/you'],
    ])
    expect(links).toHaveLength(8)
    expect([links[6].textContent, links[6].getAttribute('href')]).toEqual(['You', '/you'])
    expect([links[7].getAttribute('aria-label'), links[7].getAttribute('href')]).toEqual(['Settings', '/settings'])
    expect(nav.textContent).not.toContain('Not available yet')
    expect(nav.querySelector('[aria-disabled="true"]')).toBeNull()
    // Sign out and the Dashboard are not in it
    expect(within(nav).queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument()
    expect(within(nav).queryByRole('link', { name: 'Dashboard' })).not.toBeInTheDocument()
  })

  it('marks the area the student is in, and a sub-screen keeps its area marked', async () => {
    stubApi({
      'GET /api/record': reply(200, { entries: [], stories: [] }),
      'GET /api/cv-versions': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
    })
    signedInAs('STUDENT')
    renderAt('/cv/mine')
    await screen.findByRole('heading', { level: 1, name: /Your CVs/ })
    const nav = screen.getByRole('navigation', { name: 'Main' })
    expect(within(nav).getAllByRole('link', { name: 'CV' })[0]).toHaveAttribute('aria-current', 'true')
    expect(within(nav).getByRole('link', { name: 'Careers' })).not.toHaveAttribute('aria-current')
  })

  it('opens the CV screen from its tab, and moves focus to the new screen\'s heading', async () => {
    stubApi({ 'GET /api/careers': reply(200, []), 'GET /api/profile': reply(200, {}), 'GET /api/conversations': reply(200, []), 'GET /api/job-descriptions': reply(200, []) })
    signedInAs('STUDENT')
    renderAt('/assistant')
    await assistantHeading()
    await userEvent.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'CV' }))
    const heading = await screen.findByRole('heading', { level: 1, name: 'CV coaching' })
    expect(where()).toBe('/cv')
    await waitFor(() => expect(heading).toHaveFocus())
    expect(document.title).toBe('CV · TunzaCV')
  })

  it('has a title for every route, set from the route and, for a conversation, from its own name (T-17, WCAG 2.4.2)', async () => {
    stubAssistant({
      'GET /api/conversations': reply(200, [{ conversationId: 3, startedAt: '2026-11-04T10:00:00Z', title: 'Choosing a career' }]),
      'GET /api/conversations/3/messages': reply(200, []),
    })
    signedInAs('STUDENT')
    renderAt('/assistant')
    await assistantHeading()
    expect(document.title).toBe('Assistant · TunzaCV')
    await act(async () => {})
    // the history is a drawer: opened from the menu button, a conversation in it is a link
    await userEvent.click(await screen.findByRole('button', { name: 'Open your conversations' }))
    await userEvent.click(await screen.findByRole('link', { name: 'Choosing a career' }))
    await waitFor(() => expect(document.title).toBe('Choosing a career · TunzaCV'))
  })

  it('has no brand line in a phone\'s header: the product\'s name heads the sidebar only', async () => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt('/assistant')
    await assistantHeading()
    expect(within(screen.getByRole('banner')).queryByText('TunzaCV')).not.toBeInTheDocument()
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'TunzaCV' })).toBeInTheDocument()
  })
})

describe('the addresses follow the tabs, and the old ones redirect (IA-09; triage §4 choice 1)', () => {
  it.each([
    ['/dashboard', '/assistant'],
    ['/guidance', '/assistant'],
    ['/guidance/5', '/assistant/5'],
    ['/recommendations', '/careers'],
    ['/interests', '/careers/interests'],
    ['/cv-coaching', '/cv'],
    ['/cv-coaching/record', '/you/record'],
    ['/cv/record', '/you/record'],
    ['/cv-coaching/cv/4', '/cv/versions/4'],
    ['/cv-coaching/7', '/cv/7'],
    ['/cv-review/anything', '/cv'],
  ])('sends the old address %s to %s', async (from, to) => {
    stubApi({
      // everything the screens at the new addresses read; none of it matters here, only where the address ended up
      'GET /api/conversations': reply(200, []),
      'GET /api/conversations/5/messages': reply(200, []),
      'GET /api/careers': reply(200, []),
      'GET /api/profile': reply(200, {}),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/record': reply(200, { entries: [], stories: [] }),
      'GET /api/cv-versions': reply(200, []),
      'GET /api/cv-versions/4': reply(404, { status: 404, detail: 'Not found.' }),
      'GET /api/cv-coaching/7': reply(404, { status: 404, detail: 'Not found.' }),
      'GET /api/interests/facets': reply(200, []),
      'POST /api/interests/next': reply(200, {}),
    })
    signedInAs('STUDENT')
    renderAt(from)
    await waitFor(() => expect(where()).toBe(to))
  })

  it('keeps the query, the fragment and the state of an old address when it moves', async () => {
    stubApi({ 'GET /api/profile': reply(200, {}), 'GET /api/memory': reply(200, { available: true, enabled: true, notes: [] }) })
    signedInAs('STUDENT')
    render(
      <MemoryRouter initialEntries={['/profile#memory']}>
        <App />
        <Where />
      </MemoryRouter>,
    )
    await screen.findByRole('heading', { level: 1, name: 'You' })
    expect(where()).toBe('/you#memory')
  })
})

describe('a sub-screen has a way back in the top bar (T-04)', () => {
  it('goes from the record to You, named by where it goes', async () => {
    stubApi({
      'GET /api/record': reply(200, { entries: [], stories: [] }),
      'GET /api/cv-versions': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/careers': reply(200, []),
      'GET /api/profile': reply(200, {}),
    })
    signedInAs('STUDENT')
    renderAt('/you/record')
    await screen.findByRole('heading', { level: 1, name: /My record/ })
    const back = within(screen.getByRole('banner')).getByRole('link', { name: 'Back to You' })
    expect(back).toHaveAttribute('href', '/you')
    await userEvent.click(back)
    expect(await screen.findByRole('heading', { level: 1, name: 'You' })).toBeInTheDocument()
    expect(where()).toBe('/you')
  })

  it('has none on a top-level screen of the five tabs', async () => {
    stubAssistant()
    signedInAs('STUDENT')
    renderAt('/assistant')
    await assistantHeading()
    expect(within(screen.getByRole('banner')).queryByRole('link', { name: /^Back/ })).not.toBeInTheDocument()
  })
})

describe('sign-out and ended sessions (FR-01 rules 4, 5 and 8)', () => {
  it('signs a student out from Settings by discarding the token, with no server call', async () => {
    stub = stubApi({ 'GET /api/account/deletion': reply(200, { deletionDueAt: null }) })
    signedInAs('STUDENT', true)
    renderAt('/settings')
    await screen.findByRole('heading', { level: 1, name: 'Settings' })
    const callsBefore = stub.calls.length
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(loadSession()).toBeNull()
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0)
    // the page's own reads may still be landing; signing out itself sends nothing (a sign-out call would not be a GET)
    expect(stub.fetchMock.mock.calls.slice(callsBefore).filter(([, init]) => (init?.method ?? 'GET') !== 'GET')).toEqual([])
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('signs an administrator out the same way', async () => {
    stubAdminHome()
    signedInAs('ADMINISTRATOR')
    renderAt('/admin')
    // Sign out is in the bar on a phone and at the foot of the sidebar on a wide screen: both are in the page
    await userEvent.click(screen.getAllByRole('button', { name: 'Sign out' })[0])
    expect(loadSession()).toBeNull()
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('returns to sign-in with a notice when the server refuses the token (a tampered or revoked token)', async () => {
    stubFetch(401, { status: 401, detail: 'A valid sign-in is required.' })
    signedInAs('STUDENT', true)
    renderAt('/assistant')
    await act(() => api.getProfile().catch(() => {}))
    expect(loadSession()).toBeNull()
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Your session has ended. Sign in again.')
  })
})
