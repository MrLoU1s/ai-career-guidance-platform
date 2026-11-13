import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { SIDEBAR_DEFAULT, SIDEBAR_KEY, SIDEBAR_MAX, SIDEBAR_MIN, SIDEBAR_STEP, clampWidth, reloadSidebar, sanitise } from '../sidebar.js'
import { reply, stubApi } from '../test/helpers.js'

// Decision 145: the sidebar on a wide screen collapses to a rail of icons, its edge is dragged between 240 and 400 px, both kept on the
// device; its history rows are one line each, "New conversation" a plus beside the heading, and the search appears from seven rows.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-11-05T09:00:00Z'
let api

/** A viewport of 1024 px or more: the sidebar is on screen. */
function wideScreen() {
  vi.stubGlobal('matchMedia', (query) => ({
    matches: query.includes('min-width: 64rem'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }))
}

function open(path, routes = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/careers': reply(200, []),
    'GET /api/job-descriptions': reply(200, []),
    'GET /api/interviews/progress': reply(200, { sessions: 0, practised: [], returning: [] }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const LONG = 'Planning project-based learning after graduation'
const CONVERSATIONS = [
  { conversationId: 4, startedAt: at, title: LONG },
  { conversationId: 3, startedAt: '2026-11-04T09:00:00Z', title: 'Choosing a career' },
]
const MANY = Array.from({ length: 7 }, (_, index) => ({
  conversationId: 10 + index,
  startedAt: `2026-11-0${1 + (index % 5)}T09:00:00Z`,
  title: `Conversation ${index + 1}`,
}))

beforeEach(() => {
  wideScreen()
  window.localStorage.clear()
  reloadSidebar()
})

afterEach(() => {
  vi.unstubAllGlobals()
  expect(api.unexpected).toEqual([])
})

describe('the sidebar’s history rows (Decision 145)', () => {
  it('draws each row on one line, whole in its tooltip, with the quiet line for a screen reader only, and a plus for a new conversation', async () => {
    open('/assistant', { 'GET /api/conversations': reply(200, CONVERSATIONS) })
    const side = await screen.findByRole('region', { name: 'Your conversations' })
    const row = await within(side).findByRole('link', { name: LONG })
    expect(row).toHaveAttribute('title', LONG)
    expect(within(row).getByText(LONG)).toHaveClass('truncate')
    const quiet = document.getElementById(row.getAttribute('aria-describedby'))
    expect(quiet).toHaveClass('sr-only')
    // the new conversation is the plus beside the heading, not a row of its own
    const plus = within(side).getByRole('link', { name: 'New conversation' })
    expect(plus).toHaveAttribute('href', '/assistant')
    expect(within(side).getByRole('heading', { level: 2, name: 'Your conversations' })).toBeInTheDocument()
    // two conversations need no search
    expect(within(side).queryByRole('searchbox')).not.toBeInTheDocument()
  })

  it('shows the search once there are more than six rows', async () => {
    open('/assistant', { 'GET /api/conversations': reply(200, MANY) })
    const side = await screen.findByRole('region', { name: 'Your conversations' })
    await within(side).findByRole('link', { name: 'Conversation 7' })
    expect(within(side).getByRole('searchbox', { name: 'Search conversations' })).toBeInTheDocument()
  })
})

describe('collapsing the sidebar (Decision 145)', () => {
  it('collapses to a rail: the tabs keep their names, the history moves to the drawer behind the bar’s menu button, and the choice is kept', async () => {
    const user = userEvent.setup()
    open('/assistant', { 'GET /api/conversations': reply(200, CONVERSATIONS) })
    const nav = screen.getByRole('navigation', { name: 'Main' })
    await screen.findByRole('region', { name: 'Your conversations' })
    // the bar's menu button is the phone's while the sidebar is open (hidden from 1024 px by its class; a test has no stylesheet)
    expect(screen.getByRole('button', { name: 'Open your conversations' })).toHaveClass('lg:hidden')

    const collapse = within(nav).getByRole('button', { name: 'Collapse the sidebar' })
    expect(collapse).toHaveAttribute('aria-expanded', 'true')
    await user.click(collapse)

    expect(nav).toHaveAttribute('data-collapsed', 'true')
    expect(screen.queryByRole('region', { name: 'Your conversations' })).not.toBeInTheDocument()
    // the tabs are still named for a screen reader and a tooltip
    expect(within(nav).getByRole('link', { name: 'Careers' })).toHaveAttribute('title', 'Careers')
    expect(within(nav).queryByRole('separator')).not.toBeInTheDocument()
    expect(JSON.parse(window.localStorage.getItem(SIDEBAR_KEY))).toEqual({ collapsed: true, width: SIDEBAR_DEFAULT })

    // the history is now the drawer, from the bar's menu button, which shows on the wide screen too
    expect(screen.getByRole('button', { name: 'Open your conversations' })).not.toHaveClass('lg:hidden')
    await user.click(screen.getByRole('button', { name: 'Open your conversations' }))
    const drawer = await screen.findByRole('dialog', { name: 'Your conversations' })
    expect(within(drawer).getByRole('link', { name: 'Choosing a career' })).toBeInTheDocument()
    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())

    const expand = within(nav).getByRole('button', { name: 'Expand the sidebar' })
    expect(expand).toHaveAttribute('aria-expanded', 'false')
    await user.click(expand)
    expect(nav).not.toHaveAttribute('data-collapsed')
    expect(await screen.findByRole('region', { name: 'Your conversations' })).toBeInTheDocument()
  })

  it('opens as the device remembers it', async () => {
    window.localStorage.setItem(SIDEBAR_KEY, JSON.stringify({ collapsed: true, width: 300 }))
    reloadSidebar()
    open('/assistant', { 'GET /api/conversations': reply(200, CONVERSATIONS) })
    const nav = screen.getByRole('navigation', { name: 'Main' })
    expect(nav).toHaveAttribute('data-collapsed', 'true')
    expect(await screen.findByRole('button', { name: 'Open your conversations' })).not.toHaveClass('lg:hidden')
    expect(screen.queryByRole('region', { name: 'Your conversations' })).not.toBeInTheDocument()
  })
})

describe('resizing the sidebar (Decision 145)', () => {
  it('moves its edge with the keyboard between 240 and 400 px, resets on a double-click, and keeps the width', async () => {
    const user = userEvent.setup()
    open('/assistant', { 'GET /api/conversations': reply(200, CONVERSATIONS) })
    const nav = screen.getByRole('navigation', { name: 'Main' })
    const edge = within(nav).getByRole('separator', { name: 'Resize the sidebar' })
    expect(edge).toHaveAttribute('aria-orientation', 'vertical')
    expect(edge).toHaveAttribute('aria-valuemin', String(SIDEBAR_MIN))
    expect(edge).toHaveAttribute('aria-valuemax', String(SIDEBAR_MAX))
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_DEFAULT))
    expect(nav.style.getPropertyValue('--sidebar-width')).toBe(`${SIDEBAR_DEFAULT}px`)

    edge.focus()
    await user.keyboard('{ArrowRight}')
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_DEFAULT + SIDEBAR_STEP))
    expect(nav.style.getPropertyValue('--sidebar-width')).toBe(`${SIDEBAR_DEFAULT + SIDEBAR_STEP}px`)
    await user.keyboard('{End}')
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_MAX))
    await user.keyboard('{ArrowRight}')
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_MAX))
    await user.keyboard('{Home}')
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_MIN))
    await user.keyboard('{ArrowLeft}')
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_MIN))
    await user.keyboard('{ArrowRight}{ArrowRight}')
    expect(JSON.parse(window.localStorage.getItem(SIDEBAR_KEY)).width).toBe(SIDEBAR_MIN + 2 * SIDEBAR_STEP)

    fireEvent.doubleClick(edge)
    expect(edge).toHaveAttribute('aria-valuenow', String(SIDEBAR_DEFAULT))
    expect(JSON.parse(window.localStorage.getItem(SIDEBAR_KEY)).width).toBe(SIDEBAR_DEFAULT)
  })
})

describe('what the device stores (sidebar.js)', () => {
  it('keeps a width to 240 to 400 and anything else to the defaults', () => {
    expect(clampWidth(100)).toBe(SIDEBAR_MIN)
    expect(clampWidth(999)).toBe(SIDEBAR_MAX)
    expect(clampWidth(300.4)).toBe(300)
    expect(clampWidth('wide')).toBe(SIDEBAR_DEFAULT)
    expect(sanitise(null)).toEqual({ collapsed: false, width: SIDEBAR_DEFAULT })
    expect(sanitise({ collapsed: 'yes', width: 350 })).toEqual({ collapsed: false, width: 350 })
    expect(sanitise({ collapsed: true })).toEqual({ collapsed: true, width: SIDEBAR_DEFAULT })
  })
})
