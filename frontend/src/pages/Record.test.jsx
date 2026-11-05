import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { fileInputOf, reply, stubApi } from '../test/helpers.js'
import { DETAILS_KEY, detailsBody } from './CvVersion.jsx'
import { DELETE_VERSION, DELETE_VERSION_TITLE, DELETE_VERSION_WARNING, ENTRY_DELETED, NOTICE, RECORD_HEADING } from '../recordText.js'
import { UNDO } from '../components/UndoNotice.jsx'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-11-04T10:00:00Z'

const PROJECT = {
  id: 7,
  kind: 'project',
  title: 'Budget absorption dashboard',
  organisation: null,
  start: null,
  end: null,
  lines: ['Built a Power BI dashboard of county budget absorption'],
  link: null,
  status: 'suggested',
  source: 'coaching',
  requirement: 'Power BI',
  createdAt: at,
  updatedAt: at,
}
const EDUCATION = {
  id: 3,
  kind: 'education',
  title: 'BSc Statistics',
  organisation: 'Strathmore University',
  start: '2023',
  end: '2027',
  lines: [],
  link: null,
  status: null,
  source: 'form',
  requirement: null,
  createdAt: at,
  updatedAt: at,
}

let api

function open(entry, routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/record': reply(200, {
      entries: [EDUCATION, PROJECT],
      stories: [],
      maxEntries: 60,
    }),
    'GET /api/cv-versions': reply(200, []),
    'GET /api/job-descriptions': reply(200, []),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <App />
    </MemoryRouter>,
  )
}

