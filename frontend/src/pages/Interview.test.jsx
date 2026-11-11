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
    await screen.findByRole('option', { name: 'Junior Developer · 120 words' })
    await user.selectOptions(screen.getByLabelText('Job description (optional)'), '4')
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
    await user.click(await screen.findByRole('button', { name: 'Paste a new job description' }))
    await user.type(screen.getByLabelText('Name it (optional)'), 'Data Analyst')
    await user.type(screen.getByLabelText('The job description'), 'We need SQL and teamwork.')
    await user.click(screen.getByRole('button', { name: 'Keep this job description' }))
    await waitFor(() => expect(screen.getByLabelText('Job description (optional)')).toHaveValue('5'))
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
