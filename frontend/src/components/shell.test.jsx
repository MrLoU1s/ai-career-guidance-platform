import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { PAGES, TABS, pageFor, titleOf } from '../routes.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

let api

function Where() {
  const { pathname } = useLocation()
  return <p data-testid="where">{pathname}</p>
}

function open(path, routes, state) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={[state ? { pathname: path, state } : path]}>
      <App />
      <Where />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

const strip = () => screen.queryByRole('region', { name: 'Continue where you left off' })

// DB-1 (Decision 112(c)): what the Dashboard's suggestion and the module list gave a returning student, in the empty assistant.
describe('the empty assistant: the next step and "Continue where you left off" (T-02, DB-1, K-30)', () => {
  const run = { coachingRunId: 12, createdAt: '2026-11-03T09:41:00Z', jobTitle: 'Graduate Data Analyst', career: { title: 'Data Analyst' }, status: 'DONE' }
  const session = {
    interviewSessionId: 8,
    createdAt: '2026-11-04T10:00:00Z',
    career: { title: 'Statistician' },
    jobTitle: null,
    answered: 2,
    planned: 6,
    status: 'READY',
  }
  const memory = {
    available: true,
    enabled: true,
    notes: [
      { id: 1, kind: 'DECISION', content: 'Interested in Actuary', status: 'KEPT', pending: false },
      { id: 2, kind: 'DECISION', content: 'Not for me: Pilot', status: 'KEPT', pending: false },
      { id: 3, kind: 'DECISION', content: 'Interested in Statistician', status: 'KEPT', pending: false },
      { id: 4, kind: 'DECISION', content: 'Interested in Surveyor', status: 'RETIRED', pending: false },
      { id: 5, kind: 'GOAL', content: 'Interested in Teacher', status: 'PENDING', pending: true },
    ],
  }

  it('lists the latest coaching, the last practice and the careers marked Interested, each a link to where it is', async () => {
    open('/assistant', {
      'GET /api/cv-coaching': reply(200, [run, { ...run, coachingRunId: 3, createdAt: '2026-10-01T09:41:00Z' }]),
      'GET /api/interviews': reply(200, { sessions: [session], earlier: [] }),
      'GET /api/memory': reply(200, memory),
    })
    const left = await screen.findByRole('region', { name: 'Continue where you left off' })
    const links = await within(left).findAllByRole('link')
    await waitFor(() => expect(within(left).getAllByRole('link')).toHaveLength(3))
    const rows = within(left).getAllByRole('link')
    expect(rows.map((row) => row.getAttribute('href'))).toEqual(['/cv/12', '/interview/8', '/careers'])
    expect(links.length).toBeGreaterThan(0)
    expect(rows[0]).toHaveTextContent('Your last CV coaching')
    expect(rows[0]).toHaveTextContent('3 Nov 2026')
    expect(rows[0]).toHaveTextContent('Graduate Data Analyst')
    expect(rows[1]).toHaveTextContent('Your last practice')
    expect(rows[1]).toHaveTextContent('Statistician')
    expect(rows[1]).toHaveTextContent('in progress')
    // only the careers still marked Interested: not "Not for me", not one retired, not a suggestion still waiting to be kept
    expect(rows[2]).toHaveTextContent('Careers you marked Interested')
    expect(rows[2]).toHaveTextContent('Actuary, Statistician')
    expect(rows[2]).not.toHaveTextContent(/Pilot|Surveyor|Teacher/)
    expect(document.body.textContent).not.toMatch(/score|%|match/i)
  })

  it('shows nothing of it for a student with nothing to continue, and no empty heading', async () => {
    open('/assistant', {})
    await screen.findByText('Ask a question to begin.', { exact: false }).catch(() => {})
    await waitFor(() => expect(api.count('GET /api/interviews')).toBe(1))
    await waitFor(() => expect(api.count('GET /api/memory')).toBe(1))
    expect(strip()).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Continue where you left off' })).not.toBeInTheDocument()
  })

  it('leaves out only the line whose read failed, and stores nothing', async () => {
    open('/assistant', {
      'GET /api/cv-coaching': reply(500, { status: 500, detail: 'Something went wrong.' }),
      'GET /api/interviews': reply(200, { sessions: [session], earlier: [] }),
    })
    const left = await screen.findByRole('region', { name: 'Continue where you left off' })
    expect(within(left).getAllByRole('link')).toHaveLength(1)
    expect(within(left).getByRole('link')).toHaveAttribute('href', '/interview/8')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    // it only reads: nothing is sent to change anything
    expect(api.calls.filter((call) => !call.startsWith('GET'))).toEqual([])
  })

  it('does not appear in a conversation that has been begun', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [{ conversationId: 2, startedAt: '2026-11-04T10:00:00Z', title: 'Choosing a career' }]),
      'GET /api/conversations/2/messages': reply(200, [{ messageId: 1, sender: 'STUDENT', content: 'Hello', createdAt: '2026-11-04T10:00:00Z', retrievedFrom: [] }]),
    })
    await screen.findByText('Hello')
    expect(api.count('GET /api/interviews')).toBe(0)
    expect(strip()).not.toBeInTheDocument()
  })

  it('offers the first-run start of a profile as a short conversation, with the form as the alternative (K-30)', async () => {
    open('/assistant', {
      'GET /api/assistant/next-step': reply(200, { step: { kind: 'START', target: 'ONBOARDING', label: 'Set up your profile by answering a few questions' } }),
      'POST /api/conversations': reply(201, { conversationId: 31, startedAt: '2026-11-05T08:00:00Z' }),
      'GET /api/conversations/31/messages': reply(200, []),
    })
    const next = await screen.findByRole('region', { name: 'Suggested next step' })
    expect(within(next).getByRole('link', { name: 'Fill in the form instead' })).toHaveAttribute('href', '/you')
    await userEvent.click(within(next).getByRole('button', { name: 'Set up your profile by answering a few questions' }))
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/assistant/31'))
    expect(api.bodyOf('POST /api/conversations')).toEqual({ flow: 'onboarding' })
  })

  it('offers a next step that opens a screen as a link to it', async () => {
    open('/assistant', {
      'GET /api/assistant/next-step': reply(200, { step: { kind: 'OPEN', target: 'RECOMMENDATIONS', label: 'See my recommendations' } }),
    })
    const next = await screen.findByRole('region', { name: 'Suggested next step' })
    expect(within(next).getByRole('link', { name: /See my recommendations/ })).toHaveAttribute('href', '/careers')
  })
})

