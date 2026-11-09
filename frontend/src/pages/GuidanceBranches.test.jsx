import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { arrivedIn } from '../chat/ChatContext.jsx'
import { DELETE_CONFIRM, DELETE_TITLE, STEP_COPY, STOPPED } from '../chat/copy.js'
import { deferred, eventStream, frame, reply, stubApi } from '../test/helpers.js'

// Sprint 8B (E3; Decision 100(i); e3-conversation-branches-plan.md §5.14, §5.17): editing, regenerating, the version arrows and
// Stop; and renaming and deleting a conversation (Decision 112(f)). Plain controls, styled in Sprint 8C.

vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 1200, STATUS_POLL_MS: 100 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-11-04T10:00:00Z'
const conversation = (conversationId, title = 'What goes in a CV?') => ({ conversationId, startedAt: at, title })
const question = (messageId, content, parentId, extra = {}) => ({
  messageId,
  sender: 'STUDENT',
  content,
  createdAt: at,
  retrievedFrom: [],
  parentId,
  version: 1,
  versions: 1,
  ...extra,
})
const answer = (messageId, content, parentId, extra = {}) => ({
  messageId,
  sender: 'ASSISTANT',
  content,
  createdAt: at,
  retrievedFrom: [],
  parentId,
  version: 1,
  versions: 1,
  regenerable: true,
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

const thread = () => screen.getByRole('list', { name: 'Messages' })

describe('the stall fallback, by parent (E3 plan §5.14; K-20)', () => {
  it('finds the answer by the message it follows, not by a count an early edit makes shorter', () => {
    api = { unexpected: [] }
    const shorter = [question(5, 'Edited first question', null), answer(6, 'New answer.', 5)]
    expect(arrivedIn(shorter, { anchor: null, newestId: 4 })).toBe(true)
    expect(arrivedIn(shorter, { anchor: null, newestId: 6 })).toBe(false)
    const old = [question(1, 'Q', null), answer(2, 'A', 1), question(3, 'Q2', 2), answer(4, 'A2', 3)]
    expect(arrivedIn(old, { anchor: null, newestId: 4 })).toBe(false)
  })

  it('shows the edited branch after a stalled stream, with no apology', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      const sse = eventStream()
      let stored = false
      open('/assistant/2', {
        'GET /api/conversations': reply(200, [conversation(2)]),
        'GET /api/conversations/2/messages': () =>
          reply(
            200,
            stored
              ? [question(5, 'How long should a CV be?', null, { version: 2, versions: 2, previousVersionId: 1 }), answer(6, 'Two pages.', 5)]
              : [question(1, 'What goes in a CV?', null), answer(2, 'Start with your contact details.', 1)],
          ),
        'POST /api/conversations/2/messages': () => ({ status: 200, stream: sse.stream }),
      })
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
      await user.click(await screen.findByRole('button', { name: 'Edit' }))
      const box = screen.getByLabelText('Edit your message')
      await user.clear(box)
      await user.type(box, 'How long should a CV be?')
      await user.click(screen.getByRole('button', { name: 'Send the edited question' }))
      expect(api.bodyOf('POST /api/conversations/2/messages')).toEqual({ question: 'How long should a CV be?', editOf: 1 })
      sse.send(frame('status', { step: 'writing' }))
      expect(await screen.findByText(STEP_COPY.writing)).toBeInTheDocument()

      stored = true
      await vi.advanceTimersByTimeAsync(20_000)
      expect(await within(thread()).findByText('Two pages.')).toBeInTheDocument()
      expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    } finally {
      vi.useRealTimers()
    }
  })
})

