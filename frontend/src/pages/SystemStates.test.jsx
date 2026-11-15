import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

// Sprint 8C.4, layer 6 (design-system.md §20): what each screen shows while it loads, when a load fails and when it has nothing in it
// yet: a skeleton and the screen's own heading, "Try again" on the load that failed, and a button that does what an empty place says.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

function open(path, routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

const PROFILE = {
  declaredSkills: ['Python'],
  interests: [],
  courseHistory: { programme: 'BSc Statistics', courses: [] },
  personalConstraints: [],
  aspiration: '',
}

describe('a screen that is loading has its heading and a skeleton, never a bare line (T-15, T-17)', () => {
  it('Profile: the heading from the first frame, a status that says what loads, and the page in the place of both', async () => {
    const held = deferred()
    open('/you', { 'GET /api/profile': () => held.promise })
    expect(screen.getByRole('heading', { level: 1, name: 'You' })).toBeInTheDocument()
    expect(screen.getAllByRole('status').some((status) => status.textContent === 'Loading your profile…')).toBe(true)
    held.resolve(reply(200, PROFILE))
    expect(await screen.findByRole('link', { name: /Skills, interests, courses/ })).toBeInTheDocument()
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1)
  })

  it('a CV version: the route\'s heading until the CV\'s name arrives, not a bare ellipsis', async () => {
    const held = deferred()
    open('/cv/versions/5', {
      'GET /api/cv-versions/5': () => held.promise,
      'GET /api/record': reply(200, { entries: [], stories: [] }),
      'GET /api/job-descriptions': reply(200, []),
    })
    expect(await screen.findByRole('heading', { level: 1, name: 'CV version' })).toBeInTheDocument()
    expect(screen.getByText('Loading this CV…')).toBeInTheDocument()
    held.resolve(
      reply(200, { version: { id: 5, name: 'Graduate CV', profile: '', entries: [], wording: {}, jobDescriptionId: null }, preview: null }),
    )
    expect(await screen.findByRole('heading', { level: 1, name: 'Graduate CV' })).toBeInTheDocument()
  })

  it('a practice session: its heading while it is read', async () => {
    const held = deferred()
    open('/interview/9', { 'GET /api/interviews/9': () => held.promise })
    expect(await screen.findByRole('heading', { level: 1, name: 'Practice session' })).toBeInTheDocument()
    expect(screen.getByText('Loading the session…')).toBeInTheDocument()
  })

  it('the assistant: its history and an open conversation each have a skeleton of their own', async () => {
    const list = deferred()
    const thread = deferred()
    open('/assistant/3', {
      'GET /api/conversations': () => list.promise,
      'GET /api/conversations/3/messages': () => thread.promise,
    })
    expect(await screen.findByText('Loading the conversation…')).toBeInTheDocument()
    // the history is a drawer (design-system.md §23): opened, it shows its own skeleton while its list is read
    await userEvent.click(await screen.findByRole('button', { name: 'Open your conversations' }))
    expect((await screen.findAllByText('Loading your conversations…')).length).toBeGreaterThan(0)
    list.resolve(reply(200, [{ conversationId: 3, title: 'Actuarial science', startedAt: '2026-11-05T09:00:00Z' }]))
    thread.resolve(reply(200, []))
    await waitFor(() => expect(screen.queryByText('Loading the conversation…')).not.toBeInTheDocument())
  })
})

