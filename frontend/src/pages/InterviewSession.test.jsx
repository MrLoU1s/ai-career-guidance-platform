import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { deferred, eventStream, frame, reply, stubApi } from '../test/helpers.js'

// The waits are shortened so the tests need not sit through a real minute or a real five seconds.
vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 1200, STATUS_POLL_MS: 100 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-10-19T10:00:00Z'

const view = (over = {}) => ({
  conversationId: 7,
  startedAt: at,
  careerId: 'C014',
  careerTitle: 'Actuary',
  planned: 5,
  answered: 0,
  finished: false,
  maxAnswerChars: 1200,
  ...over,
})
const buttons = [
  { kind: 'SAY', target: 'SAY', label: 'Skip this question' },
  { kind: 'SAY', target: 'SAY', label: 'End the practice' },
]
const opening = {
  messageId: 1,
  sender: 'ASSISTANT',
  content: "Let's practise an interview for the career of Actuary.\n\nFirst question: Tell me about a time you used Mathematics.",
  createdAt: at,
  retrievedFrom: [],
  actions: buttons,
}
const answer1 = { messageId: 2, sender: 'STUDENT', content: 'I tutored maths for two years.', createdAt: at, retrievedFrom: [] }
const guidance1 = {
  messageId: 3,
  sender: 'ASSISTANT',
  content: 'You gave the situation and your action [1]. Add the result.\n\nNext question: Tell me about a time you worked with a team.',
  createdAt: at,
  retrievedFrom: [{ documentId: 'star-method', title: 'The STAR method' }],
  citations: [{ number: 1, source: 1 }],
  actions: buttons,
}

let api