describe('edit, regenerate, versions and Stop (E3 plan §5.17)', () => {
  it('shows the conversation up to the edited message while the edit is answered, then the stored path', async () => {
    const gate = deferred()
    let answered = false
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': () =>
        reply(
          200,
          answered
            ? [question(1, 'What goes in a CV?', null), answer(2, 'Start with your contact details.', 1),
                question(5, 'And a photo?', 2, { version: 2, versions: 2, previousVersionId: 3 }), answer(6, 'No photo.', 5)]
            : [question(1, 'What goes in a CV?', null), answer(2, 'Start with your contact details.', 1),
                question(3, 'How long?', 2), answer(4, 'Two pages.', 3)],
        ),
      'POST /api/conversations/2/messages': () =>
        gate.promise.then((released) => {
          answered = true
          return released
        }),
    })
    await screen.findByText('Two pages.')
    const edits = screen.getAllByRole('button', { name: 'Edit' })
    await userEvent.click(edits[1])
    const box = screen.getByLabelText('Edit your message')
    expect(box).toHaveValue('How long?')
    await userEvent.clear(box)
    await userEvent.type(box, 'And a photo?{Enter}')

    expect(api.bodyOf('POST /api/conversations/2/messages')).toEqual({ question: 'And a photo?', editOf: 3 })
    // the messages after the edited one are not shown while it is answered; the edited words are, pending
    expect(within(thread()).queryByText('Two pages.')).not.toBeInTheDocument()
    expect(within(thread()).getByText('And a photo?')).toBeInTheDocument()
    expect(within(thread()).getByText('Start with your contact details.')).toBeInTheDocument()
    // nothing else can move while it is written
    expect(screen.getAllByRole('button', { name: 'Edit' }).every((button) => button.disabled)).toBe(true)

    gate.resolve(reply(200, answer(6, 'No photo.', 5)))
    expect(await within(thread()).findByText('No photo.')).toBeInTheDocument()
    expect(screen.getByRole('group', { name: 'Version 2 of 2' })).toBeInTheDocument()
  })

  it('switches versions with the arrows and shows the path the server returns', async () => {
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': reply(200, [
        question(5, 'Edited question', null, { version: 2, versions: 2, previousVersionId: 1 }),
        answer(6, 'Edited answer.', 5),
      ]),
      'PUT /api/conversations/2/head': reply(200, [
        question(1, 'Original question', null, { version: 1, versions: 2, nextVersionId: 5 }),
        answer(2, 'Original answer.', 1),
      ]),
    })
    await screen.findByText('Edited answer.')
    expect(screen.getByRole('button', { name: 'Next version' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Previous version' }))
    expect(api.bodyOf('PUT /api/conversations/2/head')).toEqual({ messageId: 1 })
    expect(await within(thread()).findByText('Original answer.')).toBeInTheDocument()
    expect(within(thread()).queryByText('Edited answer.')).not.toBeInTheDocument()
    expect(screen.getByRole('group', { name: 'Version 1 of 2' })).toBeInTheDocument()
  })

  it('offers Regenerate under the latest answer only, and regenerates it as a stream', async () => {
    const sse = eventStream()
    let regenerated = false
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': () =>
        reply(200, [
          question(1, 'What goes in a CV?', null),
          answer(2, 'Start with your contact details.', 1),
          question(3, 'How long?', 2),
          regenerated ? answer(7, 'One or two pages.', 3, { version: 2, versions: 2, previousVersionId: 4 }) : answer(4, 'Two pages.', 3),
        ]),
      'POST /api/conversations/2/messages/4/regenerate': () => ({ status: 200, stream: sse.stream }),
    })
    await screen.findByText('Two pages.')
    expect(screen.getAllByRole('button', { name: 'Regenerate' })).toHaveLength(1)
    await userEvent.click(screen.getByRole('button', { name: 'Regenerate' }))
    // the question is not asked again on screen; the old answer gives way to the one being written
    expect(within(thread()).getAllByText('How long?')).toHaveLength(1)
    expect(within(thread()).queryByText('Two pages.')).not.toBeInTheDocument()
    regenerated = true
    sse.send(frame('done', answer(7, 'One or two pages.', 3)))
    sse.close()
    expect(await within(thread()).findByText('One or two pages.')).toBeInTheDocument()
  })

  it('puts Stop in place of Send while the answer is written, sends the stop, and shows a stopped answer as Stopped', async () => {
    const sse = eventStream()
    let stopped = false
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [conversation(2)]),
      'GET /api/conversations/2/messages': () =>
        reply(200, [
          question(1, 'What goes in a CV?', null),
          answer(2, 'Start with your contact details.', 1),
          ...(stopped ? [question(3, 'How long?', 2), answer(4, 'It depends', 3, { stopped: true })] : []),
        ]),
      'POST /api/conversations/2/messages': () => ({ status: 200, stream: sse.stream }),
      'POST /api/conversations/2/stop': () => {
        stopped = true
        return reply(204)
      },
    })
    await screen.findByText('Start with your contact details.')
    await userEvent.type(screen.getByLabelText('Your question'), 'How long?{Enter}')
    sse.send(frame('delta', { text: 'It depends' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Stop' }))
    expect(api.count('POST /api/conversations/2/stop')).toBe(1)
    expect(screen.getByRole('button', { name: 'Stopping…' })).toBeDisabled()
    sse.send(frame('done', answer(4, 'It depends', 3, { stopped: true })))
    sse.close()
    expect(await screen.findByText(STOPPED)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Send' })).toBeInTheDocument()
  })
})

