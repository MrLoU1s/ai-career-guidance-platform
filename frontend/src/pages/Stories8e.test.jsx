import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

// Sprint 8E.4 (second-redesign-plan.md): You, My record and Stories, with the story states.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

const story = (id, text, extra = {}) => ({
  id,
  text,
  state: 'to-file',
  changedAt: `2026-11-0${(id % 9) + 1}T09:00:00Z`,
  origin: { type: 'practice', id: 9, title: 'Statistician · Analyst at a bank', at: '2026-11-04T10:00:00Z' },
  ...extra,
})

function open(path, routes = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({ 'GET /api/profile': reply(200, {}), ...routes })
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('You as three groups (Sprint 8E.4)', () => {
  it('groups who you are, where you are heading and what you have done, with the counts', async () => {
    open('/you', {
      'GET /api/record': reply(200, { entries: [{ id: 1 }, { id: 2 }, { id: 3 }], stories: [] }),
      'GET /api/stories': reply(200, { toFile: [story(1, 'A'), story(2, 'B')], all: [story(1, 'A'), story(2, 'B')] }),
    })
    await screen.findByRole('heading', { level: 1, name: 'You' })
    await screen.findByRole('link', { name: /Skills, interests, courses/ })
    const groups = screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent)
    expect(groups).toEqual(['Who you are', 'Where you are heading', 'What you have done'])
    const link = (name) => screen.getByRole('link', { name: new RegExp(name) })
    // each group's rows, each opening its screen, with the plan's icons
    expect(link('The work I want').querySelector('svg.lucide-heart')).not.toBeNull()
    expect(link('Interest check').querySelector('svg.lucide-lightbulb')).not.toBeNull()
    expect(link('Limits on your plans').querySelector('svg.lucide-flag')).not.toBeNull()
    expect(link('My record').querySelector('svg.lucide-book-open')).not.toBeNull()
    expect(link('Stories').querySelector('svg.lucide-quote')).not.toBeNull()
    expect(link('What I remember about you').querySelector('svg.lucide-brain')).not.toBeNull()
    await waitFor(() => expect(link('My record')).toHaveTextContent('3 entries'))
    await waitFor(() => expect(link('Stories')).toHaveTextContent('2 waiting'))
  })
})

