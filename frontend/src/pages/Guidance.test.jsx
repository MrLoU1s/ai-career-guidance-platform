import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import {
  EMPTY_THREAD,
  NEXT_IN_LINE,
  NOT_ANSWERED,
  HISTORY_TITLE,
  NO_CONVERSATIONS,
  OTHER_CONVERSATION,
  PLACEHOLDER_FIRST,
  PLACEHOLDER_FOLLOW_UP,
  PROGRESS,
  SEND_WHEN_DONE,
  SLOW,
  STARTERS_HEADING,
  STEP_COPY,
  TRY_AGAIN,
  WRITE_FIRST,
} from '../chat/copy.js'
import { NETWORK_MESSAGE } from '../errors.js'
import { deferred, eventStream, frame, reply, stubApi } from '../test/helpers.js'

// The waits are shortened so the tests need not sit through a real minute or a real five seconds.
vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 1200, STATUS_POLL_MS: 100 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-09-29T10:00:00Z'

const ask = { messageId: 1, sender: 'STUDENT', content: 'What goes in a CV?', createdAt: at, retrievedFrom: [] }
const answer = {
  messageId: 2,
  sender: 'ASSISTANT',
  content: 'Start with your contact details.\n\nThen list your experience.',
  createdAt: at,
  retrievedFrom: [
    { documentId: 'cv-content', title: 'What a CV is for' },
    { documentId: 'star-method', title: 'The STAR method' },
  ],
}
const notCovered = {
  messageId: 4,
  sender: 'ASSISTANT',
  content: "The knowledge base doesn't cover that question yet. It covers: preparing a CV, and career planning.",
  createdAt: at,
  retrievedFrom: [],
}
const conversation = (conversationId, title = null) => ({ conversationId, startedAt: at, title })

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
  // Nothing the screen asked for was left unanswered by the test's routes.
  expect(api.unexpected).toEqual([])
})

const box = () => screen.getByLabelText('Your question')
const send = () => screen.getByRole('button', { name: 'Send' })
const thread = () => screen.getByRole('list', { name: 'Messages' })
// The history is a drawer at every width (design-system.md §23): opened from the menu button, it is a dialog over the page.
const openHistory = async () => {
  await userEvent.click(await screen.findByRole('button', { name: 'Open your conversations' }))
  return screen.findByRole('dialog', { name: HISTORY_TITLE })
}

/**
 * A new conversation, asked and answered, with the answer held back until the test releases it. The stub keeps the
 * state a server would: the conversation exists once created, and its messages once the answer has been given, so
 * the tests do not depend on how many times the screen reads them.
 */
function newConversationRoutes(gate, extra = {}) {
  let created = false
  let answered = false
  return {
    'GET /api/conversations': () => reply(200, created ? [conversation(7, answered ? 'What goes in a CV?' : null)] : []),
    'POST /api/conversations': () => {
      created = true
      return reply(201, { conversationId: 7, startedAt: at })
    },
    'GET /api/conversations/7/messages': () => reply(200, answered ? [ask, answer] : []),
    'POST /api/conversations/7/messages': () =>
      gate.promise.then((released) => {
        answered = true
        return released
      }),
    'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    ...extra,
  }
}

describe('the conversation list (Figure 4.11; Decision 53, D2)', () => {
  it("labels each conversation by the server's title, or by its start when it has none, and marks the open one", async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?'), conversation(1)]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    const list = await openHistory()
    const open_ = await within(list).findByRole('link', { name: 'What goes in a CV?' })
    expect(open_).toHaveAttribute('href', '/assistant/2')
    expect(open_).toHaveAttribute('aria-current', 'page')
    const untitled = within(list).getByRole('link', { name: /^\d{1,2} [A-Z][a-z]{2,3} \d{4}/ })
    expect(untitled).toHaveAttribute('href', '/assistant/1')
    expect(untitled).not.toHaveAttribute('aria-current')
  })

  it('says so when there are none, and shows an empty conversation with the first-question wording', async () => {
    open('/assistant', { 'GET /api/conversations': reply(200, []) })
    expect(await screen.findByText(EMPTY_THREAD)).toBeInTheDocument()
    expect(within(await openHistory()).getByText(NO_CONVERSATIONS)).toBeInTheDocument()
    expect(box()).toHaveAttribute('placeholder', PLACEHOLDER_FIRST)
    expect(api.count('GET /api/conversations/answer-status')).toBe(0)
  })

  it('offers "New conversation", the conversation’s More menu (Rename, Delete), Edit under a message the student sent, the sources, Copy and the vote', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    await screen.findByText('Start with your contact details.')
    expect(screen.getByRole('link', { name: 'New conversation' })).toHaveAttribute('href', '/assistant')
    const names = (root) => within(root).getAllByRole('button').map((button) => button.getAttribute('aria-label') ?? button.textContent)
    // the conversation's controls are in the shell's top bar (T-02), outside the conversation's own region
    expect(names(screen.getByRole('banner'))).toEqual(['Open your conversations', 'More for this conversation'])
    const buttons = names(screen.getByRole('region', { name: 'Conversation' }))
    // Decision 112(f) and E3 (Decision 100(i)); the turn of Sprint 8C.3 (design-system.md §8.2): the sources as chips, then the action
    // row's icons (Copy, the vote); no Regenerate under an answer the server does not mark as one that can be written again
    expect(buttons).toEqual([
      'Edit',
      'Source 1: What a CV is for',
      'Source 2: The STAR method',
      'Copy the answer',
      'Helpful',
      'Not helpful',
      'Send',
    ])
  })
})