beforeEach(() => window.localStorage.clear())
afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('My record and CV (FR-13)', () => {
  it('divides an uploaded CV into entries and saves none until Keep is pressed', async () => {
    const user = userEvent.setup()
    let kept = null
    open('/cv-coaching/record', {
      'POST /api/record/split': reply(200, {
        entries: [
          {
            kind: 'work',
            title: 'Data intern',
            organisation: 'KNBS',
            start: 'May 2025',
            end: 'Aug 2025',
            lines: ['Cleaned survey data in R'],
            status: null,
          },
        ],
      }),
      'POST /api/record/entries': (init) => {
        kept = JSON.parse(init.body)
        return reply(201, { ...kept, id: 9 })
      },
    })
    await screen.findByRole('button', { name: 'Choose a CV to divide' })
    const input = fileInputOf('from-cv-file')
    await user.upload(input, new File(['%PDF-1.4'], 'cv.pdf', { type: 'application/pdf' }))
    await screen.findByText('Entries found in your CV')
    expect(screen.getByText('Data intern, KNBS')).toBeInTheDocument()
    expect(api.calls.filter((call) => call === 'POST /api/record/entries')).toEqual([])
    await user.click(screen.getByRole('button', { name: 'Keep' }))
    await screen.findByText('Kept')
    expect(kept).toMatchObject({
      kind: 'work',
      title: 'Data intern',
      source: 'cv',
    })
  })

  it('keeps an entry once when Keep is pressed twice before the reply (T-25, IX-05)', async () => {
    const user = userEvent.setup()
    let answer
    open('/cv-coaching/record', {
      'POST /api/record/split': reply(200, {
        entries: [{ kind: 'skill', title: 'R', organisation: null, start: null, end: null, lines: [], status: null }],
      }),
      'POST /api/record/entries': () => new Promise((resolve) => (answer = resolve)),
    })
    await screen.findByRole('button', { name: 'Choose a CV to divide' })
    await user.upload(fileInputOf('from-cv-file'), new File(['%PDF-1.4'], 'cv.pdf', { type: 'application/pdf' }))
    await screen.findByText('Entries found in your CV')

    const keep = screen.getByRole('button', { name: 'Keep' })
    await user.click(keep)
    expect(keep).toHaveAttribute('aria-busy', 'true')
    await user.click(keep)
    expect(api.count('POST /api/record/entries')).toBe(1)

    answer(reply(201, { id: 9, kind: 'skill', title: 'R' }))
    await screen.findByText('Kept')
    expect(api.count('POST /api/record/entries')).toBe(1)
  })

  it('shows a story as a filled-in form, saved only on Save, from the story', async () => {
    const user = userEvent.setup()
    let saved = null
    open('/cv-coaching/record', {
      'GET /api/record': reply(200, {
        entries: [],
        stories: [{ memoryId: 4, text: 'Led the hostel clean-water drive' }],
        maxEntries: 60,
      }),
      'POST /api/record/entries': (init) => {
        saved = JSON.parse(init.body)
        return reply(201, { ...saved, id: 10 })
      },
    })
    await user.click(await screen.findByRole('button', { name: 'Add to my record' }))
    const form = screen.getByRole('form', { name: 'Add an entry' })
    expect(within(form).getByLabelText('What you did')).toHaveValue('Led the hostel clean-water drive')
    expect(saved).toBeNull()
    await user.type(within(form).getByLabelText('Title'), 'Clean-water drive')
    await user.click(within(form).getByRole('button', { name: 'Save' }))
    await waitFor(() =>
      expect(saved).toMatchObject({
        title: 'Clean-water drive',
        source: 'story',
      }),
    )
    expect(saved.lines).toEqual(['Led the hostel clean-water drive'])
  })

  it('shows the notice beside a version that holds a project not built, and keeps the details in this browser only', async () => {
    const user = userEvent.setup()
    let body = null
    open('/cv-coaching/cv/5', {
      'GET /api/cv-versions/5': reply(200, {
        version: {
          id: 5,
          name: 'CV for Treasury trainee',
          jobDescriptionId: null,
          jobTitle: null,
          profile: null,
          entries: [3, 7],
          wording: {},
          createdAt: at,
          updatedAt: at,
        },
        entries: [EDUCATION, PROJECT],
        notBuilt: [{ id: 7, title: PROJECT.title, status: 'suggested' }],
      }),
      'POST /api/cv-versions/5/file?format=pdf': (init) => {
        body = JSON.parse(init.body)
        return { status: 200, body: 'pdf' }
      },
    })
    expect(await screen.findByText(NOTICE)).toBeInTheDocument()
    expect(screen.getByText(/Not built yet: Budget absorption dashboard/)).toBeInTheDocument()
    globalThis.URL.createObjectURL = () => 'blob:cv'
    globalThis.URL.revokeObjectURL = () => {}
    await user.type(screen.getByLabelText('Your name'), 'Amina Otieno')
    await user.type(screen.getByLabelText('Email'), 'amina@example.com')
    await user.click(screen.getByRole('button', { name: 'Download PDF' }))
    await waitFor(() => expect(body).not.toBeNull())
    expect(body).toEqual({
      name: 'Amina Otieno',
      contact: ['amina@example.com'],
      referees: [],
    })
    expect(JSON.parse(window.localStorage.getItem(DETAILS_KEY)).name).toBe('Amina Otieno')
    // nothing else went to the server with the name: no save of the version, no other request
    expect(api.calls.filter((call) => call.startsWith('PUT') || call.startsWith('POST /api/record'))).toEqual([])
    await user.click(
      screen.getByRole('button', {
        name: 'Forget these details on this device',
      }),
    )
    expect(window.localStorage.getItem(DETAILS_KEY)).toBeNull()
  })

  it('sends typed referees, and none when "Available on request" is chosen', () => {
    const base = {
      name: ' A ',
      phone: '',
      email: '',
      town: 'Nairobi',
      link: '',
      onRequest: true,
      referees: [{ name: 'Dr K', role: 'Lecturer', contact: '' }, {}],
    }
    expect(detailsBody(base)).toEqual({
      name: 'A',
      contact: ['Nairobi'],
      referees: [],
    })
    expect(detailsBody({ ...base, onRequest: false }).referees).toEqual([['Dr K', 'Lecturer']])
  })


  it('deletes an entry at once with Undo, and sends the request only when the student leaves the screen (T-11)', async () => {
    const user = userEvent.setup()
    const view = open('/cv-coaching/record', { 'DELETE /api/record/entries/3': reply(204) })
    const entries = await screen.findByRole('region', { name: RECORD_HEADING })
    await within(entries).findByText(/BSc Statistics/)

    await user.click(within(entries).getAllByRole('button', { name: 'Delete' })[0])
    expect(within(entries).queryByText(/BSc Statistics/)).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(ENTRY_DELETED)
    await user.click(screen.getByRole('button', { name: UNDO }))
    expect(within(entries).getByText(/BSc Statistics/)).toBeInTheDocument()
    expect(api.count('DELETE /api/record/entries/3')).toBe(0)

    await user.click(within(entries).getAllByRole('button', { name: 'Delete' })[0])
    view.unmount()
    await waitFor(() => expect(api.count('DELETE /api/record/entries/3')).toBe(1))
  })

  it('asks in a sheet before a whole CV is deleted, and deletes it only on the red button (T-11)', async () => {
    const user = userEvent.setup()
    open('/cv-coaching/cv/5', {
      'GET /api/cv-versions/5': reply(200, {
        version: { id: 5, name: 'CV for Treasury trainee', jobDescriptionId: null, jobTitle: null, profile: null, entries: [3],
          wording: {}, createdAt: at, updatedAt: at },
        entries: [EDUCATION],
        notBuilt: [],
      }),
      'DELETE /api/cv-versions/5': reply(204),
    })
    await user.click(await screen.findByRole('button', { name: DELETE_VERSION }))
    const sheet = screen.getByRole('dialog', { name: DELETE_VERSION_TITLE })
    expect(within(sheet).getByText(DELETE_VERSION_WARNING)).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'Cancel' }))
    expect(api.count('DELETE /api/cv-versions/5')).toBe(0)

    await user.click(screen.getByRole('button', { name: DELETE_VERSION }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: DELETE_VERSION }))
    await waitFor(() => expect(api.count('DELETE /api/cv-versions/5')).toBe(1))
    expect(await screen.findByRole('heading', { level: 1, name: RECORD_HEADING })).toBeInTheDocument()
  })
})