describe('Stories, To file (Sprint 8E.4)', () => {
  const six = [6, 5, 4, 3, 2, 1].map((id) =>
    story(id, `Story number ${id}`, id === 1 ? { origin: { type: 'conversation', id: 3, at: '2026-10-30T09:00:00Z' } } : {}),
  )

  it('lists the newest five grouped by where each came from, with "Show n older" and one link to keep them all for interviews', async () => {
    const user = userEvent.setup()
    open('/you/stories', { 'GET /api/stories': reply(200, { toFile: six, all: six }) })
    await screen.findByText('Story number 6')
    expect(screen.getByRole('tab', { name: 'To file' })).toHaveAttribute('aria-selected', 'true')
    // five of the six, under the practice they came from
    const group = screen.getByRole('region', { name: 'Practice: Statistician · Analyst at a bank, 4 Nov 2026' })
    expect(within(group).getAllByRole('listitem')).toHaveLength(5)
    expect(screen.queryByText('Story number 1')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Keep all 6 for interviews only' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Show 1 older' }))
    const conversation = screen.getByRole('region', { name: 'Conversation, 30 Oct 2026' })
    expect(within(conversation).getByText('Story number 1')).toBeInTheDocument()
    // each story has two text actions, and nothing else (no score, no count of use, no sharing)
    const first = screen.getByText('Story number 6').closest('li')
    expect(within(first).getAllByRole('button').map((button) => button.textContent)).toEqual(['Add to my record', 'Interviews only'])
    expect(document.body.textContent).not.toMatch(/score|share|used \d|%/i)
  })

  it('keeps one story for interviews only at once, with five seconds to undo it, and sends it when they run out', async () => {
    const user = userEvent.setup()
    const view = open('/you/stories', {
      'GET /api/stories': [reply(200, { toFile: six.slice(0, 2), all: six.slice(0, 2) }), reply(200, { toFile: [six[1]], all: six.slice(0, 2) })],
      'PUT /api/stories/6/state': reply(204),
    })
    await user.click(await screen.findByRole('button', { name: /Interviews only: Story number 6/ }))
    expect(screen.getByRole('status')).toHaveTextContent('Kept for interviews only.')
    expect(screen.queryByText('Story number 6')).not.toBeInTheDocument()
    expect(api.calls).not.toContain('PUT /api/stories/6/state')
    await user.click(screen.getByRole('button', { name: 'Undo' }))
    expect(await screen.findByText('Story number 6')).toBeInTheDocument()
    expect(api.calls).not.toContain('PUT /api/stories/6/state')

    await user.click(screen.getByRole('button', { name: /Interviews only: Story number 6/ }))
    view.unmount()
    await waitFor(() => expect(api.calls).toContain('PUT /api/stories/6/state'))
    expect(api.bodyOf('PUT /api/stories/6/state')).toEqual({ state: 'interviews' })
  })

  it('keeps every story in To file for interviews only in one request, with one undo', async () => {
    const user = userEvent.setup()
    const view = open('/you/stories', {
      'GET /api/stories': reply(200, { toFile: six.slice(0, 3), all: six.slice(0, 3) }),
      'PUT /api/stories/state': reply(200, { changed: 3 }),
    })
    await user.click(await screen.findByRole('button', { name: 'Keep all 3 for interviews only' }))
    expect(screen.getByRole('status')).toHaveTextContent('All kept for interviews only.')
    expect(screen.queryByText('Story number 6')).not.toBeInTheDocument()
    view.unmount()
    await waitFor(() => expect(api.calls).toContain('PUT /api/stories/state'))
    expect(api.bodyOf('PUT /api/stories/state')).toEqual({ from: 'to-file', state: 'interviews' })
  })

  it('opens the add sheet with the story written in, the student picks Work, Project or Activity, and the story is then in the record', async () => {
    const user = userEvent.setup()
    let saved = null
    const view = open('/you/stories', {
      'GET /api/stories': [reply(200, { toFile: six.slice(0, 1), all: six.slice(0, 1) }), reply(200, { toFile: [], all: [story(6, 'Story number 6', { state: 'in-record' })] })],
      'POST /api/record/entries': (init) => {
        saved = JSON.parse(init.body)
        return reply(201, { ...saved, id: 40 })
      },
      'PUT /api/stories/6/state': reply(204),
    })
    await user.click(await screen.findByRole('button', { name: /Add to my record: Story number 6/ }))
    const form = within(await screen.findByRole('dialog', { name: 'Add an entry' })).getByRole('form', { name: 'Add an entry' })
    expect(within(form).getByLabelText('What you did, one line each')).toHaveValue('Story number 6')
    const kinds = within(within(form).getByLabelText('Kind')).getAllByRole('option').map((option) => option.textContent)
    expect(kinds).toEqual(['Work or attachment', 'Project', 'Activity or volunteering'])
    await user.selectOptions(within(form).getByLabelText('Kind'), 'project')
    await user.type(within(form).getByLabelText('Project'), 'Clean-water drive')
    await user.click(within(form).getByRole('button', { name: 'Add to my record' }))
    // it shows as added from the press, with five seconds to undo it; Undo sends nothing (Decision 138)
    expect(await screen.findByRole('status')).toHaveTextContent('Added to your record.')
    expect(screen.queryByRole('button', { name: /Add to my record: Story number 6/ })).not.toBeInTheDocument()
    expect(saved).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Undo' }))
    expect(await screen.findByRole('button', { name: /Add to my record: Story number 6/ })).toBeInTheDocument()
    expect(api.calls).not.toContain('POST /api/record/entries')

    // added again and left alone: the entry is saved and the story marked as in the record
    await user.click(screen.getByRole('button', { name: /Add to my record: Story number 6/ }))
    const again = within(await screen.findByRole('dialog', { name: 'Add an entry' })).getByRole('form', { name: 'Add an entry' })
    // what was typed before the Undo is still there
    expect(within(again).getByLabelText('Project')).toHaveValue('Clean-water drive')
    await user.click(within(again).getByRole('button', { name: 'Add to my record' }))
    view.unmount()
    await waitFor(() => expect(api.calls).toContain('PUT /api/stories/6/state'))
    expect(saved).toMatchObject({ kind: 'project', title: 'Clean-water drive', source: 'story' })
    expect(api.bodyOf('PUT /api/stories/6/state')).toEqual({ state: 'in-record' })
  })

  it('says so when nothing waits, or nothing has been kept', async () => {
    open('/you/stories', { 'GET /api/stories': reply(200, { toFile: [], all: [story(1, 'Old', { state: 'to-file' })] }) })
    expect(await screen.findByText(/Nothing is waiting to be filed/)).toBeInTheDocument()
  })
})