describe('the thread (FR-03; Figure 4.11)', () => {
  it('shows the question and the answer as paragraphs, with the numbered sources and the credits link', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    expect(await screen.findByText('Start with your contact details.')).toBeInTheDocument()
    expect(screen.getByText('Then list your experience.')).toBeInTheDocument()
    expect(within(thread()).getByText('What goes in a CV?')).toBeInTheDocument()

    const line = within(thread()).getByRole('heading', { name: 'Sources' }).parentElement
    expect(within(line).getAllByRole('button').map((chip) => chip.textContent)).toEqual(['1What a CV is for', '2The STAR method'])
    const credits = within(line).getByRole('link', { name: 'Sources and credits' })
    expect(credits).toHaveAttribute('href', '/sources')
    // The source names are chips that open the sources sheet: only the credits link is a link (Decision 53, D3).
    expect(within(line).getAllByRole('link')).toHaveLength(1)
    expect(box()).toHaveAttribute('placeholder', PLACEHOLDER_FOLLOW_UP)
  })

  it('offers "Helpful" and "Not helpful" under an answer built from documents, sends the vote, and takes it back on a second press (item X3)', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
      'PUT /api/conversations/2/messages/2/feedback': (init) => reply(200, { helpful: JSON.parse(init.body).helpful }),
    })
    await screen.findByText('Start with your contact details.')
    const group = screen.getByRole('group', { name: 'Was this helpful?' })
    expect(within(group).getByRole('button', { name: 'Helpful' })).toHaveAttribute('aria-pressed', 'false')

    await userEvent.click(within(group).getByRole('button', { name: 'Not helpful' }))
    await waitFor(() => expect(within(group).getByRole('button', { name: 'Not helpful' })).toHaveAttribute('aria-pressed', 'true'))
    expect(api.bodyOf('PUT /api/conversations/2/messages/2/feedback')).toEqual({ helpful: false })

    await userEvent.click(within(group).getByRole('button', { name: 'Not helpful' }))
    await waitFor(() => expect(within(group).getByRole('button', { name: 'Not helpful' })).toHaveAttribute('aria-pressed', 'false'))
    expect(api.bodyOf('PUT /api/conversations/2/messages/2/feedback', 1)).toEqual({ helpful: null })

    await userEvent.click(within(group).getByRole('button', { name: 'Helpful' }))
    await waitFor(() => expect(within(group).getByRole('button', { name: 'Helpful' })).toHaveAttribute('aria-pressed', 'true'))
    expect(api.bodyOf('PUT /api/conversations/2/messages/2/feedback', 2)).toEqual({ helpful: true })
  })

  it('shows an earlier vote when the conversation is opened again, and says so when a vote could not be saved', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, { ...answer, helpful: false }]),
      'PUT /api/conversations/2/messages/2/feedback': reply(503, { status: 503, detail: 'Try again.' }),
    })
    await screen.findByText('Start with your contact details.')
    expect(screen.getByRole('button', { name: 'Not helpful' })).toHaveAttribute('aria-pressed', 'true')

    await userEvent.click(screen.getByRole('button', { name: 'Helpful' }))

    expect(await screen.findByText('Your answer could not be saved. Please try again.')).toBeInTheDocument()
    // the vote on screen is the one that was saved
    expect(screen.getByRole('button', { name: 'Not helpful' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('button', { name: 'Helpful' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('shows no vote under a not-covered reply or a student message', async () => {
    open('/assistant/3', {
      'GET /api/conversations': reply(200, [conversation(3, 'What is the capital of France?')]),
      'GET /api/conversations/3/messages': reply(200, [{ ...ask, content: 'What is the capital of France?' }, notCovered]),
    })
    await screen.findByText(notCovered.content)
    expect(screen.queryByRole('group', { name: 'Was this helpful?' })).not.toBeInTheDocument()
  })

  it('shows the not-covered reply as a normal reply, with no sources and no credits link', async () => {
    open('/assistant/3', {
      'GET /api/conversations': reply(200, [conversation(3, 'What is the capital of France?')]),
      'GET /api/conversations/3/messages': reply(200, [
        { ...ask, content: 'What is the capital of France?' },
        notCovered,
      ]),
    })
    expect(await screen.findByText(notCovered.content)).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Sources' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Sources and credits' })).not.toBeInTheDocument()
  })

  it('renders an answer as untrusted plain text: no HTML, no markdown, no link made from it', async () => {
    const hostile = '<b>bold</b> <img src=x onerror="alert(1)"> [click](https://evil.example/) https://evil.example/plain'
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': reply(200, [ask, { ...answer, content: hostile, retrievedFrom: [] }]),
    })
    const paragraph = await screen.findByText(hostile)
    expect(paragraph.querySelector('b, img, a')).toBeNull()
    expect(thread().querySelectorAll('a, img, script')).toHaveLength(0)
  })

  // Decision 111(b): lists, bold and headings are read from the text by the application's own code and drawn as plain elements; HTML,
  // markdown links and addresses written by the model stay text, inside a list item or a heading as anywhere else
  it('draws lists, bold and headings from the text as plain elements, and still builds nothing from markup or a written link', async () => {
    const formatted =
      '## What to include\n\n- **Contact details** at the top <b>x</b>\n- A link [click](https://evil.example/) <img src=x onerror="alert(1)">\n\n1. Education\n2. Experience'
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': reply(200, [ask, { ...answer, content: formatted, retrievedFrom: [] }]),
    })
    expect(await screen.findByRole('heading', { name: 'What to include' })).toBeInTheDocument()
    const lists = within(thread()).getAllByRole('list').filter((list) => list.tagName === 'UL' || list.tagName === 'OL')
    const bullets = lists.find((list) => list.tagName === 'UL' && list.textContent.includes('Contact details'))
    expect(within(bullets).getAllByRole('listitem')).toHaveLength(2)
    expect(within(bullets).getByText('Contact details').tagName).toBe('STRONG')
    expect(within(bullets).getByText(/at the top <b>x<\/b>/)).toBeInTheDocument()
    const numbered = lists.find((list) => list.tagName === 'OL')
    expect(within(numbered).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Education', 'Experience'])
    expect(thread().querySelectorAll('a, img, script, b')).toHaveLength(0)
  })

  it('says when the conversation does not exist, in place of the thread, with the list still usable', async () => {
    open('/assistant/99', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/99/messages': reply(404, { status: 404, detail: 'Conversation not found.' }),
    })
    expect(await screen.findByRole('alert')).toHaveTextContent('Conversation not found.')
    expect(screen.queryByLabelText('Your question')).not.toBeInTheDocument()
    expect(await within(await openHistory()).findByRole('link', { name: 'What goes in a CV?' })).toBeInTheDocument()
  })

  it('allows 2000 characters in a question and no more', async () => {
    open('/assistant', { 'GET /api/conversations': reply(200, []) })
    await screen.findByText(EMPTY_THREAD)
    expect(box()).toHaveAttribute('maxlength', '2000')
  })
})

