import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { ASSISTANT_TITLE, DELETE_TITLE, HISTORY_TITLE, historyNone } from '../chat/copy.js'
import { reply, stubApi } from '../test/helpers.js'

// Sprint 8C.4, the conversation layer (T-29, G-12; design-system.md §18): the history grouped by day, searched over titles, with a
// Rename and Delete menu on each row, in a column from 1024 px and in a drawer on a phone; and the conversation's own bar.

vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 1200, STATUS_POLL_MS: 100 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
// Thursday 5 November 2026, at noon: only the Date is faked, so the screen's own timers run as they do
const NOW = new Date(2026, 10, 5, 12, 0)
const day = (months, date, hour = 9) => new Date(2026, months, date, hour, 0).toISOString()
const conversation = (conversationId, title, startedAt) => ({ conversationId, startedAt, title })

const CONVERSATIONS = [
  conversation(1, 'Choosing a career', day(8, 2)),
  conversation(2, 'What goes in a CV?', day(10, 5)),
  conversation(3, 'Café jobs near campus', day(10, 4, 23)),
  conversation(4, 'Interview questions', day(10, 2)),
  conversation(5, 'Which course for data work?', day(9, 20)),
]

const at = '2026-11-05T09:00:00Z'
const ask = { messageId: 1, sender: 'STUDENT', content: 'What goes in a CV?', createdAt: at, retrievedFrom: [] }
const answer = { messageId: 2, sender: 'ASSISTANT', content: 'Start with your contact details.', createdAt: at, retrievedFrom: [] }

let api

function open(path, routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/conversations': reply(200, CONVERSATIONS),
    'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'], now: NOW })
})

afterEach(() => {
  vi.useRealTimers()
  expect(api.unexpected).toEqual([])
})

const column = () => screen.getByRole('complementary', { name: 'Conversations' })