function open(routes, path = '/interview/7') {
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

const box = () => screen.getByLabelText('Your answer')
const send = () => screen.getByRole('button', { name: 'Send answer' })
const thread = () => screen.getByRole('list', { name: 'Messages' })

/** A session whose first answer is held until the test releases it; the stub keeps the state a server would. */
function sessionRoutes(gate, over = {}) {
  let answered = false
  return {
    'GET /api/interviews/7': () => reply(200, view({ answered: answered ? 1 : 0 })),
    'GET /api/conversations/7/messages': () => reply(200, answered ? [opening, answer1, guidance1] : [opening]),
    'POST /api/conversations/7/messages': () =>
      gate.promise.then((released) => {
        answered = true
        return released
      }),
    'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    ...over,
  }
}

describe('a practice interview session (FR-06; item G3)', () => {
  it('opens with the fixed opening and first question, the progress, and skip and end as the server worded them', async () => {
    open({
      'GET /api/interviews/7': reply(200, view()),
      'GET /api/conversations/7/messages': reply(200, [opening]),
    })

    expect(await screen.findByRole('heading', { level: 1, name: 'Practice interview: Actuary' })).toBeInTheDocument()
    expect(screen.getByText('0 of 5 answered')).toBeInTheDocument()
    expect(await screen.findByText(/First question: Tell me about a time you used Mathematics/)).toBeInTheDocument()
    const next = within(thread()).getByRole('list', { name: 'Next steps' })
    expect(within(next).getAllByRole('button').map((b) => b.textContent)).toEqual(['Skip this question', 'End the practice'])
    expect(screen.getByRole('link', { name: 'Back to Interview practice' })).toHaveAttribute('href', '/interview')
    expect(send()).toBeDisabled()
  })

  it('limits the box to the longest answer the server accepts, and shows the count against it', async () => {
    const user = userEvent.setup()
    open({
      'GET /api/interviews/7': reply(200, view({ maxAnswerChars: 20 })),
      'GET /api/conversations/7/messages': reply(200, [opening]),
    })
    await screen.findByText(/First question/)

    expect(box()).toHaveAttribute('maxlength', '20')
    expect(screen.getByText('0 of 20 characters')).toBeInTheDocument()
    await user.type(box(), 'I tutored maths')
    expect(screen.getByText('15 of 20 characters')).toBeInTheDocument()
    expect(send()).toBeEnabled()
  })

  it('sends the answer, shows it with the progress while the reply is written, then shows the stored turn with its sources', async () => {
    const user = userEvent.setup()
    const gate = deferred()
    open(sessionRoutes(gate))
    await screen.findByText(/First question/)

    await user.type(box(), 'I tutored maths for two years.')
    await user.click(send())

    expect(await within(thread()).findByText('I tutored maths for two years.')).toBeInTheDocument()
    expect(box()).toHaveValue('')
    expect(box()).toBeDisabled()
    expect(api.bodyOf('POST /api/conversations/7/messages')).toEqual({ question: 'I tutored maths for two years.' })
    expect(within(thread()).queryByRole('list', { name: 'Next steps' })).toBeNull()

    gate.resolve(reply(200, guidance1))

    expect(await screen.findByText(/You gave the situation and your action/)).toBeInTheDocument()
    expect(screen.getByText('1 of 5 answered')).toBeInTheDocument()
    expect(screen.getByText('The STAR method', { exact: false })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Source 1: The STAR method' })).toBeInTheDocument()
    // skip and end belong to the latest reply only
    expect(within(thread()).getAllByRole('list', { name: 'Next steps' })).toHaveLength(1)
    expect(box()).toBeEnabled()
  })

  it("sends a button's own words as the student's next message", async () => {
    const user = userEvent.setup()
    const gate = deferred()
    open(sessionRoutes(gate))
    await screen.findByText(/First question/)

    await user.click(screen.getByRole('button', { name: 'Skip this question' }))

    await waitFor(() => expect(api.count('POST /api/conversations/7/messages')).toBe(1))
    expect(api.bodyOf('POST /api/conversations/7/messages')).toEqual({ question: 'Skip this question' })
    gate.resolve(reply(200, guidance1))
    await screen.findByText(/You gave the situation/)
  })

  it('puts an answer that got no reply back in the box with the reason, and keeps every earlier turn', async () => {
    const user = userEvent.setup()
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': reply(200, [opening, answer1, guidance1]),
      'POST /api/conversations/7/messages': reply(503, { detail: 'An answer could not be produced right now. Please try again.' }),
    })
    await screen.findByText(/You gave the situation/)

    await user.type(box(), 'I led the club.')
    await user.click(send())

    expect(await screen.findByRole('alert')).toHaveTextContent('An answer could not be produced right now. Please try again.')
    await waitFor(() => expect(box()).toHaveValue('I led the club.'))
    expect(screen.getByText('I tutored maths for two years.')).toBeInTheDocument()
    expect(screen.getByText(/You gave the situation/)).toBeInTheDocument()
  })

  it("shows the server's refusal of an answer that is too long, as sent, and keeps the answer", async () => {
    const user = userEvent.setup()
    open({
      'GET /api/interviews/7': reply(200, view()),
      'GET /api/conversations/7/messages': reply(200, [opening]),
      'POST /api/conversations/7/messages': reply(422, { detail: 'Please keep your answer to 1200 characters or fewer. Yours has 1201.' }),
    })
    await screen.findByText(/First question/)

    await user.type(box(), 'an answer')
    await user.click(send())

    expect(await screen.findByRole('alert')).toHaveTextContent('Please keep your answer to 1200 characters or fewer. Yours has 1201.')
    await waitFor(() => expect(box()).toHaveValue('an answer'))
  })

  it('takes no more answers once the session has finished, and offers another practice', async () => {
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 5, finished: true })),
      'GET /api/conversations/7/messages': reply(200, [
        opening,
        answer1,
        { ...guidance1, content: 'You gave the action.\n\nThat was the last question.', actions: [] },
      ]),
    })

    expect(await screen.findByText('That was the last question.')).toBeInTheDocument()
    expect(screen.getByText('5 of 5 answered')).toBeInTheDocument()
    expect(screen.queryByLabelText('Your answer')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Send answer' })).toBeNull()
    expect(within(thread()).queryByRole('list', { name: 'Next steps' })).toBeNull()
    expect(screen.getByText(/This practice session is finished/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Start another practice' })).toHaveAttribute('href', '/interview')
  })

  it("does not show another student's session, or one that does not exist: the server's own words and a way back", async () => {
    open({
      'GET /api/interviews/7': reply(404, { detail: 'Conversation not found.' }),
      'GET /api/conversations/7/messages': reply(404, { detail: 'Conversation not found.' }),
    })

    expect(await screen.findByRole('alert')).toHaveTextContent('Conversation not found.')
    expect(screen.getByRole('link', { name: 'Back to Interview practice' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Your answer')).toBeNull()
  })

  it('shows no score, grade, rating, readiness, ideal answer, voice or video control around the turns', async () => {
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': reply(200, [opening, answer1, guidance1]),
    })
    await screen.findByText(/You gave the situation/)

    const own = [screen.getByRole('heading', { level: 1 }), screen.getByLabelText('Your answer').closest('form')]
    for (const part of own) {
      expect(part.textContent).not.toMatch(/\b(score|scores|grade|rating|readiness|ready|ideal|model answer)\b|%/i)
    }
    expect(screen.queryByRole('button', { name: /record|microphone|voice|video|tell me more|rate|helpful/i })).toBeNull()
  })
})

// ===== "Show me a stronger version" (Decision 83(e), (g)(8)) ===================================================================

const rewriteButton = { kind: 'REWRITE', target: 'REWRITE', label: 'Show me a stronger version' }
const guidanceWithRewrite = { ...guidance1, actions: [rewriteButton, ...buttons] }
const REWRITE_HEADING = 'A stronger version of your answer, using only what you said:'
const rewriteReply = {
  messageId: 5,
  sender: 'ASSISTANT',
  content: `${REWRITE_HEADING}\n\nI tutored maths for two years. [Add what the result was]`,
  createdAt: at,
  retrievedFrom: [],
  actions: buttons,
}