describe('asking (NFR-10, NFR-11; Decision 35(e); Decision 53, D4)', () => {
  it('creates the conversation, disables sending while the answer comes, then shows the answer with its sources', async () => {
    const gate = deferred()
    open('/assistant', newConversationRoutes(gate))
    await screen.findByText(EMPTY_THREAD)

    await userEvent.type(box(), 'What goes in a CV?{Enter}')

    // In flight: the question is shown as pending, one honest sentence, and nothing can be sent; Stop stands where Send was (E3).
    expect(await screen.findByText(PROGRESS)).toBeInTheDocument()
    expect(within(thread()).getByText('What goes in a CV?')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Send' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Stop' })).toBeEnabled()
    // typing is never blocked, only sending (T-07): the box stays open, and words typed meanwhile wait for the answer to finish
    expect(box()).toBeEnabled()
    expect(box()).toHaveValue('')
    await userEvent.type(box(), 'And a follow-up{Enter}')
    expect(box()).toHaveValue('And a follow-up')
    expect(screen.getByText(SEND_WHEN_DONE)).toBeInTheDocument()
    expect(api.count('POST /api/conversations/7/messages')).toBe(1)
    await userEvent.clear(box())
    expect(within(thread()).getByRole('status')).not.toHaveTextContent(/\d\s*%/)

    gate.resolve(reply(200, answer))
    expect(await screen.findByText('Start with your contact details.')).toBeInTheDocument()
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()
    expect(within(thread()).getByRole('heading', { name: 'Sources' })).toBeInTheDocument()
    expect(box()).toBeEnabled()
    expect(screen.queryByText(SEND_WHEN_DONE)).not.toBeInTheDocument()
    expect(send()).toBeEnabled() // nothing typed yet: Send stays enabled and says what it needs when pressed (T-03)

    // In the order the student's action caused them, and with the question as typed.
    expect(api.calls.indexOf('POST /api/conversations')).toBeLessThan(api.calls.indexOf('POST /api/conversations/7/messages'))
    expect(api.bodyOf('POST /api/conversations/7/messages')).toEqual({ question: 'What goes in a CV?' })
    // The list learns the new conversation's title from the server.
    expect(await within(await openHistory()).findByRole('link', { name: 'What goes in a CV?' })).toHaveAttribute('aria-current', 'page')
  })

  it('sends with the button too, but not an empty or blank question', async () => {
    const gate = deferred()
    open('/assistant', newConversationRoutes(gate))
    await screen.findByText(EMPTY_THREAD)
    // an empty or blank box: Send says what is missing beside the field, marks it, keeps focus there and sends nothing (T-03, T-07)
    expect(send()).toBeEnabled()
    await userEvent.click(send())
    expect(screen.getByText(WRITE_FIRST)).toBeInTheDocument()
    expect(box()).toHaveFocus()
    expect(box()).toHaveAttribute('aria-invalid', 'true')
    expect(box()).toHaveAccessibleDescription(WRITE_FIRST)
    await userEvent.type(box(), '   ')
    await userEvent.click(send())
    expect(screen.getByText(WRITE_FIRST)).toBeInTheDocument()
    expect(api.count('POST /api/conversations')).toBe(0)
    await userEvent.clear(box())
    // the words go as soon as there is something to send
    await userEvent.type(box(), 'A real question')
    expect(screen.queryByText(WRITE_FIRST)).not.toBeInTheDocument()
    expect(box()).not.toHaveAttribute('aria-invalid')
    await userEvent.click(send())
    await screen.findByText(PROGRESS)
    gate.resolve(reply(200, answer))
    await screen.findByText('Start with your contact details.')
    expect(api.bodyOf('POST /api/conversations/7/messages')).toEqual({ question: 'A real question' })
  })

  it('starts a new line on Shift+Enter without sending', async () => {
    open('/assistant', { 'GET /api/conversations': reply(200, []) })
    await screen.findByText(EMPTY_THREAD)
    await userEvent.type(box(), 'first line{Shift>}{Enter}{/Shift}second line')
    expect(box()).toHaveValue('first line\nsecond line')
    expect(api.count('POST /api/conversations')).toBe(0)
  })

  it('says what the assistant is doing and never polls or admits slowness by a timer (Decision 92, plan M-22)', async () => {
    const gate = deferred()
    open('/assistant', newConversationRoutes(gate))
    await screen.findByText(EMPTY_THREAD)
    await userEvent.type(box(), 'A question{Enter}')
    expect(await screen.findByText(PROGRESS)).toBeInTheDocument()
    await new Promise((resolve) => setTimeout(resolve, 1500))
    expect(screen.queryByText(SLOW)).not.toBeInTheDocument()
    expect(screen.getByText(PROGRESS)).toBeInTheDocument()
    expect(api.count('GET /api/conversations/answer-status')).toBe(0)
    gate.resolve(reply(200, answer))
    await screen.findByText('Start with your contact details.')
  })
})

