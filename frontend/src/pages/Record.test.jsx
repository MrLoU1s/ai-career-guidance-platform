import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { fileInputOf, reply, stubApi } from '../test/helpers.js'
import { DETAILS_KEY, cvFileName, detailsBody } from './CvVersion.jsx'
import { DELETE_VERSION, DELETE_VERSION_TITLE, DELETE_VERSION_WARNING, ENTRY_DELETED, NOTICE, PREVIEW_HEADING, RECORD_ENTRIES_HEADING } from '../recordText.js'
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

function open(entry, routes, state) {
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
    <MemoryRouter initialEntries={[state ? { pathname: entry, state } : entry]}>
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
    open('/you/record', {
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
    open('/you/record', {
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

  it('keeps every proposed entry with "Keep all", once each, and a single leftover entry has only its own Keep (T-09)', async () => {
    const user = userEvent.setup()
    const entry = (title) => ({ kind: 'skill', title, organisation: null, start: null, end: null, lines: [], status: null })
    const sent = []
    open('/you/record', {
      'POST /api/record/split': reply(200, { entries: [entry('R'), entry('SQL'), entry('Excel')] }),
      'POST /api/record/entries': (init) => {
        sent.push(JSON.parse(init.body).title)
        return reply(201, { id: 9 + sent.length, kind: 'skill', title: sent.at(-1) })
      },
    })
    await screen.findByRole('button', { name: 'Choose a CV to divide' })
    await user.upload(fileInputOf('from-cv-file'), new File(['%PDF-1.4'], 'cv.pdf', { type: 'application/pdf' }))
    await screen.findByText('Entries found in your CV')

    // one is kept by hand first; "Keep all" then keeps the other two, and not the first again
    await user.click(screen.getAllByRole('button', { name: 'Keep' })[0])
    await waitFor(() => expect(sent).toEqual(['R']))
    await user.click(screen.getByRole('button', { name: 'Keep all' }))
    await waitFor(() => expect(sent).toEqual(['R', 'SQL', 'Excel']))
    expect(screen.getAllByText('Kept')).toHaveLength(3)
    expect(screen.queryByRole('button', { name: 'Keep all' })).not.toBeInTheDocument()
  })

  it('shows the notice beside a version that holds a project not built, and keeps the details in this browser only', async () => {
    const user = userEvent.setup()
    let body = null
    open('/cv/versions/5', {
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
    // the contact details are a section of the builder (Sprint 8E.7), kept in this browser only
    await user.click(await screen.findByRole('button', { name: /^Contact details/ }))
    await user.type(screen.getByLabelText('Your name'), 'Amina Otieno')
    await user.type(screen.getByLabelText('Email'), 'amina@example.com')
    // the download is the last part of the CV, one at a time (T-09)
    await user.click(screen.getByRole('tab', { name: 'Download' }))
    expect(await screen.findByText(NOTICE)).toBeInTheDocument()
    expect(screen.getByText(/Not built yet: Budget absorption dashboard/)).toBeInTheDocument()
    globalThis.URL.createObjectURL = () => 'blob:cv'
    globalThis.URL.revokeObjectURL = () => {}
    // T-30: the file is named from what was typed and the CV's own name, on the device
    const named = []
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function click() {
      named.push(this.download)
    })
    await user.click(screen.getByRole('button', { name: 'Download as PDF' }))
    await waitFor(() => expect(body).not.toBeNull())
    expect(body).toEqual({
      name: 'Amina Otieno',
      contact: ['amina@example.com'],
      referees: [],
    })
    expect(JSON.parse(window.localStorage.getItem(DETAILS_KEY)).name).toBe('Amina Otieno')
    expect(named).toEqual(['Amina Otieno CV, CV for Treasury trainee.pdf'])
    // nothing else went to the server with the name: no save of the version, no other request
    expect(api.calls.filter((call) => call.startsWith('PUT') || call.startsWith('POST /api/record'))).toEqual([])
    await user.click(screen.getByRole('tab', { name: 'Contents' }))
    await user.click(
      screen.getByRole('button', {
        name: 'Forget these details on this device',
      }),
    )
    expect(JSON.parse(window.localStorage.getItem(DETAILS_KEY) ?? '{"name":""}').name).toBe('')
  })

  it('shows a CV as Contents, Preview, Check and Download, one at a time, and keeps what was typed when the part changes (T-09)', async () => {
    const user = userEvent.setup()
    open('/cv/versions/5', {
      'GET /api/cv-versions/5': reply(200, {
        version: { id: 5, name: 'CV for Treasury trainee', jobDescriptionId: null, jobTitle: null, profile: null, entries: [3],
          wording: {}, createdAt: at, updatedAt: at },
        entries: [EDUCATION],
        notBuilt: [],
      }),
    })
    const tabs = await screen.findByRole('tablist', { name: 'Parts of this CV' })
    expect(within(tabs).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Contents', 'Preview', 'Check', 'Download'])
    // it opens on the contents: the details and the entries, and nothing of the other two
    expect(within(tabs).getByRole('tab', { name: 'Contents' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByRole('tabpanel')).toHaveAccessibleName('Contents')
    await user.click(screen.getByRole('button', { name: /^Profile statement/ }))
    expect(screen.getByRole('textbox', { name: /Profile statement/ })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: PREVIEW_HEADING })).not.toBeInTheDocument()

    await user.type(screen.getByRole('textbox', { name: /Profile statement/ }), 'A statistics graduate.')
    await user.click(within(tabs).getByRole('tab', { name: 'Preview' }))
    expect(screen.getByRole('heading', { name: PREVIEW_HEADING })).toBeInTheDocument()
    // the preview shows what was typed in the other part, saved or not
    expect(screen.getByText('A statistics graduate.')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: /Profile statement/ })).not.toBeInTheDocument()

    await user.click(within(tabs).getByRole('tab', { name: 'Download' }))
    expect(screen.getByRole('button', { name: 'Download as PDF' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: PREVIEW_HEADING })).not.toBeInTheDocument()
    await user.click(within(tabs).getByRole('tab', { name: 'Contents' }))
    expect(screen.getByRole('textbox', { name: /Profile statement/ })).toHaveValue('A statistics graduate.')
  })

  it('labels the contact fields, with the kind of keyboard each needs, and each referee\'s fields in plain view (T-14, W-04, IX-26)', async () => {
    const user = userEvent.setup()
    open('/cv/versions/5', {
      'GET /api/cv-versions/5': reply(200, {
        version: { id: 5, name: 'CV for Treasury trainee', jobDescriptionId: null, jobTitle: null, profile: null, entries: [3],
          wording: {}, createdAt: at, updatedAt: at },
        entries: [EDUCATION],
        notBuilt: [],
      }),
    })
    await user.click(await screen.findByRole('button', { name: /^Contact details/ }))
    expect(screen.getByLabelText('Phone')).toHaveAttribute('type', 'tel')
    expect(screen.getByLabelText('Email')).toHaveAttribute('type', 'email')
    expect(screen.getByLabelText(/A link/)).toHaveAttribute('type', 'url')
    await user.click(screen.getByRole('button', { name: /^Referees/ }))
    await user.click(screen.getByRole('radio', { name: 'Name them' }))
    // two referees, each a group with its three fields labelled, none a placeholder
    const first = screen.getByRole('group', { name: 'Referee 1' })
    expect(within(first).getByLabelText('Referee’s name')).not.toHaveAttribute('placeholder')
    expect(within(first).getByLabelText('Role and organisation')).toBeInTheDocument()
    expect(within(first).getByLabelText('Phone or email')).toBeInTheDocument()
    expect(screen.getByRole('group', { name: 'Referee 2' })).toBeInTheDocument()
  })

  it('names a downloaded file from the name typed and the CV\'s own name, without the characters a file name cannot hold (T-30)', () => {
    expect(cvFileName('Wanjiru Kamau', 'Graduate Data Analyst', 'pdf')).toBe('Wanjiru Kamau CV, Graduate Data Analyst.pdf')
    expect(cvFileName('  Wanjiru   Kamau ', 'Data: analyst / junior?', 'docx')).toBe('Wanjiru Kamau CV, Data analyst junior.docx')
    expect(cvFileName('Wanjiru Kamau', '', 'pdf')).toBe('Wanjiru Kamau CV.pdf')
    expect(cvFileName('', '', 'pdf')).toBe('CV.pdf')
    expect(cvFileName('A'.repeat(200), 'B', 'pdf').length).toBeLessThanOrEqual(124)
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


  it('shows the record as one grouped list with a count each, and a section opens in place, as many as the student likes (Sprint 8E.4)', async () => {
    const user = userEvent.setup()
    open('/you/record')
    const entries = await screen.findByRole('region', { name: RECORD_ENTRIES_HEADING })
    const rows = within(entries).getAllByRole('button', { expanded: false })
    expect(rows.map((row) => row.textContent)).toEqual([
      'Education1 entry',
      'Work and attachments0 entries',
      'Projects1 entry',
      'Activities and volunteering0 entries',
      'Certifications0 entries',
      'Skills0 entries',
    ])
    // nothing is open to begin with; a press opens a section where it is, its entries with their quiet line and a pencil each
    expect(within(entries).queryByText('BSc Statistics')).not.toBeInTheDocument()
    await user.click(within(entries).getByRole('button', { name: /^Education/ }))
    const education = within(entries).getByRole('region', { name: 'Education' })
    expect(within(education).getByText('BSc Statistics')).toBeInTheDocument()
    expect(within(education).getByText('Strathmore University · 2023 – 2027')).toBeInTheDocument()
    await user.click(within(entries).getByRole('button', { name: /^Projects/ }))
    // the two are open together, and a project shows where it stands; only the student changes that
    expect(within(entries).getByRole('region', { name: 'Education' })).toBeInTheDocument()
    expect(within(entries).getByText('Suggested (not started)')).toBeInTheDocument()
    expect(within(entries).getByText('1 point')).toBeInTheDocument()
    // pressing an open section closes it
    await user.click(within(entries).getByRole('button', { name: /^Projects/ }))
    expect(within(entries).queryByRole('region', { name: 'Projects' })).not.toBeInTheDocument()
  })

  it("edits an entry in its sheet with the section's own two fields, Dates and one line each: it saves itself a moment after a change, with no Save button", async () => {
    const user = userEvent.setup()
    let sent = null
    open('/you/record', {
      'PUT /api/record/entries/3': (init) => {
        sent = JSON.parse(init.body)
        return reply(200, { ...EDUCATION, ...sent })
      },
    })
    await user.click(await screen.findByRole('button', { name: /^Education/ }))
    await user.click(await screen.findByRole('button', { name: 'Edit BSc Statistics' }))
    const sheet = screen.getByRole('dialog', { name: 'Edit the entry' })
    const form = within(sheet).getByRole('form', { name: 'Edit the entry' })
    // education's two fields, then Dates, then what was done, a line each
    expect(within(form).getByLabelText('Qualification')).toHaveValue('BSc Statistics')
    expect(within(form).getByLabelText('School')).toHaveValue('Strathmore University')
    expect(within(form).getByRole('group', { name: 'Dates' })).toBeInTheDocument()
    expect(within(form).getByLabelText('From')).toHaveValue('2023')
    expect(within(form).getByLabelText('What you did, one line each')).toBeInTheDocument()
    expect(within(form).queryByLabelText('Kind')).not.toBeInTheDocument()
    expect(sent).toBeNull()
    await user.clear(within(form).getByLabelText('Qualification'))
    await user.type(within(form).getByLabelText('Qualification'), 'BSc Actuarial Science')
    await user.type(within(form).getByLabelText('Where'), 'Nairobi')
    // no Save button (the plan's rule 3): the entry saves itself, says so, and Done closes the sheet
    expect(within(form).queryByRole('button', { name: /^Save/ })).not.toBeInTheDocument()
    await waitFor(() => expect(sent).toMatchObject({ title: 'BSc Actuarial Science', kind: 'education', location: 'Nairobi' }), { timeout: 4000 })
    expect(await within(form).findByText('Saved.')).toBeInTheDocument()
    await user.click(within(form).getByRole('button', { name: 'Done' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('adds from the open section with its kind already chosen, added only on the press', async () => {
    const user = userEvent.setup()
    let saved = null
    open('/you/record', {
      'POST /api/record/entries': (init) => {
        saved = JSON.parse(init.body)
        return reply(201, { ...saved, id: 11 })
      },
    })
    const entries = await screen.findByRole('region', { name: RECORD_ENTRIES_HEADING })
    await user.click(within(entries).getByRole('button', { name: /^Skills/ }))
    expect(within(entries).getByText('Nothing here yet. Add your first skill.')).toBeInTheDocument()
    await user.click(within(entries).getByRole('button', { name: 'Add a skill' }))
    const form = within(screen.getByRole('dialog', { name: 'Add an entry' })).getByRole('form', { name: 'Add an entry' })
    // a skill has only its name: no organisation, dates or lines
    expect(within(form).queryByLabelText('Kind')).not.toBeInTheDocument()
    expect(within(form).queryByRole('group', { name: 'Dates' })).not.toBeInTheDocument()
    expect(saved).toBeNull()
    await user.type(within(form).getByLabelText('Skill'), 'Python')
    await user.click(within(form).getByRole('button', { name: 'Add to my record' }))
    await waitFor(() => expect(saved).toMatchObject({ kind: 'skill', title: 'Python', source: 'form' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it("deletes from the entry's sheet: it asks once there, then the entry goes at once with Undo, and the request is sent only when the student leaves the screen (T-11)", async () => {
    const user = userEvent.setup()
    const view = open('/you/record', { 'DELETE /api/record/entries/3': reply(204) })
    const entries = await screen.findByRole('region', { name: RECORD_ENTRIES_HEADING })
    await user.click(await within(entries).findByRole('button', { name: /^Education/ }))
    await within(entries).findByText('BSc Statistics')
    // no entry carries a delete button of its own: delete lives in the sheet
    expect(within(entries).queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument()

    await user.click(within(entries).getByRole('button', { name: 'Edit BSc Statistics' }))
    const sheet = screen.getByRole('dialog', { name: 'Edit the entry' })
    await user.click(within(sheet).getByRole('button', { name: 'Delete' }))
    expect(within(sheet).getByText('Delete “BSc Statistics”? You can undo it for a few seconds afterwards.')).toBeInTheDocument()
    // Keep it is the first of the pair and takes the question back; the second is the quiet clay Delete
    await user.click(within(within(sheet).getByRole('group', { name: 'Delete' })).getByRole('button', { name: 'Keep it' }))
    expect(within(sheet).queryByText(/You can undo it/)).not.toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'Delete' }))
    await user.click(within(within(sheet).getByRole('group', { name: 'Delete' })).getByRole('button', { name: 'Delete' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(within(entries).queryByText('BSc Statistics')).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(ENTRY_DELETED)
    await user.click(screen.getByRole('button', { name: UNDO }))
    expect(within(entries).getByText('BSc Statistics')).toBeInTheDocument()
    expect(api.count('DELETE /api/record/entries/3')).toBe(0)

    await user.click(within(entries).getByRole('button', { name: 'Edit BSc Statistics' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }))
    await user.click(within(within(screen.getByRole('dialog')).getByRole('group', { name: 'Delete' })).getByRole('button', { name: 'Delete' }))
    view.unmount()
    await waitFor(() => expect(api.count('DELETE /api/record/entries/3')).toBe(1))
  })

  it('keeps one row for the stories at the foot, with how many wait, and nothing else about them (Sprint 8E.4)', async () => {
    open('/you/record', {
      'GET /api/stories': reply(200, { toFile: [{ id: 1, text: 'A', state: 'to-file', changedAt: at, origin: { type: 'other' } }], all: [] }),
    })
    const row = await screen.findByRole('link', { name: /Stories/ })
    expect(row).toHaveAttribute('href', '/you/stories')
    await waitFor(() => expect(row).toHaveTextContent('1 waiting'))
    expect(screen.queryByText(/Add to my record/)).not.toBeInTheDocument()
  })

  it('asks in a sheet before a whole CV is deleted, and deletes it only on the red button (T-11)', async () => {
    const user = userEvent.setup()
    open('/cv/versions/5', {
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
    await user.click(within(sheet).getByRole('button', { name: 'Keep it' }))
    expect(api.count('DELETE /api/cv-versions/5')).toBe(0)

    await user.click(screen.getByRole('button', { name: DELETE_VERSION }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: DELETE_VERSION }))
    await waitFor(() => expect(api.count('DELETE /api/cv-versions/5')).toBe(1))
    // a deleted CV leaves for the CV tab's list of CVs
    expect(await screen.findByRole('heading', { level: 1, name: 'Your CVs' })).toBeInTheDocument()
  })
})
