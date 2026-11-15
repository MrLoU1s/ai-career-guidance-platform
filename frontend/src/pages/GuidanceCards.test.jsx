import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

// The waits are shortened so the tests need not sit through a real minute or a real five seconds.
vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 1200, STATUS_POLL_MS: 100 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-09-29T10:00:00Z'
const conversation = (conversationId, title = null) => ({ conversationId, startedAt: at, title })
const asked = (content, messageId = 1) => ({ messageId, sender: 'STUDENT', content, createdAt: at, retrievedFrom: [] })
const assistant = (content, extra = {}, messageId = 2) => ({
  messageId,
  sender: 'ASSISTANT',
  content,
  createdAt: at,
  retrievedFrom: [],
  actions: [],
  ...extra,
})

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

describe('cards, choices and a profile change on offer (items A1, A3, U4)', () => {
  const profile = {
    declaredSkills: ['Writing'],
    interests: [],
    courseHistory: { programme: 'BBIT', courses: [] },
    personalConstraints: [],
  }
  const offer = assistant('I can add that to your profile. Nothing changes unless you press Add.', {
    cards: [{ type: 'CONFIRM', action: 'ADD_SKILLS', skills: ['Programming'], prompt: 'Add Programming to the skills on your profile?' }],
  })
  const routesWithOffer = (extra = {}) => ({
    'GET /api/conversations': reply(200, [conversation(2, 'Add programming')]),
    'GET /api/conversations/2/messages': reply(200, [asked('Add programming to my skills'), offer]),
    ...extra,
  })

  it('shows a recommendation card with the careers in order and no score, each row a link to its career (Decision 150)', async () => {
    const careers = [
      { rank: 1, careerId: 'C014', title: 'Actuary', industry: 'Finance', description: 'Assesses risk.', requiredSkills: ['Mathematics'], entryRoutes: 'A degree.', routeNotes: [] },
      { rank: 2, careerId: 'C001', title: 'Software Engineer', industry: 'ICT', description: 'Builds software.', requiredSkills: ['Programming'], entryRoutes: 'A degree.', routeNotes: [] },
    ]
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'Show my recommendations')]),
      'GET /api/conversations/2/messages': reply(200, [
        asked('Show my recommendations'),
        assistant('Here are the careers that fit the profile you have written, in order.', {
          cards: [{ type: 'RECOMMENDATIONS', items: careers }],
        }),
      ]),
    })

    const card = await screen.findByRole('region', { name: 'Your recommended careers' })

    expect(card.textContent).toMatch(/Actuary.*Software Engineer/s)
    expect(card.textContent).not.toMatch(/score|percent|%|match|fit/i)
    // the rows are the Careers page's: each opens the career at its own address, where the record, the why and the actions are
    const rows = within(card).getAllByRole('link')
    expect(rows.map((row) => row.getAttribute('href'))).toEqual(['/careers/C014', '/careers/C001'])
    expect(rows[0]).toHaveTextContent('Actuary')
    expect(rows[0]).toHaveTextContent('Finance')
    expect(within(card).queryByText('Assesses risk.')).not.toBeInTheDocument()
  })

  it('offers a profile change as Add and No thanks, and saves nothing until Add is pressed', async () => {
    open('/assistant/2', routesWithOffer({
      'GET /api/profile': reply(200, profile),
      'PUT /api/profile': reply(200, { ...profile, declaredSkills: ['Writing', 'Programming'] }),
    }))
    const user = userEvent.setup()
    await screen.findByText('Add Programming to the skills on your profile?')

    expect(api.calls).not.toContain('PUT /api/profile')
    await user.click(screen.getByRole('button', { name: 'Add' }))

    expect(await screen.findByText('Added to your profile.')).toBeInTheDocument()
    expect(api.bodyOf('PUT /api/profile')).toEqual({
      declaredSkills: ['Writing', 'Programming'],
      interests: [],
      courseHistory: { programme: 'BBIT', courses: [] },
      personalConstraints: [],
    })
  })

  it('leaves the profile alone when the student says no', async () => {
    open('/assistant/2', routesWithOffer())
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'No thanks' }))

    expect(await screen.findByText('Nothing was changed.')).toBeInTheDocument()
    expect(api.calls).not.toContain('PUT /api/profile')
    expect(api.calls).not.toContain('GET /api/profile')
  })

  it('shows the refusal of the profile endpoint and keeps the offer open when the change cannot be saved', async () => {
    open('/assistant/2', routesWithOffer({
      'GET /api/profile': reply(200, profile),
      'PUT /api/profile': reply(400, { detail: 'At most 8 skills.' }),
    }))
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Add' }))

    expect(await screen.findByText(/At most 8 skills/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add' })).toBeEnabled()
  })

  it('asks the last question again about the career chosen from a "Do you mean" answer', async () => {
    const gate = deferred()
    let answered = false
    const clarify = assistant('Do you mean Civil Engineer or Software Engineer?', {
      actions: [
        { kind: 'ASK', target: 'ASK', label: 'Civil Engineer', careerId: 'C004' },
        { kind: 'ASK', target: 'ASK', label: 'Software Engineer', careerId: 'C001' },
      ],
    })
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What do I need to study?')]),
      'GET /api/conversations/2/messages': () =>
        reply(
          200,
          answered
            ? [asked('What do I need to study?'), clarify, asked('What do I need to study? (about Civil Engineer)', 3), assistant('A degree in civil engineering.', {}, 4)]
            : [asked('What do I need to study?'), clarify],
        ),
      'POST /api/conversations/2/messages': () =>
        gate.promise.then((response) => {
          answered = true
          return response
        }),
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Civil Engineer' }))

    expect(api.bodyOf('POST /api/conversations/2/messages')).toEqual({ question: 'What do I need to study? (about Civil Engineer)' })
    gate.resolve(reply(200, assistant('A degree in civil engineering.', {}, 4)))
    expect(await screen.findByText('A degree in civil engineering.')).toBeInTheDocument()
  })

  it('sends the words of a choice button as the student\'s next message (onboarding)', async () => {
    const gate = deferred()
    const step = assistant('Thanks. What are you good at?', {
      actions: [
        { kind: 'SAY', target: 'SAY', label: 'Skip this question' },
        { kind: 'SAY', target: 'SAY', label: 'Stop setting up my profile' },
      ],
    })
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'BBIT')]),
      'GET /api/conversations/2/messages': reply(200, [step]),
      'POST /api/conversations/2/messages': () => gate.promise,
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Skip this question' }))

    expect(api.bodyOf('POST /api/conversations/2/messages')).toEqual({ question: 'Skip this question' })
    gate.resolve(reply(200, assistant('No problem.', {}, 4)))
  })

  it('opens a new conversation that starts in the flow a START button names, and goes to it', async () => {
    const begin = assistant('Let us set up your profile. Which degree programme are you studying?', {
      actions: [{ kind: 'START', target: 'EXPLORATION', label: 'Help me work out what I want to do' }],
    })
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'x')]),
      'GET /api/conversations/2/messages': reply(200, [begin]),
      'POST /api/conversations': reply(201, { conversationId: 9, startedAt: at, title: null }),
      'GET /api/conversations/9/messages': reply(200, [assistant('What do you enjoy?', {}, 1)]),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Help me work out what I want to do' }))

    expect(api.bodyOf('POST /api/conversations')).toEqual({ flow: 'exploration' })
    expect(await screen.findByText('What do you enjoy?')).toBeInTheDocument()
  })

  it('opens a conversation about a coaching run from "Discuss this coaching" (item J4; Decision 98)', async () => {
    const run = { coachingRunId: 7, createdAt: at, status: 'DONE', career: null, jobTitle: 'Junior analyst', parts: {} }
    open('/cv/7', {
      'GET /api/cv-coaching/7': reply(200, run),
      'POST /api/conversations': reply(201, { conversationId: 9, startedAt: at, title: null }),
      'GET /api/conversations': reply(200, [conversation(9)]),
      'GET /api/conversations/9/messages': reply(200, [assistant('I have your CV coaching for Junior analyst open.', {}, 1)]),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Discuss this coaching' }))

    expect(api.bodyOf('POST /api/conversations')).toEqual({ flow: 'cv-coaching', coachingRunId: 7 })
    expect(await screen.findByText(/I have your CV coaching for Junior analyst open/)).toBeInTheDocument()
  })

  it('does not follow a START button for a flow it does not know', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'x')]),
      'GET /api/conversations/2/messages': reply(200, [
        assistant('Hello.', { actions: [{ kind: 'START', target: 'DELETE_EVERYTHING', label: 'Do it' }] }),
      ]),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Do it' }))

    expect(api.calls).not.toContain('POST /api/conversations')
  })
})