// T-07 and T-06 (design-system.md §14, §18): the composer is pinned over the foot of the page, so the thread's end is judged against its
// top edge and brought into view clear of it; where the student is reading, the page keeps its place. jsdom has no layout, so the
// numbers are given.
describe('the composer pinned over the foot of the page (T-07)', () => {
  const bar = () => document.querySelector('.sticky[class*="shell-bottom"]')
  const sentinel = () => thread().nextElementSibling

  it('shows "Jump to latest" when the end of the thread is hidden behind the bar, though it is above the window’s edge, and hides it again', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    await screen.findByText('Start with your contact details.')
    expect(screen.queryByRole('button', { name: 'Jump to latest' })).not.toBeInTheDocument()

    // the window is 768 px high; the bar's top is at 700; the thread ends at 820: 52 px below the window's edge, 120 px below the bar's
    const rect = (top, bottom) => ({ top, bottom, left: 0, right: 0, width: 0, height: bottom - top, x: 0, y: top, toJSON: () => ({}) })
    bar().getBoundingClientRect = () => rect(700, 768)
    sentinel().getBoundingClientRect = () => rect(820, 820)
    fireEvent.scroll(window)
    const jump = await screen.findByRole('button', { name: 'Jump to latest' })
    expect(jump.closest('.sticky')).toBe(bar())

    sentinel().getBoundingClientRect = () => rect(760, 760)
    fireEvent.scroll(window)
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Jump to latest' })).not.toBeInTheDocument())
  })

  it('brings the end of the thread into view clear of the bar, by the bar’s height', async () => {
    const margins = []
    const scrollIntoView = vi.fn(function scrolled() {
      margins.push(this.style.scrollMarginBottom)
    })
    Object.defineProperty(Element.prototype, 'scrollIntoView', { configurable: true, value: scrollIntoView })
    Object.defineProperty(HTMLElement.prototype, 'offsetHeight', {
      configurable: true,
      get() {
        return this.classList.contains('sticky') && this.className.includes('shell-bottom') ? 128 : 0
      },
    })
    try {
      open('/assistant/2', {
        'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
        'GET /api/conversations/2/messages': reply(200, [ask, answer]),
        'POST /api/conversations/2/messages': () => new Promise(() => {}),
      })
      await screen.findByText('Start with your contact details.')
      margins.length = 0
      await userEvent.type(box(), 'And pay?{Enter}')
      await screen.findByText(PROGRESS)
      expect(margins).toContain('128px')
    } finally {
      delete Element.prototype.scrollIntoView
      delete HTMLElement.prototype.offsetHeight
    }
  })
})

describe('an answer that cannot be produced (FR-03 exceptions; NFR-11)', () => {
  it.each([
    ['a question already being answered', 429, 'You already have a question being answered. Wait for its answer, then ask again.'],
    ['a full queue', 503, 'The careers assistant is busy. Please try again in a moment.'],
    ['no answer can be produced', 503, 'An answer could not be produced right now. Please try again.'],
    ['a server fault', 500, 'Something went wrong. Please try again.'],
  ])('shows the server\'s own words for %s under the question kept in the thread, with Try again, and stores nothing', async (_case, status, detail) => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
      'POST /api/conversations/2/messages': reply(status, { status, detail }),
    })
    await screen.findByText('Start with your contact details.')
    await userEvent.type(box(), 'Another question{Enter}')

    // one error, in the thread, under the question it belongs to (T-08): not also above the box
    expect(await screen.findAllByRole('alert')).toHaveLength(1)
    expect(screen.getByRole('alert')).toHaveTextContent(detail)
    expect(within(thread()).getByText('Another question')).toBeInTheDocument()
    expect(within(thread()).getByRole('button', { name: TRY_AGAIN })).toBeEnabled()
    expect(box()).toHaveValue('')
    expect(box()).toBeEnabled()
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()
    expect(api.count('POST /api/conversations/2/messages')).toBe(1) // never re-sent by itself
  })

  it('asks the same question again on Try again, and the second try can succeed', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': [reply(200, [ask, answer]), reply(200, [ask, answer]), reply(200, [ask, answer, { ...ask, messageId: 5, content: 'Try again' }, { ...answer, messageId: 6, content: 'Second time lucky.', retrievedFrom: [] }])],
      'POST /api/conversations/2/messages': [
        reply(503, { status: 503, detail: 'An answer could not be produced right now. Please try again.' }),
        reply(200, { ...answer, messageId: 6, content: 'Second time lucky.', retrievedFrom: [] }),
      ],
    })
    await screen.findByText('Start with your contact details.')
    await userEvent.type(box(), 'Try again{Enter}')
    await screen.findByRole('alert')
    await userEvent.click(within(thread()).getByRole('button', { name: TRY_AGAIN }))
    expect(await screen.findByText('Second time lucky.')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(api.bodyOf('POST /api/conversations/2/messages', 1)).toEqual({ question: 'Try again' })
  })

  it('reads the thread again after a lost connection and shows the answer if it was stored after all', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': [
        reply(200, [ask, answer]),
        reply(200, [ask, answer, { ...ask, messageId: 5, content: 'Slow one' }, { ...answer, messageId: 6, content: 'It did arrive.', retrievedFrom: [] }]),
      ],
      'POST /api/conversations/2/messages': () => Promise.reject(new TypeError('Failed to fetch')),
    })
    await screen.findByText('Start with your contact details.')
    await userEvent.type(box(), 'Slow one{Enter}')
    expect(await screen.findByText('It did arrive.')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each([
    ['a lost connection', () => Promise.reject(new TypeError('Failed to fetch')), NETWORK_MESSAGE],
    ['a request that timed out', () => Promise.reject(Object.assign(new Error('aborted'), { name: 'AbortError' })), NOT_ANSWERED],
  ])('says so plainly after %s when nothing was stored, under the question kept in the thread', async (_case, failing, message) => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
      'POST /api/conversations/2/messages': failing,
    })
    await screen.findByText('Start with your contact details.')
    await userEvent.type(box(), 'Lost one{Enter}')
    expect(await screen.findByRole('alert')).toHaveTextContent(message)
    expect(within(thread()).getByText('Lost one')).toBeInTheDocument()
    expect(within(thread()).getByRole('button', { name: TRY_AGAIN })).toBeInTheDocument()
    expect(box()).toHaveValue('')
  })

  it('returns to sign-in, with no failure message, if the session ended while the answer was coming', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
      'POST /api/conversations/2/messages': reply(401, { status: 401, detail: 'A valid sign-in is required.' }),
    })
    await screen.findByText('Start with your contact details.')
    await userEvent.type(box(), 'Another{Enter}')
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Your session has ended. Sign in again.')
    expect(screen.queryByText('Another')).not.toBeInTheDocument()
  })
})

