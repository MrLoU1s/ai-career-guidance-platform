import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { saveSession } from '../auth/session.js'
import {
  MEMORY_CLEAR,
  MEMORY_CLEAR_CONFIRM,
  MEMORY_OFF_CONFIRM,
  MEMORY_SWITCH,
  MEMORY_UNAVAILABLE,
  MEMORY_UNAVAILABLE_KEPT,
} from '../memoryText.js'
import { reply, stubApi } from '../test/helpers.js'
import { MemoryPanel } from './MemoryPanel.jsx'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const NOTES = {
  available: true,
  enabled: true,
  notes: [
    { id: 1, kind: 'STATED', content: 'I want to work in Mombasa', pending: false, updatedAt: '2026-10-21T08:00:00Z' },
    { id: 2, kind: 'EXTRACTED', content: 'Worried about maths', pending: true, updatedAt: '2026-10-21T07:00:00Z' },
  ],
}

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  const api = stubApi(routes)
  render(
    <MemoryRouter>
      <MemoryPanel />
    </MemoryRouter>,
  )
  return api
}

describe('the "What I remember about you" panel (item M3; Decision 80)', () => {
  it('lists the notes, marks a pending suggestion as unused until kept, and deletes or keeps one', async () => {
    const api = open({
      'GET /api/memory': reply(200, NOTES),
      'DELETE /api/memory/1': reply(204),
      'POST /api/memory/2/keep': reply(204),
    })

    expect(await screen.findByText('I want to work in Mombasa')).toBeInTheDocument()
    expect(screen.getByText('Suggested from a conversation. Not used until you keep it.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Keep' }))
    await userEvent.click(screen.getByRole('button', { name: 'Delete: I want to work in Mombasa' }))

    expect(api.count('POST /api/memory/2/keep')).toBe(1)
    expect(api.count('DELETE /api/memory/1')).toBe(1)
    expect(api.unexpected).toEqual([])
  })

  it('switches memory off, which deletes every note, only after a second press on the panel', async () => {
    const api = open({
      'GET /api/memory': [reply(200, NOTES), reply(200, { available: true, enabled: false, notes: [] })],
      'PUT /api/memory/switch': reply(200, { available: true, enabled: false, notes: [] }),
    })

    await userEvent.click(await screen.findByRole('checkbox', { name: MEMORY_SWITCH }))
    expect(api.count('PUT /api/memory/switch')).toBe(0)
    await userEvent.click(screen.getByRole('button', { name: MEMORY_OFF_CONFIRM }))

    expect(api.count('PUT /api/memory/switch')).toBe(1)
    expect(api.bodyOf('PUT /api/memory/switch')).toEqual({ enabled: false })
    expect(await screen.findByRole('checkbox', { name: MEMORY_SWITCH })).not.toBeChecked()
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
    expect(screen.queryByRole('checkbox', { name: MEMORY_SWITCH })).not.toBeInTheDocument()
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
    expect(screen.queryByRole('checkbox', { name: MEMORY_SWITCH })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Delete: I want to work in Mombasa' }))
    await userEvent.click(await screen.findByRole('button', { name: MEMORY_CLEAR }))
    await userEvent.click(screen.getByRole('button', { name: MEMORY_CLEAR_CONFIRM }))

    expect(api.count('DELETE /api/memory/1')).toBe(1)
    expect(api.count('DELETE /api/memory')).toBe(1)
    expect(api.unexpected).toEqual([])
  })
})
