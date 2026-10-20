import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { EXAMPLE_KINDS, EXAMPLE_KIND_LABEL } from '../interviewText.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-10-19T10:00:00Z'

const CAREERS = [
  { careerId: 'C014', title: 'Actuary' },
  { careerId: 'C001', title: 'Software Engineer' },
]
const session = (conversationId, over = {}) => ({
  conversationId,
  startedAt: at,
  careerId: 'C014',
  careerTitle: 'Actuary',
  planned: 5,
  answered: 2,
  finished: false,
  maxAnswerChars: 1200,
  ...over,
})
const OPENING = {
  messageId: 1,
  sender: 'ASSISTANT',
  content: "Let's practise an interview for the career of Actuary.\n\nFirst question: Tell me about a time you used Mathematics.",
  createdAt: at,
  retrievedFrom: [],
  actions: [],
}

let api

function open(entry, routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({ 'GET /api/careers': reply(200, CAREERS), 'GET /api/interviews': reply(200, []), ...routes })
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  // Nothing the screen asked for was left unanswered by the test's routes.
  expect(api.unexpected).toEqual([])
})

const chooser = () => screen.getByLabelText('Career to practise for')
const startButton = () => screen.getByRole('button', { name: 'Start practice' })

describe('Interview practice: choosing a career and starting (FR-06; UC-06)', () => {
  it('offers the active careers to choose from, and cannot start until one is chosen', async () => {
    const user = userEvent.setup()
    open('/interview')

    expect(await screen.findByRole('heading', { level: 1, name: 'Interview practice' })).toBeInTheDocument()
    await screen.findByRole('option', { name: 'Actuary' })
    expect(within(chooser()).getAllByRole('option').map((o) => o.textContent)).toEqual([
      'Choose a career',
      'Actuary',
      'Software Engineer',
    ])
    expect(chooser()).toHaveValue('')
    expect(startButton()).toBeDisabled()

    await user.selectOptions(chooser(), 'C001')
    expect(startButton()).toBeEnabled()
    expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([])
  })

  it('starts a session for the chosen career and opens it', async () => {
    const user = userEvent.setup()
    open('/interview', {
      'POST /api/interviews': reply(201, session(7, { answered: 0 })),
      'GET /api/interviews/7': reply(200, session(7, { answered: 0 })),
      'GET /api/conversations/7/messages': reply(200, [OPENING]),
    })
    await screen.findByRole('option', { name: 'Actuary' })

    await user.selectOptions(chooser(), 'C014')
    await user.click(startButton())

    expect(await screen.findByRole('heading', { level: 1, name: 'Practice interview: Actuary' })).toBeInTheDocument()
    expect(await screen.findByText(/First question: Tell me about a time you used Mathematics/)).toBeInTheDocument()
    expect(api.bodyOf('POST /api/interviews')).toEqual({ careerId: 'C014' })
  })

  it('offers where the examples will come from, sends the choice with the career, and sends nothing if none is made (Decision 74)', async () => {
    const user = userEvent.setup()
    open('/interview', {
      'POST /api/interviews': reply(201, session(7, { answered: 0 })),
      'GET /api/interviews/7': reply(200, session(7, { answered: 0 })),
      'GET /api/conversations/7/messages': reply(200, [OPENING]),
    })
    await screen.findByRole('option', { name: 'Actuary' })
    const group = screen.getByRole('group', { name: EXAMPLE_KIND_LABEL })
    expect(within(group).getAllByRole('radio').map((radio) => radio.labels[0].textContent)).toEqual([
      EXAMPLE_KINDS[0].label, EXAMPLE_KINDS[1].label, EXAMPLE_KINDS[2].label, EXAMPLE_KINDS[3].label,
    ])
    expect(within(group).getByRole('radio', { name: EXAMPLE_KINDS[0].label })).toBeChecked()

    await user.selectOptions(chooser(), 'C014')
    await user.click(within(group).getByRole('radio', { name: 'Volunteering' }))
    await user.click(startButton())

    await screen.findByRole('heading', { level: 1, name: 'Practice interview: Actuary' })
    expect(api.bodyOf('POST /api/interviews')).toEqual({ careerId: 'C014', exampleKind: 'volunteering' })
  })

  it("shows the server's refusal as sent and stays on the screen", async () => {
    const user = userEvent.setup()
    open('/interview', {
      'POST /api/interviews': reply(422, {
        detail: "That career can't be chosen for a practice interview. Choose one from the list.",
      }),
    })
    await screen.findByRole('option', { name: 'Actuary' })

    await user.selectOptions(chooser(), 'C014')
    await user.click(startButton())

    expect(await screen.findByRole('alert')).toHaveTextContent(
      "That career can't be chosen for a practice interview. Choose one from the list.",
    )
    expect(screen.getByRole('heading', { level: 1, name: 'Interview practice' })).toBeInTheDocument()
    expect(startButton()).toBeEnabled()
  })

  it('has the career chosen when a recommendation or a chat button arrives with it, and does not keep it in the history', async () => {
    open({ pathname: '/interview', state: { careerId: 'C014' } })

    await waitFor(() => expect(chooser()).toHaveValue('C014'))
    expect(startButton()).toBeEnabled()
    expect(api.calls.some((call) => /C014/.test(call))).toBe(false)
    expect(api.calls.filter((call) => call.startsWith('POST'))).toEqual([])
  })

  it('leaves nothing chosen when the career asked for is not on the active list', async () => {
    open({ pathname: '/interview', state: { careerId: 'C999' } })

    await screen.findByRole('option', { name: 'Actuary' })
    expect(chooser()).toHaveValue('')
    expect(startButton()).toBeDisabled()
  })

  it('says so when the careers cannot be read, and starts nothing', async () => {
    open('/interview', { 'GET /api/careers': reply(503, { detail: 'The careers could not be loaded.' }) })

    expect(await screen.findByRole('alert')).toHaveTextContent('The careers could not be loaded.')
    expect(startButton()).toBeDisabled()
  })
})

describe("Interview practice: the student's own sessions", () => {
  it('lists them with the career, the start and how far each went, each a link to its screen, and marks a finished one', async () => {
    open('/interview', {
      'GET /api/interviews': reply(200, [session(9, { finished: true, answered: 5 }), session(8, { careerTitle: 'Software Engineer', answered: 2 })]),
    })

    const list = await screen.findByRole('region', { name: 'Your practice sessions' })
    const links = await within(list).findAllByRole('link')
    expect(links.map((link) => link.getAttribute('href'))).toEqual(['/interview/9', '/interview/8'])
    expect(links[0].textContent).toMatch(/^Actuary · .*2026.* · 5 of 5 answered · finished$/)
    expect(links[1].textContent).toMatch(/^Software Engineer · .* · 2 of 5 answered$/)
  })

  it('says so when there are none', async () => {
    open('/interview')

    expect(await screen.findByText('No practice sessions yet.')).toBeInTheDocument()
  })

  it('shows no score, grade, rating, readiness, voice or video control anywhere on the screen', async () => {
    open('/interview', { 'GET /api/interviews': reply(200, [session(9, { finished: true, answered: 5 })]) })
    await screen.findByRole('option', { name: 'Actuary' })
    await screen.findByRole('region', { name: 'Your practice sessions' })

    const text = screen.getByRole('main').textContent
    expect(text).not.toMatch(/\b(score|scores|grade|rating|readiness|ready|percent|pass|fail)\b|%/i)
    expect(screen.queryByRole('button', { name: /record|microphone|voice|video/i })).toBeNull()
  })
})