describe('the history (T-29)', () => {
  it('groups the conversations as Today, Yesterday, Earlier this week and by month, newest first, and marks the open one', async () => {
    open('/assistant/2', {})
    const history = within(column())
    await history.findByRole('link', { name: 'What goes in a CV?' })

    const groups = history.getAllByRole('heading', { level: 3 }).map((heading) => heading.textContent)
    expect(groups).toEqual(['Today', 'Yesterday', 'Earlier this week', 'October 2026', 'September 2026'])
    const linksIn = (name) => within(history.getByRole('region', { name })).getAllByRole('link').map((link) => link.textContent)
    expect(linksIn('Today')).toEqual(['What goes in a CV?'])
    expect(linksIn('Yesterday')).toEqual(['Café jobs near campus'])
    expect(linksIn('Earlier this week')).toEqual(['Interview questions'])
    expect(linksIn('October 2026')).toEqual(['Which course for data work?'])
    expect(history.getByRole('link', { name: 'What goes in a CV?' })).toHaveAttribute('aria-current', 'page')
    expect(history.getByRole('link', { name: 'Choosing a career' })).toHaveAttribute('href', '/assistant/1')
  })

  it('searches the titles without case or accents, and says when nothing matches', async () => {
    const user = userEvent.setup()
    open('/assistant/2', {})
    const history = within(column())
    await history.findByRole('link', { name: 'What goes in a CV?' })

    const search = history.getByRole('searchbox', { name: 'Search conversations' })
    await user.type(search, 'CAFE')
    const matches = history.getByRole('region', { name: 'Matching conversations' })
    expect(within(matches).getAllByRole('link').map((link) => link.textContent)).toEqual(['Café jobs near campus'])
    expect(history.queryByRole('heading', { name: 'Today' })).not.toBeInTheDocument()

    await user.clear(search)
    await user.type(search, 'zzz')
    expect(history.getByRole('status')).toHaveTextContent(historyNone('zzz'))
    expect(history.queryAllByRole('link', { name: /Choosing|CV|Café|Interview|course/ })).toHaveLength(0)

    await user.clear(search)
    expect(history.getByRole('heading', { name: 'Today' })).toBeInTheDocument()
  })

  it("renames a conversation from its own row's menu, not the open one", async () => {
    const user = userEvent.setup()
    let titles = CONVERSATIONS
    open('/assistant/2', {
      'GET /api/conversations': () => reply(200, titles),
      'PUT /api/conversations/1/title': () => {
        titles = titles.map((item) => (item.conversationId === 1 ? { ...item, title: 'Picking a path' } : item))
        return reply(200, titles[0])
      },
    })
    const history = within(column())
    await history.findByRole('link', { name: 'Choosing a career' })

    await user.click(history.getByRole('button', { name: 'More for Choosing a career' }))
    await user.click(screen.getByRole('menuitem', { name: 'Rename' }))
    const name = screen.getByLabelText('Conversation name')
    expect(name).toHaveValue('Choosing a career')
    await user.clear(name)
    await user.type(name, 'Picking a path')
    await user.click(screen.getByRole('button', { name: 'Save name' }))

    expect(api.bodyOf('PUT /api/conversations/1/title')).toEqual({ title: 'Picking a path' })
    expect(await history.findByRole('link', { name: 'Picking a path' })).toBeInTheDocument()
    // the open conversation is still the one open, and nothing was renamed that was not asked
    expect(history.getByRole('link', { name: 'What goes in a CV?' })).toHaveAttribute('aria-current', 'page')
    expect(api.count('PUT /api/conversations/2/title')).toBe(0)
  })

  it('asks before deleting another conversation, deletes only that one, and stays where it was (T-11)', async () => {
    const user = userEvent.setup()
    let titles = CONVERSATIONS
    open('/assistant/2', {
      'GET /api/conversations': () => reply(200, titles),
      'DELETE /api/conversations/4': () => {
        titles = titles.filter((item) => item.conversationId !== 4)
        return reply(204)
      },
    })
    const history = within(column())
    await history.findByRole('link', { name: 'Interview questions' })

    await user.click(history.getByRole('button', { name: 'More for Interview questions' }))
    await user.click(screen.getByRole('menuitem', { name: 'Delete conversation' }))
    const sheet = screen.getByRole('dialog', { name: DELETE_TITLE })
    expect(within(sheet).getByRole('button', { name: 'Cancel' })).toHaveFocus()
    await user.click(within(sheet).getByRole('button', { name: 'Cancel' }))
    expect(api.count('DELETE /api/conversations/4')).toBe(0)

    await user.click(history.getByRole('button', { name: 'More for Interview questions' }))
    await user.click(screen.getByRole('menuitem', { name: 'Delete conversation' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete conversation' }))

    await waitFor(() => expect(history.queryByRole('link', { name: 'Interview questions' })).not.toBeInTheDocument())
    expect(api.count('DELETE /api/conversations/4')).toBe(1)
    expect(history.getByRole('link', { name: 'What goes in a CV?' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByText('Start with your contact details.')).toBeInTheDocument()
    // the row it was opened from is gone: focus goes to the history's heading
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(history.getByRole('heading', { name: HISTORY_TITLE })).toHaveFocus()
  })

  it('leaves the conversation for a new one when the open conversation is deleted from its row', async () => {
    const user = userEvent.setup()
    let titles = CONVERSATIONS
    open('/assistant/2', {
      'GET /api/conversations': () => reply(200, titles),
      'DELETE /api/conversations/2': () => {
        titles = titles.filter((item) => item.conversationId !== 2)
        return reply(204)
      },
    })
    const history = within(column())
    await user.click(await history.findByRole('button', { name: 'More for What goes in a CV?' }))
    await user.click(screen.getByRole('menuitem', { name: 'Delete conversation' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete conversation' }))

    await waitFor(() => expect(screen.queryByText('Start with your contact details.')).not.toBeInTheDocument())
    expect(screen.getByRole('heading', { level: 1, name: ASSISTANT_TITLE })).toBeInTheDocument()
    expect(history.queryByRole('link', { name: 'What goes in a CV?' })).not.toBeInTheDocument()
  })

  it('opens the same content in a drawer on a phone, which closes when a conversation is chosen', async () => {
    const user = userEvent.setup()
    open('/assistant/2', { 'GET /api/conversations/1/messages': reply(200, [ask, answer]) })
    await within(column()).findByRole('link', { name: 'Choosing a career' })

    const opener = screen.getByRole('button', { name: 'Open your conversations' })
    await user.click(opener)
    const drawer = screen.getByRole('dialog', { name: HISTORY_TITLE })
    expect(within(drawer).getByRole('heading', { name: HISTORY_TITLE, level: 2 })).toHaveFocus()
    expect(within(drawer).getByRole('heading', { name: 'Yesterday' })).toBeInTheDocument()
    expect(within(drawer).getByRole('searchbox', { name: 'Search conversations' })).toBeInTheDocument()

    await user.click(within(drawer).getByRole('link', { name: 'Choosing a career' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(opener).toHaveFocus()
    expect(await screen.findByRole('heading', { level: 1, name: 'Choosing a career' })).toBeInTheDocument()
  })

  it('closes the drawer on Escape, and lets the column be hidden and shown from 1024 px', async () => {
    const user = userEvent.setup()
    open('/assistant/2', {})
    await within(column()).findByRole('link', { name: 'Choosing a career' })

    await user.click(screen.getByRole('button', { name: 'Open your conversations' }))
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

    const hide = screen.getByRole('button', { name: 'Hide your conversations' })
    expect(hide).toHaveAttribute('aria-expanded', 'true')
    expect(hide).toHaveAttribute('aria-controls', column().id)
    expect(column().className).toContain('lg:block')
    await user.click(hide)
    expect(screen.getByRole('button', { name: 'Show your conversations' })).toHaveAttribute('aria-expanded', 'false')
    expect(column().className).not.toContain('lg:block')
    await user.click(screen.getByRole('button', { name: 'Show your conversations' }))
    expect(column().className).toContain('lg:block')
  })

  it("names the conversation in its bar, with a new conversation beside it; a new one is headed by the tab's name", async () => {
    open('/assistant/2', {})
    expect(await screen.findByRole('heading', { level: 1, name: 'What goes in a CV?' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'New conversation' })).toHaveAttribute('href', '/assistant')
  })

  it('shows the assistant as the heading of a conversation not begun, and says so when the student has none', async () => {
    open('/assistant', { 'GET /api/conversations': reply(200, []) })
    expect(await screen.findByRole('heading', { level: 1, name: ASSISTANT_TITLE })).toBeInTheDocument()
    expect(await within(column()).findByText('No conversations yet.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'More for this conversation' })).not.toBeInTheDocument()
  })
})