describe('leaving and coming back while an answer is on its way', () => {
  it('keeps the question in flight across screens, and shows it again on return', async () => {
    const gate = deferred()
    open('/assistant', newConversationRoutes(gate, {
      'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }),
    }))
    await screen.findByText(EMPTY_THREAD)
    await userEvent.type(box(), 'What goes in a CV?{Enter}')
    await screen.findByText(PROGRESS)

    // Away to the Profile screen and back to a new conversation: the other question is still being answered.
    const tabs = within(screen.getByRole('navigation', { name: 'Main' }))
    await userEvent.click(tabs.getAllByRole('link', { name: 'You' })[0])
    await screen.findByRole('heading', { level: 1, name: 'You' })
    await userEvent.click(tabs.getByRole('link', { name: 'Assistant' }))
    expect(await screen.findByText(OTHER_CONVERSATION)).toBeInTheDocument()
    // typing waits for nothing; sending waits for the other conversation's answer
    expect(box()).toBeEnabled()
    expect(send()).toBeDisabled()
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()

    // Back to the conversation itself: the progress is there again, and the answer arrives. The Profile screen also loads the
    // memory panel (item M3), so the shortened 400 ms "slow" mark may pass while away; either wording is the progress.
    await userEvent.click(await within(await openHistory()).findByRole('link', { name: /^\d{1,2} [A-Z][a-z]{2,3} \d{4}|What goes in a CV\?/ }))
    expect(await screen.findByText((text) => text === PROGRESS || text === SLOW)).toBeInTheDocument()
    gate.resolve(reply(200, answer))
    expect(await screen.findByText('Start with your contact details.')).toBeInTheDocument()
    expect(box()).toBeEnabled()
  })
})