describe('a stronger version of an answer (Decision 83(e))', () => {
  it('shows the button the server offered under the latest guidance, first, in the stored words', async () => {
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': reply(200, [opening, answer1, guidanceWithRewrite]),
    })
    await screen.findByText(/You gave the situation/)

    const next = within(thread()).getByRole('list', { name: 'Next steps' })
    expect(within(next).getAllByRole('button').map((b) => b.textContent)).toEqual([
      'Show me a stronger version',
      'Skip this question',
      'End the practice',
    ])
  })

  it('offers none when the server offered none (a short answer)', async () => {
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': reply(200, [opening, answer1, guidance1]),
    })
    await screen.findByText(/You gave the situation/)

    expect(screen.queryByRole('button', { name: 'Show me a stronger version' })).toBeNull()
  })

  it('sends the press as its own request, with no answer in the box and no question used up, and shows the reply under its heading', async () => {
    const user = userEvent.setup()
    const gate = deferred()
    let rewritten = false
    open({
      'GET /api/interviews/7': () => reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': () =>
        reply(200, rewritten ? [opening, answer1, guidanceWithRewrite, { ...answer1, messageId: 4, content: 'Show me a stronger version' }, rewriteReply]
          : [opening, answer1, guidanceWithRewrite]),
      'POST /api/conversations/7/messages': () =>
        gate.promise.then((released) => {
          rewritten = true
          return released
        }),
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    await screen.findByText(/You gave the situation/)

    await user.click(screen.getByRole('button', { name: 'Show me a stronger version' }))

    await waitFor(() => expect(api.count('POST /api/conversations/7/messages')).toBe(1))
    expect(api.bodyOf('POST /api/conversations/7/messages')).toEqual({ question: 'Show me a stronger version', rewrite: true })
    expect(box()).toHaveValue('')
    gate.resolve(reply(200, rewriteReply))
    expect(await screen.findByText(new RegExp(REWRITE_HEADING))).toBeInTheDocument()
    // once per answer: the latest message is the rewrite, which carries no such button, and the guidance's is gone with it
    expect(screen.queryByRole('button', { name: 'Show me a stronger version' })).toBeNull()
    expect(within(thread()).getByRole('list', { name: 'Next steps' })).toBeInTheDocument()
  })

  it('shows only the status step while it is written, never a draft, and then the stored refusal with its closing sentence (Decision 87)', async () => {
    const user = userEvent.setup()
    const feed = eventStream()
    const refusal = {
      ...rewriteReply,
      content:
        "I couldn't write a stronger version using only what you said. The guidance above shows which parts to add next time. " +
        'Whatever you type next is taken as your answer to the question above.',
    }
    let stored = false
    open({
      'GET /api/interviews/7': () => reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': () =>
        reply(200, stored ? [opening, answer1, guidanceWithRewrite, { ...answer1, messageId: 4, content: 'Show me a stronger version' }, refusal]
          : [opening, answer1, guidanceWithRewrite]),
      'POST /api/conversations/7/messages': () => ({ status: 200, stream: feed.stream }),
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    await screen.findByText(/You gave the situation/)

    await user.click(screen.getByRole('button', { name: 'Show me a stronger version' }))
    await waitFor(() => expect(api.count('POST /api/conversations/7/messages')).toBe(1))
    feed.send(frame('status', { step: 'writing' }))

    // the progress sentence for the step stands in for the reply, which is one piece, sent at the end
    expect(await screen.findByText('Writing your answer…')).toBeInTheDocument()
    expect(screen.queryByText(new RegExp(REWRITE_HEADING))).toBeNull()

    stored = true
    feed.send(frame('done', { messageId: 5, content: refusal.content }))
    feed.close()
    expect(await screen.findByText(/Whatever you type next is taken as your answer to the question above\./)).toBeInTheDocument()
    expect(box()).toHaveValue('')
  })

  it("shows the server's reason when it could not be written, and does not put the button's words in the answer box", async () => {
    const user = userEvent.setup()
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 1 })),
      'GET /api/conversations/7/messages': reply(200, [opening, answer1, guidanceWithRewrite]),
      'POST /api/conversations/7/messages': reply(409, { status: 409, detail: 'There is no answer here to write a stronger version of.' }),
    })
    await screen.findByText(/You gave the situation/)

    await user.click(screen.getByRole('button', { name: 'Show me a stronger version' }))

    expect(await screen.findByText('There is no answer here to write a stronger version of.')).toBeInTheDocument()
    expect(box()).toHaveValue('')
  })

  it('keeps the button under the last guidance of a finished session, and nothing else of its choices', async () => {
    open({
      'GET /api/interviews/7': reply(200, view({ answered: 5, finished: true })),
      'GET /api/conversations/7/messages': reply(200, [
        opening,
        answer1,
        { ...guidance1, content: 'You gave the action.\n\nThat was the last question.', actions: [rewriteButton] },
      ]),
    })

    expect(await screen.findByText('That was the last question.')).toBeInTheDocument()
    const next = within(thread()).getByRole('list', { name: 'Next steps' })
    expect(within(next).getAllByRole('button').map((b) => b.textContent)).toEqual(['Show me a stronger version'])
    expect(screen.queryByLabelText('Your answer')).toBeNull()
  })
})
