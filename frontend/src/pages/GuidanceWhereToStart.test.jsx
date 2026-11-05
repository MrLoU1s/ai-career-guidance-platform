import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 1200, STATUS_POLL_MS: 100 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-10-22T10:00:00Z'

// The triage as the server stores it (Decision 83(g)(1)): four choices, one of which opens the check, and a line below the buttons.
const triage = {
  messageId: 1,
  sender: 'ASSISTANT',
  content: "Let's find a good place to start. Which of these is closest to where you are?",
  createdAt: at,
  retrievedFrom: [],
  actions: [
    { kind: 'QUESTION', target: 'QUESTION', label: "I'm not sure how this platform works", question: 'How does this platform work?' },
    { kind: 'OPEN', target: 'INTERESTS', label: "I'd like ideas about careers that could suit me" },
    { kind: 'SAY', target: 'SAY', label: 'I know roughly what I want, but not the next step' },
    { kind: 'SAY', target: 'SAY', label: 'I feel stuck or unsure of myself' },
  ],
  afterActions: 'Or tell me in your own words.',
}

let api

function open(routes, path = '/assistant/9') {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/conversations': reply(200, [{ conversationId: 9, startedAt: at, title: null }]),
    'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
      <Where />
    </MemoryRouter>,
  )
}

function Where() {
  const location = useLocation()
  return <span data-testid="where">{`${location.pathname} ${JSON.stringify(location.state)}`}</span>
}

afterEach(() => {
  expect(api.unexpected, 'the screen asked for nothing it should not').toEqual([])
})

describe('the triage in the conversation (Decision 83(g)(1))', () => {
  it('shows the four choices in the server\'s words and the line below them', async () => {
    open({ 'GET /api/conversations/9/messages': reply(200, [triage]) })

    // the choices that say their own words are rows (design-system.md §8.2, item 8); the one that opens a screen is a next step
    const replies = await screen.findByRole('list', { name: 'Suggested replies' })
    const next = screen.getByRole('list', { name: 'Next steps' })
    expect(within(replies).getAllByRole('button').map((b) => b.textContent)).toEqual([
      "I'm not sure how this platform works",
      'I know roughly what I want, but not the next step',
      'I feel stuck or unsure of myself',
    ])
    expect(within(next).getByRole('link', { name: "I'd like ideas about careers that could suit me" })).toBeInTheDocument()
    expect(screen.getByText('Or tell me in your own words.')).toBeInTheDocument()
  })

  it('opens the interest check with the conversation it came from, and the way back to it', async () => {
    const user = userEvent.setup()
    open({
      'GET /api/conversations/9/messages': reply(200, [triage]),
      'GET /api/interests/check': reply(200, { instrument: 'mini-ip', attribution: 'x', licenceUrl: 'https://a.test', items: [], answers: [] }),
    })

    await user.click(await screen.findByRole('link', { name: "I'd like ideas about careers that could suit me" }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/careers/interests'))
    expect(screen.getByTestId('where')).toHaveTextContent('"conversationId":"9"')
    expect(screen.getByTestId('where')).toHaveTextContent('"back":"/assistant/9"')
    expect(screen.getByTestId('where')).toHaveTextContent('"done":"/assistant/9"')
  })

  it("sends a fixed question, not the button's own words, when a button holds one", async () => {
    const user = userEvent.setup()
    const gate = deferred()
    open({
      'GET /api/conversations/9/messages': reply(200, [triage]),
      'POST /api/conversations/9/messages': () => gate.promise,
    })

    await user.click(await screen.findByRole('button', { name: "I'm not sure how this platform works" }))

    await waitFor(() => expect(api.count('POST /api/conversations/9/messages')).toBe(1))
    expect(api.bodyOf('POST /api/conversations/9/messages')).toEqual({ question: 'How does this platform work?' })
    gate.resolve(reply(200, { ...triage, messageId: 3, content: 'An answer.', actions: [], afterActions: undefined }))
  })

  it('sends the words of a choice the flow handles itself, as any button of a flow does', async () => {
    const user = userEvent.setup()
    const gate = deferred()
    open({
      'GET /api/conversations/9/messages': reply(200, [triage]),
      'POST /api/conversations/9/messages': () => gate.promise,
    })

    await user.click(await screen.findByRole('button', { name: 'I feel stuck or unsure of myself' }))

    await waitFor(() => expect(api.count('POST /api/conversations/9/messages')).toBe(1))
    expect(api.bodyOf('POST /api/conversations/9/messages')).toEqual({ question: 'I feel stuck or unsure of myself' })
    gate.resolve(reply(200, { ...triage, messageId: 3, content: 'Thank you for telling me.', actions: [], afterActions: undefined }))
  })

  it('shows the line below the buttons of the latest message only', async () => {
    open({
      'GET /api/conversations/9/messages': reply(200, [
        triage,
        { messageId: 2, sender: 'STUDENT', content: 'chess', createdAt: at, retrievedFrom: [] },
        { messageId: 3, sender: 'ASSISTANT', content: 'Could you say a bit more?', createdAt: at, retrievedFrom: [], actions: [] },
      ]),
    })

    await screen.findByText('Could you say a bit more?')
    // the triage is no longer the latest message, so neither its buttons nor the line that belongs to them
    expect(screen.queryByText('Or tell me in your own words.')).toBeNull()
    expect(screen.queryByRole('list', { name: 'Next steps' })).toBeNull()
  })
})