describe('the answer as it is written (item B4)', () => {
  it('shows each step the server reports, then the answer growing, then replaces it with the stored message', async () => {
    const sse = eventStream()
    let answered = false
    open('/assistant', {
      'GET /api/conversations': () => reply(200, answered ? [conversation(7, 'What goes in a CV?')] : []),
      'POST /api/conversations': () => reply(201, { conversationId: 7, startedAt: at }),
      'GET /api/conversations/7/messages': () => reply(200, answered ? [ask, answer] : []),
      'POST /api/conversations/7/messages': () => ({ status: 200, stream: sse.stream }),
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    const user = userEvent.setup()
    await user.type(await screen.findByLabelText('Your question'), 'What goes in a CV?')
    await user.click(send())

    expect(await screen.findByText(PROGRESS)).toBeInTheDocument()

    sse.send(frame('status', { step: 'understanding' }))
    expect(await screen.findByText(STEP_COPY.understanding)).toBeInTheDocument()
    sse.send(frame('status', { step: 'searching' }))
    expect(await screen.findByText(STEP_COPY.searching)).toBeInTheDocument()
    sse.send(frame('status', { step: 'queued' }))
    expect(await screen.findByText(NEXT_IN_LINE)).toBeInTheDocument()
    sse.send(frame('status', { step: 'writing' }))
    expect(await screen.findByText(STEP_COPY.writing)).toBeInTheDocument()

    sse.send(frame('delta', { text: 'Start with ' }))
    sse.send(frame('delta', { text: 'your contact' }))
    // the answer so far is in the thread, as plain text, and the progress box has given way to it
    expect(await within(thread()).findByText('Start with your contact')).toBeInTheDocument()
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()
    expect(box()).toBeEnabled()
    expect(screen.getByRole('button', { name: 'Stop' })).toBeEnabled()

    answered = true
    sse.send(frame('delta', { text: ' details.' }))
    sse.send(frame('done', answer))
    sse.close()

    // the stored message replaces what was streamed: its paragraphs and its sources, and not the partial text
    expect(await within(thread()).findByText('Then list your experience.')).toBeInTheDocument()
    expect(within(thread()).getByRole('button', { name: 'Source 1: What a CV is for' })).toBeInTheDocument()
    expect(within(thread()).getByRole('button', { name: 'Source 2: The STAR method' })).toBeInTheDocument()
    expect(within(thread()).queryByText('Start with your contact details.')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Send' })).toBeInTheDocument())
    expect(screen.queryByText(/^Start with your contact$/)).not.toBeInTheDocument()
  })

  // T-06 (design-system.md §8.4): when the answer is done, the stored conversation is read again; until it arrives the finished words
  // stay where they are, so the thread never empties for a moment and the page under the student never collapses
  it('keeps the finished words drawn until the stored conversation has been read again, then shows the stored message', async () => {
    const sse = eventStream()
    const reread = deferred()
    let answered = false
    open('/assistant', {
      'GET /api/conversations': () => reply(200, answered ? [conversation(7, 'What goes in a CV?')] : []),
      'POST /api/conversations': () => reply(201, { conversationId: 7, startedAt: at }),
      'GET /api/conversations/7/messages': () => (answered ? reread.promise : reply(200, [])),
      'POST /api/conversations/7/messages': () => ({ status: 200, stream: sse.stream }),
    })
    const user = userEvent.setup()
    await user.type(await screen.findByLabelText('Your question'), 'What goes in a CV?')
    await user.click(send())
    sse.send(frame('delta', { text: 'Start with your contact details.' }))
    expect(await within(thread()).findByText('Start with your contact details.')).toBeInTheDocument()

    answered = true
    sse.send(frame('done', answer))
    sse.close()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Send' })).toBeInTheDocument())
    // the stream is over and the read is still on its way: the question and the words have not left the thread
    expect(within(thread()).getByText('What goes in a CV?')).toBeInTheDocument()
    expect(within(thread()).getByText('Start with your contact details.')).toBeInTheDocument()

    reread.resolve(reply(200, [ask, answer]))
    expect(await within(thread()).findByText('Then list your experience.')).toBeInTheDocument()
    expect(within(thread()).getAllByText('What goes in a CV?')).toHaveLength(1)
  })

  it('reads the stored answer when the stream goes silent, with no reload and no apology (ledger V-31)', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      const sse = eventStream()
      let answered = false
      open('/assistant', {
        'GET /api/conversations': () => reply(200, answered ? [conversation(7, 'What goes in a CV?')] : []),
        'POST /api/conversations': () => reply(201, { conversationId: 7, startedAt: at }),
        'GET /api/conversations/7/messages': () => reply(200, answered ? [ask, answer] : []),
        'POST /api/conversations/7/messages': () => ({ status: 200, stream: sse.stream }),
      })
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
      await user.type(await screen.findByLabelText('Your question'), 'What goes in a CV?')
      await user.click(send())
      sse.send(frame('status', { step: 'writing' }))
      expect(await screen.findByText(STEP_COPY.writing)).toBeInTheDocument()

      // the edge stops passing anything on; the server stores the answer meanwhile
      answered = true
      await vi.advanceTimersByTimeAsync(20_000)
      expect(await within(thread()).findByText('Then list your experience.')).toBeInTheDocument()
      expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    } finally {
      vi.useRealTimers()
    }
  })

  it("keeps the question in the thread, with the server's words and Try again, when the model fails after the answer began", async () => {
    const sse = eventStream()
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
      'POST /api/conversations/2/messages': () => ({ status: 200, stream: sse.stream }),
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    const user = userEvent.setup()
    await screen.findByText('Start with your contact details.')
    await user.type(box(), 'Try this')
    await user.click(send())
    sse.send(frame('status', { step: 'writing' }))
    sse.send(frame('delta', { text: 'Half an ans' }))
    expect(await screen.findByText('Half an ans')).toBeInTheDocument()

    sse.send(frame('error', { status: 503, message: 'An answer could not be produced right now. Please try again.' }))
    sse.close()

    expect(await screen.findByText('An answer could not be produced right now. Please try again.')).toBeInTheDocument()
    expect(within(thread()).getByText('Try this')).toBeInTheDocument()
    expect(within(thread()).getByRole('button', { name: TRY_AGAIN })).toBeInTheDocument()
    expect(screen.queryByText('Half an ans')).not.toBeInTheDocument()
  })
})

describe('the next steps under the latest answer (item A2)', () => {
  const steps = [
    { kind: 'OPEN', target: 'CV_REVIEW', label: 'Review my CV for Actuary', careerId: 'C014' },
    { kind: 'OPEN', target: 'RECOMMENDATIONS', label: 'See my recommendations' },
    { kind: 'OPEN', target: 'SOMEWHERE_ELSE', label: 'A place this version does not know' },
  ]

  it('shows the server\'s buttons under the latest answer only, to modules of the application only', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [
        { ...ask, messageId: 1 },
        { ...answer, messageId: 2, actions: [{ kind: 'OPEN', target: 'PROFILE', label: 'Older button' }] },
        { ...ask, messageId: 3, content: 'And what about an actuary?' },
        { ...answer, messageId: 4, content: 'An actuary works with risk.', retrievedFrom: [], actions: steps },
      ]),
    })

    const nextSteps = await screen.findByRole('list', { name: 'Next steps' })
    const links = within(nextSteps).getAllByRole('link')

    expect(links.map((link) => link.textContent)).toEqual(['Review my CV for Actuary', 'See my recommendations'])
    expect(links[0]).toHaveAttribute('href', '/cv')
    expect(links[1]).toHaveAttribute('href', '/careers')
    expect(screen.queryByText('Older button')).not.toBeInTheDocument()
    expect(screen.queryByText('A place this version does not know')).not.toBeInTheDocument()
    expect(screen.getAllByRole('list', { name: 'Next steps' })).toHaveLength(1)
  })

  it('shows none under an answer that has none', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    await screen.findByText('Start with your contact details.')

    expect(screen.queryByRole('list', { name: 'Next steps' })).not.toBeInTheDocument()
  })
})

describe('the starter questions of an empty conversation (item P3)', () => {
  const starters = ['What does an Actuary do?', 'How do I show Python on my CV?', 'What skills does a Nurse need?']

  it('offers them, and picking one only fills the box: nothing is sent', async () => {
    open('/assistant', {
      'GET /api/conversations': reply(200, []),
      'GET /api/conversations/starters': reply(200, { questions: starters }),
    })
    const user = userEvent.setup()
    const list = await screen.findByRole('list', { name: STARTERS_HEADING })
    expect(within(list).getAllByRole('button').map((button) => button.textContent)).toEqual(starters)

    await user.click(within(list).getByRole('button', { name: 'How do I show Python on my CV?' }))

    expect(box()).toHaveValue('How do I show Python on my CV?')
    expect(api.count('POST /api/conversations')).toBe(0)
  })

  it('offers none in a conversation that already has messages, and none when they cannot be fetched', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    await screen.findByText('Start with your contact details.')
    expect(screen.queryByRole('list', { name: STARTERS_HEADING })).not.toBeInTheDocument()
    expect(api.count('GET /api/conversations/starters')).toBe(0)
  })

  // v2 plan 6.9, item 3.2: what the memory job suggested after the last conversation waits for the student's press
  it('shows the greeting and the keep card, and keeps or deletes a suggestion only on a press', async () => {
    open('/assistant', {
      'GET /api/conversations': reply(200, []),
      'GET /api/conversations/starters': reply(200, {
        questions: starters,
        welcome: 'Last time we looked at actuaries. Have you started the course?',
        pending: [
          { id: 7, kind: 'GOAL', content: 'Wants to become an actuary', proposal: 'ADD', replacing: null },
          { id: 8, kind: 'CONCERN', content: 'Worried about maths', proposal: 'ADD', replacing: null },
        ],
      }),
      'POST /api/memory/7/keep': reply(204),
      'DELETE /api/memory/8': reply(204),
    })
    const user = userEvent.setup()

    expect(await screen.findByText('Last time we looked at actuaries. Have you started the course?')).toBeInTheDocument()
    const card = screen.getByRole('region', { name: 'I noted 2 things from our last conversation. Keep them?' })
    expect(api.count('POST /api/memory/7/keep')).toBe(0)
    await user.click(within(card).getByRole('button', { name: 'Keep: Wants to become an actuary' }))
    await user.click(within(card).getByRole('button', { name: 'No: Worried about maths' }))

    expect(api.count('POST /api/memory/7/keep')).toBe(1)
    expect(api.count('DELETE /api/memory/8')).toBe(1)
    expect(within(card).getByText('Kept.')).toBeInTheDocument()
    expect(within(card).getByText('Not kept.')).toBeInTheDocument()
  })

  it('shows the empty-conversation wording alone when the starters fail', async () => {
    open('/assistant', {
      'GET /api/conversations': reply(200, []),
      'GET /api/conversations/starters': reply(500, { detail: 'Something went wrong. Please try again.' }),
    })
    expect(await screen.findByText(EMPTY_THREAD)).toBeInTheDocument()
    await waitFor(() => expect(api.count('GET /api/conversations/starters')).toBe(1))
    expect(screen.queryByRole('list', { name: STARTERS_HEADING })).not.toBeInTheDocument()
  })
})