describe('rename and delete a conversation (Decision 112(f))', () => {
  it('renames it and reads the list again', async () => {
    let title = 'What goes in a CV?'
    open('/assistant/2', {
      'GET /api/conversations': () => reply(200, [conversation(2, title)]),
      'GET /api/conversations/2/messages': reply(200, [question(1, 'What goes in a CV?', null), answer(2, 'Start.', 1)]),
      'PUT /api/conversations/2/title': () => {
        title = 'My CV'
        return reply(200, conversation(2, 'My CV'))
      },
    })
    await screen.findByText('Start.')
    // from the conversation's More menu, in a small sheet (8C.4's composites layer)
    await userEvent.click(screen.getByRole('button', { name: 'More for this conversation' }))
    await userEvent.click(screen.getByRole('menuitem', { name: 'Rename' }))
    const name = screen.getByLabelText('Conversation name')
    expect(name).toHaveFocus()
    expect(name).toHaveValue('What goes in a CV?')
    await userEvent.clear(name)
    await userEvent.type(name, 'My CV')
    await userEvent.click(screen.getByRole('button', { name: 'Save name' }))
    expect(api.bodyOf('PUT /api/conversations/2/title')).toEqual({ title: 'My CV' })
    await userEvent.click(await screen.findByRole('button', { name: 'Open your conversations' }))
    expect(await within(await screen.findByRole('dialog', { name: 'Your conversations' })).findByRole('link', { name: 'My CV' })).toBeInTheDocument()
  })

  it('asks first in a sheet, deletes on Delete conversation, and goes back to a new conversation (T-11)', async () => {
    let gone = false
    open('/assistant/2', {
      'GET /api/conversations': () => reply(200, gone ? [] : [conversation(2)]),
      'GET /api/conversations/2/messages': reply(200, [question(1, 'What goes in a CV?', null), answer(2, 'Start.', 1)]),
      'DELETE /api/conversations/2': () => {
        gone = true
        return reply(204)
      },
    })
    await screen.findByText('Start.')
    const more = screen.getByRole('button', { name: 'More for this conversation' })
    await userEvent.click(more)
    await userEvent.click(screen.getByRole('menuitem', { name: 'Delete conversation' }))
    const sheet = screen.getByRole('dialog', { name: DELETE_TITLE })
    expect(within(sheet).getByText(DELETE_CONFIRM)).toBeInTheDocument()
    // Cancel is where focus starts, so Enter pressed by habit deletes nothing; it closes and focus returns to the menu's button
    expect(within(sheet).getByRole('button', { name: 'Keep it' })).toHaveFocus()
    await userEvent.click(within(sheet).getByRole('button', { name: 'Keep it' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(more).toHaveFocus()
    expect(api.count('DELETE /api/conversations/2')).toBe(0)
    await userEvent.click(more)
    await userEvent.click(screen.getByRole('menuitem', { name: 'Delete conversation' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete conversation' }))
    await waitFor(() => expect(api.count('DELETE /api/conversations/2')).toBe(1))
    await waitFor(() => expect(screen.queryByText('Start.')).not.toBeInTheDocument())
  })
})
