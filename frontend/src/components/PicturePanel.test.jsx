import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { saveSession } from '../auth/session.js'
import { PICTURE_EMPTY, PICTURE_READING, REMOVED } from '../pictureText.js'
import { reply, stubApi } from '../test/helpers.js'
import { PicturePanel } from './PicturePanel.jsx'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const PICTURE = {
  wanted: [
    { id: 7, kind: 'caring', label: "Caring for people's health", strength: 'strong', source: 'facet', origin: null,
      words: 'Likes looking after people' },
  ],
  avoided: [
    { id: 8, kind: 'desk', label: 'Working at a desk indoors', strength: 'mild', source: 'note', origin: null,
      words: 'not stuck at a desk' },
  ],
  brings: [{ id: 9, content: 'First aid training', source: 'memory' }],
  reading: false,
}

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  const api = stubApi(routes)
  const view = render(
    <MemoryRouter>
      <PicturePanel />
    </MemoryRouter>,
  )
  api.unmount = view.unmount
  return api
}

describe('"The work I want" on the Profile screen (Decision 102(c), R-3)', () => {
  it('shows the work wanted and avoided, where each came from, and what the student brings, with no score', async () => {
    const api = open({ 'GET /api/picture': reply(200, PICTURE) })

    const wanted = await screen.findByRole('list', { name: 'Work you want' })
    expect(wanted).toHaveTextContent("Caring for people's health")
    expect(wanted).toHaveTextContent('From your interest check: “Likes looking after people”')
    expect(screen.getByRole('list', { name: 'Work you would rather avoid' })).toHaveTextContent('A little')
    expect(screen.getByRole('list', { name: 'What you bring, from your own words' })).toHaveTextContent('First aid training')
    expect(document.body.textContent).not.toMatch(/\d+\s*%|score|match|fit\b/i)
    expect(api.unexpected).toEqual([])
  })

  it('turns an entry round, and removes one, through the student’s own picture', async () => {
    const api = open({
      'GET /api/picture': [reply(200, PICTURE), reply(200, PICTURE), reply(200, PICTURE)],
      'PUT /api/picture/7': reply(204),
      'DELETE /api/picture/9': reply(204),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'I would rather avoid this' }))
    expect(api.calls).toContain('PUT /api/picture/7')
    const removes = await screen.findAllByRole('button', { name: 'Remove' })
    await user.click(removes[removes.length - 1])
    // T-11: it goes at once with Undo; the request is held until the notice closes or the student leaves the screen
    expect(screen.getByRole('status')).toHaveTextContent(REMOVED)
    expect(api.calls).not.toContain('DELETE /api/picture/9')
    api.unmount()
    await waitFor(() => expect(api.calls).toContain('DELETE /api/picture/9'))
    expect(api.unexpected).toEqual([])
  })

  it('says when nothing is known yet, and when something saved is still being read', async () => {
    open({ 'GET /api/picture': reply(200, { wanted: [], avoided: [], brings: [], reading: true }) })

    expect(await screen.findByText(PICTURE_EMPTY)).toBeInTheDocument()
    expect(screen.getByText(PICTURE_READING)).toBeInTheDocument()
  })
})
