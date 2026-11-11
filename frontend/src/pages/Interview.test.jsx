import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { chooseCareer, reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-10-28T10:00:00Z'

const CAREERS = [
  { careerId: 'C014', title: 'Actuary' },
  { careerId: 'C001', title: 'Software Engineer' },
]
const JOBS = [{ jobDescriptionId: 4, title: 'Junior Developer', createdAt: at, words: 120 }]
const PREPARING = { interviewSessionId: 9, createdAt: at, status: 'PREPARING', career: { careerId: 'C001', title: 'Software Engineer' },
  jobTitle: 'Junior Developer', maxAnswerChars: 6000, stage: 'questions' }

let api

function open(entry, routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/careers': reply(200, CAREERS),
    'GET /api/job-descriptions': reply(200, JOBS),
    'GET /api/interviews': reply(200, { sessions: [], earlier: [] }),
    'GET /api/interviews/progress': reply(200, { sessions: 0, practised: [], returning: [] }),
    'GET /api/record': reply(200, { entries: [], stories: [], maxEntries: 60 }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('Interview practice, version 2: starting a session (FR-06; Decision 99)', () => {
  it('needs a career, may take a kept job description, and opens the session it started', async () => {
    const user = userEvent.setup()
    let sent = null
    open('/interview', {
      'POST /api/interviews': (init) => {
        sent = JSON.parse(init.body)
        return reply(202, { interviewSessionId: 9 })
      },
      'GET /api/interviews/9': reply(200, PREPARING),
    })
    const start = await screen.findByRole('button', { name: 'Start practice' })
    await waitFor(() => expect(screen.getByLabelText('Career to practise for')).toBeEnabled())
    // T-03: the button stays enabled; pressed with no career, it says so beside the career, moves focus there and sends nothing
    expect(start).toBeEnabled()
    await user.click(start)
    expect(screen.getByText('Choose a career first.')).toBeInTheDocument()
    expect(screen.getByLabelText('Career to practise for')).toHaveFocus()
    expect(screen.getByLabelText('Career to practise for')).toHaveAttribute('aria-invalid', 'true')
    expect(api.calls.filter((c) => c.startsWith('POST'))).toEqual([])
    await chooseCareer(user, 'Career to practise for', 'Software Engineer')
    expect(screen.queryByText('Choose a career first.')).not.toBeInTheDocument()
    // the job description is chosen in the one picker's sheet (Sprint 8E.5)
    await user.click(screen.getByRole('button', { name: /^Job description/ }))
    await user.click(await screen.findByRole('button', { name: 'Junior Developer · 120 words' }))
    await user.click(screen.getByLabelText('Study or projects'))
    await user.click(start)

    expect(await screen.findByText('Planning questions in the way this field interviews…')).toBeInTheDocument()
    expect(sent).toEqual({ careerId: 'C001', jobDescriptionId: 4, exampleKind: 'study' })
  })

  it('keeps a pasted job description and chooses it', async () => {
    const user = userEvent.setup()
    open('/interview', {
      'POST /api/job-descriptions': reply(201, { jobDescriptionId: 5, title: 'Data Analyst', createdAt: at, words: 80 }),
    })
    await user.click(await screen.findByRole('button', { name: /^Job description/ }))
    const sheet = await screen.findByRole('dialog', { name: 'Job description' })
    await user.click(within(sheet).getByRole('tab', { name: 'Paste' }))
    await user.type(within(sheet).getByLabelText('Name it (optional)'), 'Data Analyst')
    await user.type(within(sheet).getByLabelText('Paste the job description'), 'We need SQL and teamwork.')
    await user.click(within(sheet).getByRole('button', { name: 'Keep this job description' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: /^Job description/ })).toHaveTextContent('Data Analyst')
  })

  it('puts a session not finished first on the page, and the form is one group with "Start practice" pinned (Sprint 8E.5)', async () => {
    open('/interview', {
      'GET /api/interviews': reply(200, {
        sessions: [
          { interviewSessionId: 9, createdAt: at, status: 'READY', career: { careerId: 'C001', title: 'Software Engineer' }, jobTitle: null, planned: 6, answered: 2 },
          { interviewSessionId: 8, createdAt: at, status: 'FINISHED', career: { careerId: 'C001', title: 'Software Engineer' }, jobTitle: null, planned: 6, answered: 6 },
        ],
        earlier: [],
      }),
    })
    const main = within(await screen.findByRole('main'))
    const resume = await main.findByRole('link', { name: /Software Engineer/ })
    expect(resume).toHaveAttribute('href', '/interview/9')
    expect(resume).toHaveTextContent('Continue where you left off')
    expect(resume).toHaveTextContent('2 of 6 answered')
    // first on the page: before the form
    expect(resume.compareDocumentPosition(main.getByRole('button', { name: 'Start practice' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    // one group of rows, and the button pinned above the tab bar
    expect(main.getByRole('region', { name: 'Set up a practice' })).toBeInTheDocument()
    const start = main.getByRole('button', { name: 'Start practice' })
    expect(start.parentElement.parentElement.className).toMatch(/sticky/)
    expect(start.parentElement.parentElement.className).toMatch(/bottom-\(--shell-bottom\)/)
    // a finished session is not offered to continue
    expect(main.getAllByRole('link', { name: /Software Engineer/ })).toHaveLength(1)
  })

  it('lists the sessions, the earlier version read only, and progress with no score', async () => {
    open('/interview', {
      'GET /api/interviews': reply(200, {
        sessions: [{ interviewSessionId: 9, createdAt: at, status: 'FINISHED', career: { careerId: 'C001', title: 'Software Engineer' },
          jobTitle: null, planned: 6, answered: 4 }],
        earlier: [{ conversationId: 3, startedAt: at, careerTitle: 'Actuary' }],
      }),
      'GET /api/interviews/progress': reply(200, {
        sessions: 2,
        practised: [{ requirement: 'SQL for reporting', sessions: 2 }],
        returning: [{ requirement: 'SQL for reporting', sessions: 2 }],
      }),
    })
    // the sessions are the tab's history (Sprint 8E.2): the drawer opens from the bar; the page no longer lists them under its form
    expect(screen.queryByRole('region', { name: 'Your practice sessions' })).not.toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: 'Open your practice sessions' }))
    const list = await screen.findByRole('dialog', { name: 'Your practice sessions' })
    const session = await within(list).findByRole('link', { name: 'Software Engineer' })
    expect(session).toHaveAttribute('href', '/interview/9')
    expect(session).toHaveAccessibleDescription('4 of 6 answered · finished')
    expect(within(list).getByRole('link', { name: 'Actuary' })).toHaveAttribute('href', '/interview/earlier/3')
    const progress = await screen.findByRole('region', { name: 'Your practice so far' })
    expect(within(progress).getByText('Keeps coming back')).toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/score|readiness|\bready\b|%/i)
  })
})