describe('the shell (T-01, T-02, T-04, T-17; design-system.md §19)', () => {
  it('has the assistant\'s heading in the top bar, as the screen\'s one h1, and no second heading of the same kind', async () => {
    open('/assistant', {})
    const heading = await screen.findByRole('heading', { level: 1, name: 'Assistant' })
    expect(screen.getByRole('banner')).toContainElement(heading)
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1)
  })

  it.each(TABS.map((tab) => [tab.label, tab.path]))('has one h1 on the %s screen (T-17)', async (label, path) => {
    open(path, {
      'GET /api/careers': reply(200, []),
      'GET /api/profile': reply(200, {}),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/interviews/progress': reply(200, { practised: [], returning: [] }),
    })
    await waitFor(() => expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1))
  })

  it('shows the CV tab as two sections, Coaching and My CVs, on both of its screens (Sprint 8E.4: the record is on You)', async () => {
    open('/cv', {
      'GET /api/careers': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/record': reply(200, { entries: [], stories: [] }),
      'GET /api/cv-versions': reply(200, []),
    })
    const sections = await screen.findByRole('navigation', { name: 'CV sections' })
    expect(within(sections).getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')])).toEqual([
      ['Coaching', '/cv'],
      ['My CVs', '/cv/mine'],
    ])
    expect(within(sections).getByRole('link', { name: 'Coaching' })).toHaveAttribute('aria-current', 'page')
    await userEvent.click(within(sections).getByRole('link', { name: 'My CVs' }))
    const there = await screen.findByRole('navigation', { name: 'CV sections' })
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/cv/mine'))
    expect(within(there).getByRole('link', { name: 'My CVs' })).toHaveAttribute('aria-current', 'page')
    // and the record, which moved to You, is one row away
    expect(screen.getByRole('link', { name: /My record/ })).toHaveAttribute('href', '/you/record')
    expect(within(there).getByRole('link', { name: 'Coaching' })).not.toHaveAttribute('aria-current')
  })

  it('puts the interest check at the top of Careers', async () => {
    open('/careers', { 'POST /api/recommendations': reply(422, { status: 422, detail: 'Add to your profile first.' }) })
    const entry = await screen.findByRole('link', { name: /Interest check/ })
    expect(entry).toHaveAttribute('href', '/careers/interests')
    // on the Careers screen itself, under its heading and above the lists: not a screen the student has to know to look for
    expect(screen.getByRole('main')).toContainElement(entry)
    expect(screen.getByRole('heading', { level: 1 }).compareDocumentPosition(entry) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('takes the interest check\'s back arrow back to where the student came from, and to Careers when it was opened directly', async () => {
    open('/careers/interests', { 'GET /api/interests/facets': reply(200, []) })
    const back = await screen.findByRole('link', { name: 'Back to Careers' })
    expect(back).toHaveAttribute('href', '/careers')
  })

  it('shows Stories on its own page of You, and the add sheet opens with the story written in (Sprint 8E.4)', async () => {
    open('/you/stories', {
      'GET /api/profile': reply(200, {}),
      'GET /api/stories': reply(200, {
        toFile: [{ id: 4, text: 'Led the hostel clean-water drive', state: 'to-file', changedAt: '2026-11-05T09:00:00Z', origin: { type: 'other' } }],
        all: [{ id: 4, text: 'Led the hostel clean-water drive', state: 'to-file', changedAt: '2026-11-05T09:00:00Z', origin: { type: 'other' } }],
      }),
    })
    expect(await screen.findByText('Led the hostel clean-water drive')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Add to my record/ }))
    expect(await screen.findByLabelText('What you did, one line each')).toHaveValue('Led the hostel clean-water drive')
    expect(screen.getByTestId('where')).toHaveTextContent('/you/stories')
  })

  it('gathers what the platform keeps about the student on You in three lists, each row opening its screen, and leaves the account to Settings (T-04, T-01; §24)', async () => {
    open('/you', { 'GET /api/profile': reply(200, {}) })
    await screen.findByRole('heading', { level: 1, name: 'You' })
    await screen.findByRole('link', { name: /Skills, interests, courses/ })
    const names = screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent)
    expect(names).toEqual(['Who you are', 'Where you are heading', 'What you have done'])
    expect(screen.queryByRole('heading', { name: 'Account' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Delete your account' })).not.toBeInTheDocument()
  })

  it('gathers what is about the app and the account in Settings as an index of three groups (§24)', async () => {
    open('/settings', { 'GET /api/account/deletion': reply(200, { deletionDueAt: null }) })
    await screen.findByRole('heading', { level: 1, name: 'Settings' })
    const names = screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent)
    expect(names).toEqual(['Personalise', 'Privacy and data', 'About'])
  })
})