describe('the passage markers in an answer (item T1; Decision 66(f))', () => {
  const cited = {
    ...answer,
    content: 'Start with your contact details [1]. Then the STAR method [2][1]. Made up [9].\n\nTwo from one document [4][6].',
    retrievedFrom: [
      { documentId: 'cv-content', title: 'What a CV is for' },
      { documentId: 'star-method', title: 'The STAR method' },
    ],
    // the platform checked 1, 2, 4 and 6; 4 and 6 are two passages of the first document
    citations: [
      { number: 1, source: 1 },
      { number: 2, source: 2 },
      { number: 4, source: 1 },
      { number: 6, source: 1 },
    ],
  }

  function openCited(message = cited) {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, message]),
    })
  }

  const markersIn = (paragraph) =>
    within(paragraph)
      .getAllByRole('button')
      .map((chip) => chip.textContent)

  it('shows each checked marker as the position of its document among the numbered sources, as a chip that opens it', async () => {
    openCited()
    await screen.findByRole('heading', { name: 'Sources' })

    const paragraph = within(thread()).getByText(/^Start with your contact/)
    // [2][1] shows both; the unchecked [9] stays as the text has it
    expect(markersIn(paragraph)).toEqual(['1', '2', '1'])
    expect(paragraph).toHaveTextContent('Start with your contact details1. Then the STAR method21. Made up [9].')
    expect(within(paragraph).getAllByRole('button', { name: 'Source 1: What a CV is for' })).toHaveLength(2)
    expect(within(paragraph).getByRole('button', { name: 'Source 2: The STAR method' })).toHaveTextContent('2')
    // the two passages of one document ([4][6]) show one number
    expect(within(thread()).getByText(/^Two from one/)).toHaveTextContent('Two from one document1.')
    // the sources row's chips open the sheet; the only link in it is the credits
    const line = within(thread()).getByRole('heading', { name: 'Sources' }).parentElement
    expect(within(line).getAllByRole('link')).toHaveLength(1)
  })

  it('opens the sources sheet at the entry a marker points at, with the keyboard there, and gives it back on Escape (K-05)', async () => {
    openCited()
    const user = userEvent.setup()
    await screen.findByRole('heading', { name: 'Sources' })
    const marker = within(within(thread()).getByText(/^Start with your contact/)).getByRole('button', { name: 'Source 2: The STAR method' })

    await user.click(marker)

    const sheet = screen.getByRole('dialog', { name: 'Sources for this answer' })
    expect(document.activeElement).toHaveAttribute('id', 'message-2-source-2')
    expect(document.activeElement).toHaveTextContent('The STAR method')
    expect(within(sheet).getByRole('link', { name: 'Sources and credits' })).toHaveAttribute('href', '/sources')
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(document.activeElement).toBe(marker)
  })

  it('leaves the text alone for an answer stored before markers, and builds no link from markup in the text', async () => {
    openCited({ ...cited, content: 'An old answer [1]. <a href="https://evil.example/">x</a> [click](https://evil.example/)', citations: undefined })
    await screen.findByRole('heading', { name: 'Sources' })

    expect(within(thread()).getByText(/An old answer \[1\]/)).toBeInTheDocument()
    expect(thread().querySelectorAll('a[href*="evil"], a[href^="#"]')).toHaveLength(0)
    expect(thread().querySelector('p img, p script')).toBeNull()
  })

  it('hides the raw markers while the answer is being written, and shows them as chips when the stored message arrives', async () => {
    const sse = eventStream()
    let answered = false
    open('/assistant', {
      'GET /api/conversations': () => reply(200, answered ? [conversation(7, 'What goes in a CV?')] : []),
      'POST /api/conversations': () => reply(201, { conversationId: 7, startedAt: at }),
      'GET /api/conversations/7/messages': () => reply(200, answered ? [ask, { ...cited, messageId: 2 }] : []),
      'POST /api/conversations/7/messages': () => ({ status: 200, stream: sse.stream }),
      'GET /api/conversations/answer-status': reply(200, { state: 'ANSWERING' }),
    })
    const user = userEvent.setup()
    await user.type(await screen.findByLabelText('Your question'), 'What goes in a CV?')
    await user.click(send())
    sse.send(frame('status', { step: 'writing' }))

    sse.send(frame('delta', { text: 'Start with your contact details [1' }))
    expect(await within(thread()).findByText(/^Start with your contact details/)).toBeInTheDocument()
    expect(within(thread()).queryByText(/\[/)).not.toBeInTheDocument()
    sse.send(frame('delta', { text: '] and then [2]' }))
    sse.send(frame('delta', { text: '.' }))
    expect(await within(thread()).findByText('Start with your contact details and then.')).toBeInTheDocument()
    expect(within(thread()).queryByText(/\[/)).not.toBeInTheDocument()

    answered = true
    sse.send(frame('done', { ...cited, messageId: 2 }))
    sse.close()
    // two in the first paragraph, one in the second, and the sources row's own chip
    expect(await within(thread()).findAllByRole('button', { name: 'Source 1: What a CV is for' })).toHaveLength(4)
  })
})