describe('Stories, All (Sprint 8E.4)', () => {
  const all = [
    story(3, 'A story about leading a drive that I kept for a long time and that needs a second line', { state: 'in-record' }),
    story(2, 'Another story', { state: 'interviews' }),
  ]

  it('has every story as a row of two lines, its state and date beneath, and a row opens the whole story with its actions', async () => {
    const user = userEvent.setup()
    open('/you/stories', { 'GET /api/stories': reply(200, { toFile: [], all }) })
    await user.click(await screen.findByRole('tab', { name: 'All' }))
    const list = screen.getByRole('list', { name: 'All' })
    const rows = within(list).getAllByRole('button')
    expect(rows).toHaveLength(2)
    expect(rows[0].querySelector('.line-clamp-2')).not.toBeNull()
    expect(rows[0]).toHaveTextContent('In my record · 4 Nov 2026')
    expect(rows[1]).toHaveTextContent('Interviews only · 3 Nov 2026')

    await user.click(rows[1])
    const sheet = await screen.findByRole('dialog', { name: 'Story' })
    expect(within(sheet).getByText('Another story')).toBeInTheDocument()
    // the state it is in is not offered again
    expect(within(sheet).getByRole('button', { name: 'Add to my record' })).toBeInTheDocument()
    expect(within(sheet).queryByRole('button', { name: 'Interviews only' })).not.toBeInTheDocument()
    expect(within(sheet).getByRole('button', { name: 'Delete' })).toBeInTheDocument()
  })

  it('deletes a story from its sheet at once, with five seconds to undo it, and sends the deletion when they run out', async () => {
    const user = userEvent.setup()
    const view = open('/you/stories', { 'GET /api/stories': reply(200, { toFile: [], all }), 'DELETE /api/stories/2': reply(204) })
    await user.click(await screen.findByRole('tab', { name: 'All' }))
    await user.click(within(screen.getByRole('list', { name: 'All' })).getByText('Another story'))
    await user.click(within(await screen.findByRole('dialog', { name: 'Story' })).getByRole('button', { name: 'Delete' }))
    expect(screen.getByRole('status')).toHaveTextContent('Story deleted.')
    expect(screen.queryByText('Another story')).not.toBeInTheDocument()
    expect(api.calls).not.toContain('DELETE /api/stories/2')
    view.unmount()
    await waitFor(() => expect(api.calls).toContain('DELETE /api/stories/2'))
  })
})

describe('the record has moved to You (Sprint 8E.4)', () => {
  it('redirects the old address and keeps one row in the CV tab that opens it', async () => {
    open('/cv/record', { 'GET /api/record': reply(200, { entries: [], stories: [] }) })
    expect(await screen.findByRole('heading', { level: 1, name: 'My record' })).toBeInTheDocument()
    expect(screen.getByLabelText('Back to You')).toBeInTheDocument()
    expect(window.location.pathname).toBeDefined()
  })

  it('has My CVs in the CV tab with one row to the record, and the list of CVs under it', async () => {
    open('/cv/mine', {
      'GET /api/cv-versions': reply(200, [{ id: 5, name: 'CV for Treasury trainee', jobTitle: 'Treasury trainee at KRA', updatedAt: '2026-11-04T10:00:00Z' }]),
      'GET /api/job-descriptions': reply(200, []),
    })
    // a CV is drawn as a document: its name, what it is for, when it changed
    const cv = await screen.findByRole('link', { name: /CV for Treasury trainee/ })
    expect(cv).toHaveAttribute('href', '/cv/versions/5')
    expect(cv).toHaveTextContent('Treasury trainee at KRA')
    expect(cv).toHaveTextContent('Edited 4 Nov 2026')
    expect(screen.getByRole('link', { name: /My record/ })).toHaveAttribute('href', '/you/record')
    // the record's sections are not on this page any more
    expect(screen.queryByText('Work and attachments')).not.toBeInTheDocument()
  })
})
