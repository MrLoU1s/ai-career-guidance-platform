import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

// Sprint 8E.2 (second-redesign-plan.md): one history component with three sources, a drawer on a phone and the sidebar from 1024 px.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-11-05T09:00:00Z'
let api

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

afterEach(() => {
  vi.unstubAllGlobals()
  expect(api.unexpected).toEqual([])
})

/** A viewport of 1024 px or more: the sidebar is on screen. */
function wideScreen() {
  vi.stubGlobal('matchMedia', (query) => ({
    matches: query.includes('min-width: 64rem'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }))
}

const RUNS = [
  { coachingRunId: 3, createdAt: at, status: 'DONE', career: { title: 'Data Analyst' }, jobTitle: 'Graduate Data Analyst' },
  { coachingRunId: 2, createdAt: '2026-11-04T09:00:00Z', status: 'RUNNING', career: { title: 'Surveyor' }, jobTitle: null },
  { coachingRunId: 1, createdAt: '2026-11-03T09:00:00Z', status: 'FAILED', career: null, jobTitle: 'Pilot' },
]
const SESSIONS = {
  sessions: [
    { interviewSessionId: 9, createdAt: at, status: 'READY', career: { title: 'Statistician' }, jobTitle: 'Analyst at a bank', planned: 6, answered: 2 },
  ],
  earlier: [{ conversationId: 3, startedAt: '2026-10-01T09:00:00Z', careerTitle: 'Actuary' }],
}
const CONVERSATIONS = [{ conversationId: 4, startedAt: at, title: 'Choosing a career' }]

describe('the three tabs open the same history (Sprint 8E.2)', () => {
  it.each([
    ['/assistant', 'Open your conversations', 'Your conversations', 'Search conversations'],
    ['/cv', 'Open your past coaching', 'Past coaching', 'Search past coaching'],
    ['/interview', 'Open your practice sessions', 'Your practice sessions', 'Search practice sessions'],
  ])('%s: a menu button in the bar opens the drawer, with a search over titles', async (path, button, title, search) => {
    open(path, {
      'GET /api/conversations': reply(200, CONVERSATIONS),
      'GET /api/cv-coaching': reply(200, RUNS),
      'GET /api/interviews': reply(200, SESSIONS),
    })
    await userEvent.click(await screen.findByRole('button', { name: button }))
    const drawer = await screen.findByRole('dialog', { name: title })
    expect(within(drawer).getByRole('searchbox', { name: search })).toBeInTheDocument()
    // the same parts in each: the search, then the rows under their day's heading
    expect(within(drawer).getAllByRole('heading', { level: 3 }).length).toBeGreaterThan(0)
  })

  it('Careers and You have no history, so no menu button', async () => {
    open('/careers', { 'GET /api/profile': reply(200, {}) })
    await screen.findByRole('banner')
    expect(screen.queryByRole('button', { name: /^Open your/ })).not.toBeInTheDocument()
  })
})

describe('a row is a short title and one quiet line, with no model asked (Sprint 8E.2)', () => {
  it('names a coaching run by its career, then the job description, and its quiet line is its status', async () => {
    open('/cv', { 'GET /api/cv-coaching': reply(200, RUNS) })
    await userEvent.click(await screen.findByRole('button', { name: 'Open your past coaching' }))
    const drawer = within(await screen.findByRole('dialog', { name: 'Past coaching' }))
    const titles = (await drawer.findAllByRole('link')).map((link) => link.getAttribute('aria-label'))
    expect(titles).toEqual(['Data Analyst · Graduate Data Analyst', 'Surveyor', 'Pilot'])
    expect(drawer.getByRole('link', { name: 'Data Analyst · Graduate Data Analyst' })).toHaveAccessibleDescription('Ready')
    expect(drawer.getByRole('link', { name: 'Surveyor' })).toHaveAccessibleDescription('Working')
    expect(drawer.getByRole('link', { name: 'Pilot' })).toHaveAccessibleDescription('Interrupted')
    // the dates are the group headings, not on the rows
    expect(drawer.getAllByRole('heading', { level: 3 }).length).toBeGreaterThan(0)
  })

  it('names a practice session the same way, with how far it went and its state beneath', async () => {
    open('/interview', { 'GET /api/interviews': reply(200, SESSIONS) })
    await userEvent.click(await screen.findByRole('button', { name: 'Open your practice sessions' }))
    const drawer = within(await screen.findByRole('dialog', { name: 'Your practice sessions' }))
    const session = await drawer.findByRole('link', { name: 'Statistician · Analyst at a bank' })
    expect(session).toHaveAttribute('href', '/interview/9')
    expect(session).toHaveAccessibleDescription('2 of 6 answered · in progress')
    expect(drawer.getByRole('link', { name: 'Actuary' })).toHaveAccessibleDescription('From the earlier version')
  })

  // Decision 150: a run or a session for a direction beyond the catalogue is named by its title and carries the tag in its quiet line
  it('tags a coaching run and a practice session for a direction as written by the model, in the drawer', async () => {
    const direction = { careerId: null, title: 'Data ethics specialist', kind: 'direction', target: 'direction:12' }
    open('/cv', { 'GET /api/cv-coaching': reply(200, [{ ...RUNS[0], career: direction, jobTitle: null }]) })
    await userEvent.click(await screen.findByRole('button', { name: 'Open your past coaching' }))
    const runs = within(await screen.findByRole('dialog', { name: 'Past coaching' }))
    expect(await runs.findByRole('link', { name: 'Data ethics specialist' })).toHaveAccessibleDescription('Ready · written by the model')
  })

  it('tags a practice session for a direction the same way', async () => {
    const direction = { careerId: null, title: 'Data ethics specialist', kind: 'direction', target: 'direction:12' }
    open('/interview', { 'GET /api/interviews': reply(200, { ...SESSIONS, sessions: [{ ...SESSIONS.sessions[0], career: direction, jobTitle: null }] }) })
    await userEvent.click(await screen.findByRole('button', { name: 'Open your practice sessions' }))
    const drawer = within(await screen.findByRole('dialog', { name: 'Your practice sessions' }))
    expect(await drawer.findByRole('link', { name: 'Data ethics specialist' })).toHaveAccessibleDescription('2 of 6 answered · in progress · written by the model')
  })

  it('filters by title as the student types, and says when nothing matches', async () => {
    const user = userEvent.setup()
    open('/cv', { 'GET /api/cv-coaching': reply(200, RUNS) })
    await user.click(await screen.findByRole('button', { name: 'Open your past coaching' }))
    const drawer = within(await screen.findByRole('dialog', { name: 'Past coaching' }))
    await drawer.findAllByRole('link')
    await user.type(drawer.getByRole('searchbox'), 'surv')
    expect(drawer.getAllByRole('link').map((link) => link.getAttribute('aria-label'))).toEqual(['Surveyor'])
    await user.clear(drawer.getByRole('searchbox'))
    await user.type(drawer.getByRole('searchbox'), 'zzz')
    expect(drawer.getByRole('status')).toHaveTextContent('No coaching matches “zzz”.')
  })
})

describe('the CV and Interview pages no longer list past runs under their forms (Sprint 8E.2)', () => {
  it('CV coaching', async () => {
    open('/cv', { 'GET /api/cv-coaching': reply(200, RUNS) })
    await screen.findByRole('button', { name: 'Open your past coaching' })
    await waitFor(() => expect(api.count('GET /api/cv-coaching')).toBeGreaterThan(0))
    expect(screen.queryByRole('heading', { name: 'Past coaching' })).not.toBeInTheDocument()
    expect(within(screen.getByRole('main')).queryByRole('link', { name: /Surveyor/ })).not.toBeInTheDocument()
  })

  it('Interview practice', async () => {
    open('/interview', { 'GET /api/interviews': reply(200, { ...SESSIONS, sessions: [{ ...SESSIONS.sessions[0], status: 'FINISHED' }] }) })
    await screen.findByRole('button', { name: 'Open your practice sessions' })
    await waitFor(() => expect(api.count('GET /api/interviews')).toBeGreaterThan(0))
    expect(within(screen.getByRole('main')).queryByRole('link', { name: /Statistician/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Your practice sessions' })).not.toBeInTheDocument()
  })
})

describe('from 1024 px the history is in the sidebar, beneath the navigation (Sprint 8E.2)', () => {
  it('shows the current tab\'s history there, with no menu button to open it and no drawer', async () => {
    wideScreen()
    open('/cv', { 'GET /api/cv-coaching': reply(200, RUNS) })
    const side = await screen.findByRole('region', { name: 'Past coaching' })
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('region', { name: 'Past coaching' })).toBe(side)
    expect(await within(side).findByRole('link', { name: 'Surveyor' })).toHaveAttribute('href', '/cv/2')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('keeps the tab\'s history when a screen is pushed from it, and gives the next tab its own', async () => {
    wideScreen()
    const user = userEvent.setup()
    open('/cv', {
      'GET /api/cv-coaching': reply(200, RUNS),
      'GET /api/cv-coaching/2': reply(404, { status: 404, detail: 'No such coaching.' }),
      'GET /api/interviews': reply(200, SESSIONS),
    })
    const side = await screen.findByRole('region', { name: 'Past coaching' })
    await user.click(await within(side).findByRole('link', { name: 'Surveyor' }))
    // the run is open and its row is marked, still in the sidebar
    await waitFor(() => expect(within(screen.getByRole('region', { name: 'Past coaching' })).getByRole('link', { name: 'Surveyor' })).toHaveAttribute('aria-current', 'page'))
    // another tab: that tab's history, and the coaching one is gone
    await user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Interview' }))
    expect(await screen.findByRole('region', { name: 'Your practice sessions' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Past coaching' })).not.toBeInTheDocument()
  })

  it('has the conversations of the Assistant there, with the row\'s own menu', async () => {
    wideScreen()
    open('/assistant', { 'GET /api/conversations': reply(200, CONVERSATIONS) })
    const side = await screen.findByRole('region', { name: 'Your conversations' })
    expect(await within(side).findByRole('link', { name: 'Choosing a career' })).toHaveAttribute('href', '/assistant/4')
    expect(within(side).getByRole('button', { name: 'More for Choosing a career' })).toBeInTheDocument()
    expect(within(side).getByRole('link', { name: 'New conversation' })).toHaveAttribute('href', '/assistant')
  })
})
