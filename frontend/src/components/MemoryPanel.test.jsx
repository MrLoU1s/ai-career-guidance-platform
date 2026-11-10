import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { saveSession } from '../auth/session.js'
import {
  MEMORY_CLEAR,
  MEMORY_CLEAR_CONFIRM,
  MEMORY_CLEAR_TITLE,
  MEMORY_DELETED,
  MEMORY_OFF_CONFIRM,
  MEMORY_NEEDS_TEXT,
  MEMORY_SWITCH,
  MEMORY_UNAVAILABLE,
  MEMORY_UNAVAILABLE_KEPT,
} from '../memoryText.js'
import { reply, stubApi } from '../test/helpers.js'
import { UNDO } from './UndoNotice.jsx'
import { MemoryPanel } from './MemoryPanel.jsx'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const NOTES = {
  available: true,
  enabled: true,
  notes: [
    { id: 1, kind: 'GOAL', source: 'STATED', status: 'KEPT', content: 'I want to work in Mombasa', pending: false,
      updatedAt: '2026-10-21T08:00:00Z' },
    { id: 2, kind: 'CONCERN', source: 'INFERRED', status: 'PENDING', proposal: 'ADD', content: 'Worried about maths',
      pending: true, updatedAt: '2026-10-21T07:00:00Z' },
    { id: 3, kind: 'PROGRESS', source: 'EVENT', status: 'KEPT', content: 'Looked at Actuary', pending: false,
      updatedAt: '2026-10-21T06:00:00Z' },
    { id: 4, kind: 'CONSTRAINT', source: 'STATED', status: 'RETIRED', content: 'Must stay in Kisumu', pending: false,
      updatedAt: '2026-10-21T05:00:00Z' },
  ],
}

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  const api = stubApi(routes)
  const view = render(
    <MemoryRouter>
      <MemoryPanel />
    </MemoryRouter>,
  )
  api.unmount = view.unmount
  return api
}