describe('follow-up questions and web sources (Decision 92)', () => {
  const followUps = [
    { kind: 'SAY', target: 'SAY', label: 'How long should my CV be?' },
    { kind: 'SAY', target: 'SAY', label: 'What goes at the top?' },
  ]
  const webAnswer = {
    messageId: 2,
    sender: 'ASSISTANT',
    content: 'From the web\nKUCCPS publishes the weights each year [W1]. This is not from the platform\'s checked knowledge base.',
    createdAt: at,
    retrievedFrom: [],
    citations: [],
    webSources: [
      { number: 1, site: 'KUCCPS', title: 'Cluster weights', url: 'https://www.kuccps.net/weights', readOn: '27 October 2026' },
    ],
    rateable: true,
  }

  it('offers the follow-up questions as buttons under the latest answer, and a press sends its words', async () => {
    const gate = deferred()
    const pages = { ...answer, messageId: 4, content: 'One or two pages.' }
    let answered = false
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': () => reply(200, answered
        ? [ask, { ...answer, actions: followUps }, { ...ask, messageId: 3, content: 'How long should my CV be?' }, pages]
        : [ask, { ...answer, actions: followUps }]),
      'POST /api/conversations/2/messages': () => gate.promise.then((response) => {
        answered = true
        return response
      }),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'How long should my CV be?' }))

    expect(api.bodyOf('POST /api/conversations/2/messages')).toEqual({ question: 'How long should my CV be?' })
    gate.resolve(reply(200, pages))
    expect(await screen.findByText('One or two pages.')).toBeInTheDocument()
  })

  it('shows no "Tell me more" under an older answer that stored one, since the button is gone', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, { ...answer, actions: [{ kind: 'MORE', target: 'MORE', label: 'Tell me more' }] }]),
    })
    await screen.findByText('Start with your contact details.')

    expect(screen.queryByRole('button', { name: 'Tell me more' })).not.toBeInTheDocument()
  })

  it('draws the web band where the server put "From the web", and lists each web page with its site, its link and the day it was read', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2, 'What goes in a CV?')]),
      'GET /api/conversations/2/messages': reply(200, [ask, webAnswer]),
    })
    const user = userEvent.setup()

    // the band, once, in place of the server's line (design-system.md §8.2, item 1)
    expect(await screen.findByText('From the web')).toBeInTheDocument()
    expect(within(thread()).getByText('Not from the platform’s checked sources')).toBeInTheDocument()
    expect(within(thread()).getAllByText(/From the web/)).toHaveLength(1)
    // the marker and the sources row's chip both open the sheet at the page
    const chips = within(thread()).getAllByRole('button', { name: 'Web source W1: KUCCPS' })
    expect(chips.map((chip) => chip.textContent)).toEqual(['W1', 'W1KUCCPS'])
    await user.click(chips[0])
    const page = within(screen.getByRole('dialog', { name: 'Sources for this answer' })).getByRole('link', { name: 'Cluster weights' })

    expect(page).toHaveAttribute('href', 'https://www.kuccps.net/weights')
    expect(page).toHaveAttribute('target', '_blank')
    expect(page).toHaveAttribute('rel', 'noopener noreferrer nofollow')
    expect(screen.getByText(/Read on 27 October 2026/)).toBeInTheDocument()
    expect(document.activeElement).toHaveAttribute('id', 'message-2-web-1')
    await user.keyboard('{Escape}')
    // only web pages were cited: the sources row holds the web chip and no document
    const line = within(thread()).getByRole('heading', { name: 'Sources' }).parentElement
    expect(within(line).getAllByRole('button').map((chip) => chip.getAttribute('aria-label'))).toEqual(['Web source W1: KUCCPS'])
    expect(screen.getByRole('group', { name: 'Was this helpful?' })).toBeInTheDocument()
  })

  it('drops what was streamed before a tool call, and hides the closing follow-up list while the answer is written', async () => {
    const sse = eventStream()
    let answered = false
    open('/assistant', {
      'GET /api/conversations': () => reply(200, answered ? [conversation(7, 'What goes in a CV?')] : []),
      'POST /api/conversations': () => reply(201, { conversationId: 7, startedAt: at }),
      'GET /api/conversations/7/messages': () => reply(200, answered ? [ask, answer] : []),
      'POST /api/conversations/7/messages': () => ({ status: 200, stream: sse.stream }),
    })
    const user = userEvent.setup()
    await user.type(await screen.findByLabelText('Your question'), 'What goes in a CV?')
    await user.click(send())

    sse.send(frame('delta', { text: 'Let me look that up.' }))
    expect(await within(thread()).findByText('Let me look that up.')).toBeInTheDocument()
    sse.send(frame('reset', {}))
    sse.send(frame('status', { step: 'searching-web' }))
    expect(await screen.findByText(STEP_COPY['searching-web'])).toBeInTheDocument()
    expect(within(thread()).queryByText('Let me look that up.')).not.toBeInTheDocument()

    sse.send(frame('delta', { text: 'Start with your contact details.\n\nFollow-up questions:\n- What next?' }))
    expect(await within(thread()).findByText('Start with your contact details.')).toBeInTheDocument()
    expect(within(thread()).queryByText(/What next\?/)).not.toBeInTheDocument()

    answered = true
    sse.send(frame('done', answer))
    sse.close()
    expect(await within(thread()).findByText('Then list your experience.')).toBeInTheDocument()
  })

})