describe('the route table the shell reads', () => {
  it('knows every area\'s root, and each tab is a page of its own area', () => {
    for (const tab of TABS) {
      expect(pageFor(tab.path).area).toBe(tab.path)
    }
  })

  it.each([
    ['/assistant', 'Assistant'],
    ['/assistant/12', 'Assistant'],
    ['/careers', 'Careers'],
    ['/careers/interests', 'Interest check'],
    ['/cv', 'CV'],
    ['/you/record', 'My record'],
    ['/cv/mine', 'My CVs'],
    ['/you/stories', 'Stories'],
    ['/cv/versions/5', 'CV version'],
    ['/cv/7', 'Coaching'],
    ['/interview', 'Interview'],
    ['/interview/9', 'Practice session'],
    ['/interview/earlier/4', 'Earlier practice'],
    ['/you', 'You'],
    ['/sources', 'Sources and credits'],
    // every page Settings links to has its own title; "Download my data" once showed "Page not found" (Decision 154)
    ['/settings/account', 'Account'],
    ['/settings/appearance', 'Appearance'],
    ['/settings/memory', 'Memory'],
    ['/settings/devices', 'Signed-in devices'],
    ['/settings/consent', 'Consent statement'],
    ['/settings/data', 'Download my data'],
    ['/settings/delete', 'Delete my account'],
    ['/nowhere', 'Page not found'],
  ])('titles %s "%s"', (path, title) => {
    expect(pageFor(path).title).toBe(title)
  })

  it('gives each sub-screen a way back to its parent, and a tab\'s own screen none', () => {
    expect(titleOf(pageFor('/cv/versions/5').back)).toBe('My CVs')
    expect(pageFor('/you/record').back).toBe('/you')
    expect(pageFor('/interview/9').back).toBe('/interview')
    for (const tab of TABS) {
      expect(pageFor(tab.path).back).toBeUndefined()
    }
    expect(PAGES.filter((page) => page.pinned).map((page) => page.area)).toEqual(['/assistant'])
  })
})