describe('the "What I remember about you" panel (v2 plan 6.9, item 3.5; Decision 93)', () => {
  it('lists suggestions first, then kept items under their kind, with the ones no longer current in their own view', async () => {
    open({ 'GET /api/memory': reply(200, NOTES) })

    expect(await screen.findByRole('list', { name: 'Suggested from your conversations' })).toHaveTextContent('Worried about maths')
    expect(screen.getByRole('list', { name: 'Goals' })).toHaveTextContent('I want to work in Mombasa')
    expect(screen.getByRole('list', { name: 'Goals' })).toHaveTextContent('In your own words.')
    expect(screen.getByRole('list', { name: 'Progress' })).toHaveTextContent('From what you did on the platform.')
    expect(screen.queryByText('Must stay in Kisumu')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('radio', { name: 'No longer current · 1' }))
    expect(screen.getByRole('list', { name: 'Limits on your plans' })).toHaveTextContent('Must stay in Kisumu')
    await userEvent.click(screen.getByRole('button', { name: 'More: Must stay in Kisumu' }))
    const sheet = screen.getByRole('dialog')
    expect(within(sheet).queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
    expect(within(sheet).getByRole('button', { name: 'Delete' })).toBeInTheDocument()
  })

  it('filters by category chip, each with its count', async () => {
    open({ 'GET /api/memory': reply(200, NOTES) })
    const goal = await screen.findByRole('button', { name: /^Goalss*1$/ })
    expect(screen.getByRole('button', { name: 'All', pressed: true })).toBeInTheDocument()
    await userEvent.click(goal)
    expect(goal).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByText('I want to work in Mombasa')).toBeInTheDocument()
    expect(screen.queryByText('Looked at Actuary')).not.toBeInTheDocument()
  })

  it("changes an item's words in a sheet, and for an empty edit says what Save needs and sends nothing (T-03)", async () => {
    const api = open({
      'GET /api/memory': [reply(200, NOTES), reply(200, NOTES)],
      'PUT /api/memory/1': reply(204),
    })

    await userEvent.click(await screen.findByRole('button', { name: 'More: I want to work in Mombasa' }))
    await userEvent.click(screen.getByRole('button', { name: 'Edit' }))
    const box = screen.getByRole('textbox', { name: 'Change the words' })
    await userEvent.clear(box)
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(screen.getByText(MEMORY_NEEDS_TEXT)).toBeInTheDocument()
    expect(box).toHaveFocus()
    expect(api.count('PUT /api/memory/1')).toBe(0)
    await userEvent.type(box, 'I want to work in Kilifi')
    expect(screen.queryByText(MEMORY_NEEDS_TEXT)).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))

    expect(api.count('PUT /api/memory/1')).toBe(1)
    expect(api.bodyOf('PUT /api/memory/1')).toEqual({ content: 'I want to work in Kilifi' })
    expect(api.unexpected).toEqual([])
  })

  it('marks a kept item as no longer current from its sheet', async () => {
    const api = open({
      'GET /api/memory': [reply(200, NOTES), reply(200, NOTES)],
      'POST /api/memory/1/retire': reply(204),
    })
    await userEvent.click(await screen.findByRole('button', { name: 'More: I want to work in Mombasa' }))
    await userEvent.click(screen.getByRole('button', { name: /^No longer current/ }))
    expect(api.count('POST /api/memory/1/retire')).toBe(1)
    expect(api.unexpected).toEqual([])
  })

  it('keeps a suggestion with a tick and dismisses one with a cross, which can be undone (T-11)', async () => {
    const api = open({
      'GET /api/memory': reply(200, NOTES),
      'DELETE /api/memory/2': reply(204),
      'POST /api/memory/2/keep': reply(204),
    })

    expect(await screen.findByText('Worried about maths')).toBeInTheDocument()
    expect(screen.getByText('Suggested from a conversation. Not used until you keep it.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Keep: Worried about maths' }))
    expect(api.count('POST /api/memory/2/keep')).toBe(1)

    // one item goes at once with Undo, and nothing is sent while it can be brought back
    await userEvent.click(screen.getByRole('button', { name: 'Do not keep: Worried about maths' }))
    expect(screen.queryByText('Worried about maths')).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(MEMORY_DELETED)
    await userEvent.click(screen.getByRole('button', { name: UNDO }))
    expect(await screen.findByText('Worried about maths')).toBeInTheDocument()
    expect(api.count('DELETE /api/memory/2')).toBe(0)

    // dismissed again, and the student leaves the screen: the request is sent then
    await userEvent.click(screen.getByRole('button', { name: 'Do not keep: Worried about maths' }))
    expect(api.count('DELETE /api/memory/2')).toBe(0)
    api.unmount()
    await waitFor(() => expect(api.count('DELETE /api/memory/2')).toBe(1))
    expect(api.unexpected).toEqual([])
  })

  it('switches memory off, which deletes every note, only after a second press on the panel', async () => {
    const api = open({
      'GET /api/memory': [reply(200, NOTES), reply(200, { available: true, enabled: false, notes: [] })],
      'PUT /api/memory/switch': reply(200, { available: true, enabled: false, notes: [] }),
    })

    await userEvent.click(await screen.findByRole('switch', { name: MEMORY_SWITCH }))
    expect(api.count('PUT /api/memory/switch')).toBe(0)
    await userEvent.click(screen.getByRole('button', { name: MEMORY_OFF_CONFIRM }))

    expect(api.count('PUT /api/memory/switch')).toBe(1)
    expect(api.bodyOf('PUT /api/memory/switch')).toEqual({ enabled: false })
    expect(await screen.findByRole('switch', { name: MEMORY_SWITCH })).not.toBeChecked()
  })

  it('deletes all notes only after a second press', async () => {
    const api = open({
      'GET /api/memory': [reply(200, NOTES), reply(200, { ...NOTES, notes: [] })],
      'DELETE /api/memory': reply(204),
    })

    await userEvent.click(await screen.findByRole('button', { name: MEMORY_CLEAR }))
    expect(api.count('DELETE /api/memory')).toBe(0)
    await userEvent.click(screen.getByRole('button', { name: MEMORY_CLEAR_CONFIRM }))

    expect(api.count('DELETE /api/memory')).toBe(1)
  })

  it('says so when the server runs with memory off, and offers no switch', async () => {
    open({ 'GET /api/memory': reply(200, { available: false, enabled: false, notes: [] }) })

    expect(await screen.findByText(MEMORY_UNAVAILABLE)).toBeInTheDocument()
    expect(screen.queryByRole('switch', { name: MEMORY_SWITCH })).not.toBeInTheDocument()
  })

  it('with memory off on the server, still lists the notes kept before and deletes them (S1)', async () => {
    const api = open({
      'GET /api/memory': [
        reply(200, { ...NOTES, available: false }),
        reply(200, { ...NOTES, available: false, notes: NOTES.notes.slice(1) }),
        reply(200, { ...NOTES, available: false, notes: [] }),
      ],
      'DELETE /api/memory/1': reply(204),
      'DELETE /api/memory': reply(204),
    })

    expect(await screen.findByText(`${MEMORY_UNAVAILABLE} ${MEMORY_UNAVAILABLE_KEPT}`)).toBeInTheDocument()
    expect(screen.queryByRole('switch', { name: MEMORY_SWITCH })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'More: I want to work in Mombasa' }))
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    await userEvent.click(await screen.findByRole('button', { name: MEMORY_CLEAR }))
    expect(screen.getByRole('dialog', { name: MEMORY_CLEAR_TITLE })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: MEMORY_CLEAR_CONFIRM }))

    // the one held back is sent first, then everything goes (T-11)
    await waitFor(() => expect(api.count('DELETE /api/memory')).toBe(1))
    expect(api.calls.filter((call) => call.startsWith('DELETE'))).toEqual(['DELETE /api/memory/1', 'DELETE /api/memory'])
    expect(api.unexpected).toEqual([])
  })
})