describe('a load that fails says why and has its own "Try again" (T-32)', () => {
  it('Profile reads again when asked and then shows the page', async () => {
    const user = userEvent.setup()
    open('/you', {
      'GET /api/profile': [reply(500, { status: 500, detail: 'Your profile could not be read.' }), reply(200, PROFILE)],
    })
    expect(await screen.findByText('Your profile could not be read.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'You' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('link', { name: /Skills, interests, courses/ })).toBeInTheDocument()
    expect(api.count('GET /api/profile')).toBe(2)
  })

  it('the history reads again, and the open conversation reads again', async () => {
    const user = userEvent.setup()
    open('/assistant/3', {
      'GET /api/conversations': [reply(500, { status: 500, detail: 'The list failed.' }), reply(200, [])],
      'GET /api/conversations/3/messages': [reply(500, { status: 500, detail: 'The thread failed.' }), reply(200, [])],
    })
    expect(await screen.findByText('The thread failed.')).toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: 'Open your conversations' }))
    expect(await screen.findByText('The list failed.')).toBeInTheDocument()
    // each place has its own button: the history's is in the drawer, the thread's in the conversation
    const history = within(screen.getByRole('dialog', { name: 'Your conversations' })).getByRole('button', { name: 'Try again' })
    const thread = within(screen.getByRole('region', { name: 'Conversation' })).getByRole('button', { name: 'Try again' })
    await user.click(history)
    await waitFor(() => expect(screen.queryByText('The list failed.')).not.toBeInTheDocument())
    expect(api.count('GET /api/conversations')).toBe(2)
    await user.click(thread)
    await waitFor(() => expect(screen.queryByText('The thread failed.')).not.toBeInTheDocument())
    expect(api.count('GET /api/conversations/3/messages')).toBe(2)
  })

  it('Careers reads the ranking again', async () => {
    const user = userEvent.setup()
    open('/careers', {
      'POST /api/recommendations': [reply(500, { status: 500, detail: 'The ranking failed.' }), reply(200, { results: [] })],
      // a ranking that is made goes on to ask for the two lists after it
      'POST /api/recommendations/aspiration': reply(409, { status: 409, detail: 'No note.' }),
      'POST /api/recommendations/directions': reply(409, { status: 409, detail: 'Nothing known yet.' }),
    })
    expect(await screen.findByText('The ranking failed.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    await waitFor(() => expect(screen.queryByText('The ranking failed.')).not.toBeInTheDocument())
    expect(api.count('POST /api/recommendations')).toBe(2)
  })

  it('a coaching run that is there but cannot be read can be read again; one that is not there cannot', async () => {
    const user = userEvent.setup()
    open('/cv/7', {
      'GET /api/cv-coaching/7': [
        reply(500, { status: 500, detail: 'The run failed.' }),
        reply(200, { coachingRunId: 7, status: 'DONE', createdAt: '2026-11-04T10:00:00Z', parts: {} }),
      ],
    })
    expect(await screen.findByText('The run failed.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    await waitFor(() => expect(screen.queryByText('The run failed.')).not.toBeInTheDocument())
  })

  it('a coaching run that does not exist offers no "Try again"', async () => {
    open('/cv/99', { 'GET /api/cv-coaching/99': reply(404, { status: 404, detail: 'There is no such coaching.' }) })
    expect(await screen.findByText('There is no such coaching.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
  })
})

describe('an empty place ends in the button its words name (T-15)', () => {
  it('Careers, for a profile that is not enough: the interest check and the profile', async () => {
    open('/careers', { 'POST /api/recommendations': reply(409, { status: 409, detail: 'Add a programme and a skill first.' }) })
    expect(await screen.findByText('Add a programme and a skill first.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Take the interest check' })).toHaveAttribute('href', '/careers/interests')
    expect(screen.getByRole('link', { name: 'Add your programme and skills' })).toHaveAttribute('href', '/you')
  })

  it('past coaching: "Choose a CV to coach" takes focus to the CV field', async () => {
    const user = userEvent.setup()
    open('/cv', {
      'GET /api/careers': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/cv-coaching': reply(200, []),
    })
    await user.click(await screen.findByRole('button', { name: 'Open your past coaching' }))
    await user.click(await screen.findByRole('button', { name: 'Choose a CV to coach' }))
    await waitFor(() => expect(document.getElementById('cv-file')).toHaveFocus())
  })

  it('practice sessions: "Choose a career to practise for" takes focus to the career field', async () => {
    const user = userEvent.setup()
    open('/interview', {
      'GET /api/careers': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/interviews': reply(200, { sessions: [], earlier: [] }),
      'GET /api/interviews/progress': reply(200, { sessions: 0, practised: [], returning: [] }),
    })
    await user.click(await screen.findByRole('button', { name: 'Open your practice sessions' }))
    await user.click(await screen.findByRole('button', { name: 'Choose a career to practise for' }))
    await waitFor(() => expect(document.getElementById('career')).toHaveFocus())
  })

  it('the record: the ways in are buttons', async () => {
    open('/you/record', { 'GET /api/record': reply(200, { entries: [], stories: [], maxEntries: 60 }) })
    expect(await screen.findByRole('button', { name: 'Start from a CV' })).toBeInTheDocument()
  })

  it('My CVs: the CV list names the form below it', async () => {
    const user = userEvent.setup()
    open('/cv/mine', {
      'GET /api/cv-versions': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      // the new CV's career picker (Decision 149) reads the careers when the sheet opens
      'GET /api/careers': reply(200, []),
    })
    await user.click(await screen.findByRole('button', { name: 'Name your first CV' }))
    expect(document.getElementById('version-name')).toHaveFocus()
  })

  it('an empty history: "Ask your first question" puts the student in the box', async () => {
    const user = userEvent.setup()
    open('/assistant', {})
    await user.click(await screen.findByRole('button', { name: 'Open your conversations' }))
    const history = await screen.findByRole('dialog', { name: 'Your conversations' })
    await user.click(await within(history).findByRole('link', { name: 'Ask your first question' }))
    await waitFor(() => expect(document.getElementById('question')).toHaveFocus())
  })
})

describe('the long introductions sit behind "How this works", closed, and are not cut (T-15, W-07)', () => {
  it.each([
    ['/cv', { 'GET /api/careers': reply(200, []), 'GET /api/job-descriptions': reply(200, []), 'GET /api/cv-coaching': reply(200, []) }, 'You will see what the job asks for'],
    ['/careers/interests', {}, "The check starts with short questions from the platform's own list"],
  ])('%s', async (path, routes, words) => {
    open(path, routes)
    const summary = await screen.findByText('How this works')
    const details = summary.closest('details')
    expect(details).not.toHaveAttribute('open')
    expect(within(details).getByText(words, { exact: false })).toBeInTheDocument()
  })
})
