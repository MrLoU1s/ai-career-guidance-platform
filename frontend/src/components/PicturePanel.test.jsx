import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { saveSession } from '../auth/session.js'
import { MOVED_TO_AVOID, PICTURE_EMPTY, PICTURE_READING, REMOVED } from '../pictureText.js'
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
  available: [
    { kind: 'outdoors', label: 'Working outdoors', sentence: 'On farms, building sites, roads, parks or out in the field.' },
    { kind: 'computers', label: 'Working with computers and software', sentence: 'Writing programs and looking after systems.' },
  ],
}

const CREATED = { id: 12, kind: 'outdoors', label: 'Working outdoors', strength: 'strong', source: 'you', origin: null, words: null }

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

describe('"The work I want" (Decision 102(c), R-3; Sprint 8E.3)', () => {
  it('has two tabs, "I want" and "I would avoid", each row showing where it came from and how much, with no score', async () => {
    const user = userEvent.setup()
    const api = open({ 'GET /api/picture': reply(200, PICTURE) })

    const wanted = await screen.findByRole('list', { name: 'Work you want' })
    expect(screen.getByRole('tab', { name: 'I want' })).toHaveAttribute('aria-selected', 'true')
    expect(wanted).toHaveTextContent("Caring for people's health")
    expect(wanted).toHaveTextContent('From your interest check: “Likes looking after people”')
    // the two-step control, and the two icon actions in the same place on the row
    const radios = within(wanted).getByRole('radiogroup', { name: /How much: Caring/ })
    expect(within(radios).getByRole('radio', { name: 'Strongly' })).toBeChecked()
    expect(within(radios).getByRole('radio', { name: 'A little' })).not.toBeChecked()
    expect(within(wanted).getByRole('button', { name: 'Move to “I would avoid”' })).toBeInTheDocument()
    expect(within(wanted).getByRole('button', { name: 'Remove' })).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'I would avoid' }))
    const avoided = screen.getByRole('list', { name: 'Work you would rather avoid' })
    expect(avoided).toHaveTextContent('Working at a desk indoors')
    expect(within(avoided).getByRole('radio', { name: 'A little' })).toBeChecked()
    expect(within(avoided).getByRole('button', { name: 'Move to “I want”' })).toBeInTheDocument()

    expect(screen.getByRole('list', { name: 'What you bring, from your own words' })).toHaveTextContent('First aid training')
    expect(document.body.textContent).not.toMatch(/\d+\s*%|score|match|fit\b/i)
    expect(api.unexpected).toEqual([])
  })

  it('changes how much with the two-step control, through the student’s own picture', async () => {
    const api = open({ 'GET /api/picture': [reply(200, PICTURE), reply(200, PICTURE)], 'PUT /api/picture/7': reply(204) })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('radio', { name: 'A little' }))
    await waitFor(() => expect(api.calls).toContain('PUT /api/picture/7'))
    expect(api.bodyOf('PUT /api/picture/7')).toEqual({ direction: 'for', strength: 'mild' })
    expect(api.unexpected).toEqual([])
  })

  it('moves an entry to the other list at once, with the five seconds of Undo, and sends it when they run out', async () => {
    const api = open({ 'GET /api/picture': [reply(200, PICTURE), reply(200, PICTURE)], 'PUT /api/picture/7': reply(204) })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Move to “I would avoid”' }))
    expect(screen.getByRole('status')).toHaveTextContent(MOVED_TO_AVOID)
    // it has left "I want" and is in "I would avoid", and nothing has been sent yet
    expect(screen.queryByRole('list', { name: 'Work you want' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: 'I would avoid' }))
    expect(screen.getByRole('list', { name: 'Work you would rather avoid' })).toHaveTextContent("Caring for people's health")
    expect(api.calls).not.toContain('PUT /api/picture/7')
    api.unmount()
    await waitFor(() => expect(api.calls).toContain('PUT /api/picture/7'))
    expect(api.bodyOf('PUT /api/picture/7')).toEqual({ direction: 'against', strength: 'strong' })
  })

  it('brings a moved entry back with Undo, and sends nothing', async () => {
    const api = open({ 'GET /api/picture': reply(200, PICTURE) })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Move to “I would avoid”' }))
    await user.click(screen.getByRole('button', { name: 'Undo' }))
    expect(await screen.findByRole('list', { name: 'Work you want' })).toHaveTextContent("Caring for people's health")
    api.unmount()
    expect(api.calls.filter((call) => call.startsWith('PUT'))).toEqual([])
  })

  it('removes an entry, or what the student brings, through the student’s own picture, with Undo', async () => {
    const api = open({ 'GET /api/picture': [reply(200, PICTURE), reply(200, PICTURE)], 'DELETE /api/picture/9': reply(204) })
    const user = userEvent.setup()

    const removes = await screen.findAllByRole('button', { name: 'Remove' })
    await user.click(removes[removes.length - 1])
    // T-11: it goes at once with Undo; the request is held until the notice closes or the student leaves the screen
    expect(screen.getByRole('status')).toHaveTextContent(REMOVED)
    expect(api.calls).not.toContain('DELETE /api/picture/9')
    api.unmount()
    await waitFor(() => expect(api.calls).toContain('DELETE /api/picture/9'))
    expect(api.unexpected).toEqual([])
  })

  it('adds a kind of work from a sheet of the kinds it does not have yet, nothing typed, to the tab it is on', async () => {
    const api = open({
      'GET /api/picture': [reply(200, PICTURE), reply(200, { ...PICTURE, wanted: [...PICTURE.wanted, CREATED], available: [PICTURE.available[1]] })],
      'POST /api/picture': reply(201, CREATED),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Add' }))
    const sheet = await screen.findByRole('dialog', { name: 'Add work you want' })
    // only the kinds the student does not already have, with a sentence each, and no text field
    expect(within(sheet).queryByRole('textbox')).not.toBeInTheDocument()
    expect(within(sheet).getAllByRole('button', { name: /^(Working outdoors|Working with computers and software)/ })).toHaveLength(2)
    expect(within(sheet).queryByText("Caring for people's health")).not.toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: /Working outdoors/ }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(api.bodyOf('POST /api/picture')).toEqual({ kind: 'outdoors', direction: 'for' })
    expect(within(await screen.findByRole('list', { name: 'Work you want' })).getByText('Working outdoors')).toBeInTheDocument()
    expect(screen.getByText('Changed by you')).toBeInTheDocument()

    // on the other tab the same sheet adds work to avoid
    await user.click(screen.getByRole('tab', { name: 'I would avoid' }))
    await user.click(screen.getByRole('button', { name: 'Add' }))
    expect(await screen.findByRole('dialog', { name: 'Add work you would avoid' })).toBeInTheDocument()
  })

  it('says the server’s own words when a kind cannot be added, and leaves the sheet open', async () => {
    open({
      'GET /api/picture': reply(200, PICTURE),
      'POST /api/picture': reply(409, { status: 409, detail: 'You already have this kind of work in your lists. Change it there.' }),
    })
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Add' }))
    const sheet = await screen.findByRole('dialog')
    await user.click(within(sheet).getByRole('button', { name: /Working outdoors/ }))
    expect(await within(sheet).findByRole('alert')).toHaveTextContent('You already have this kind of work in your lists.')
  })

  it('says when nothing is known yet, and when something saved is still being read', async () => {
    open({ 'GET /api/picture': reply(200, { wanted: [], avoided: [], brings: [], reading: true }) })

    expect(await screen.findByText(PICTURE_EMPTY)).toBeInTheDocument()
    expect(screen.getByText(PICTURE_READING)).toBeInTheDocument()
  })
})
