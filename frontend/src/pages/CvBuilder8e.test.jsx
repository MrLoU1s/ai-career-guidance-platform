import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { beforeEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { advertList, checkLists, holdsWord } from '../cvCheck.js'
import { reply, stubApi } from '../test/helpers.js'

// Sprint 8E.7 (second-redesign-plan.md; Decision 137; sprint-8e-specification.md, FR-13 rules 21 to 25): the CV builder.
const at = '2026-11-04T09:00:00Z'
const entry = (id, kind, title, more = {}) => ({
  id, kind, title, organisation: null, location: null, start: null, end: null, lines: [], link: null, status: kind === 'project' ? 'built' : null,
  source: 'form', requirement: null, createdAt: at, updatedAt: at, ...more,
})
const EDUCATION = entry(1, 'education', 'BSc Statistics', { organisation: 'Strathmore University', location: 'Nairobi', start: '2023', end: '2027' })
const DASHBOARD = entry(2, 'project', 'Budget dashboard', { lines: ['Built a Power BI dashboard for 3 counties'], link: 'https://example.org/dash' })
const FINDER = entry(3, 'project', 'Seat finder', { lines: ['Prototyped a page with classmates'] })
const SQL = entry(4, 'skill', 'SQL')
const GIT = entry(5, 'skill', 'Git')
const RECORD = [EDUCATION, DASHBOARD, FINDER, SQL, GIT]

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api
function open(routes = {}, version = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, {}),
    'GET /api/record': reply(200, { entries: RECORD, maxEntries: 60, maxSkills: 30 }),
    'GET /api/cv-versions/5': reply(200, {
      version: { id: 5, name: 'CV for an analyst', jobDescriptionId: null, jobTitle: null, profile: null, entries: [1, 2, 4], wording: {},
        createdAt: at, updatedAt: at, ...version },
      entries: [],
      notBuilt: [],
    }),
    'GET /api/job-descriptions': reply(200, []),
    'PUT /api/cv-versions/5': reply(200, {}),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={['/cv/versions/5']}>
      <App />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  window.localStorage.clear()
  window.sessionStorage.clear()
})

describe('the CV builder (Sprint 8E.7)', () => {
  it('lays the sections out in the order a CV is read, each saying how many of the record are in', async () => {
    open()
    const list = await screen.findByRole('region', { name: 'What goes on this CV' })
    const rows = within(list).getAllByRole('button', { expanded: false }).map((button) => button.textContent)
    expect(rows).toEqual([
      'Contact detailsNeeded for download',
      'Profile statementOptional',
      'Education1 of 1',
      'Work experienceNothing in your record',
      'Projects1 of 2',
      'ActivitiesNothing in your record',
      'CertificationsNothing in your record',
      'Skills1 of 2',
      'RefereesAvailable on request',
    ])
    // no Save button anywhere on the builder, and no score
    expect(screen.queryByRole('button', { name: /^Save/ })).not.toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/score|%|match/i)
  })

  it('changes Preview at once when an entry is ticked, with no request for the file', async () => {
    const user = userEvent.setup()
    open()
    await user.click(await screen.findByRole('button', { name: /^Projects/ }))
    const projects = screen.getByRole('region', { name: 'Projects' })
    expect(within(projects).getByRole('checkbox', { name: 'Include Budget dashboard' })).toBeChecked()
    await user.click(within(projects).getByRole('checkbox', { name: 'Include Seat finder' }))
    expect(screen.getByRole('button', { name: /^Projects/ })).toHaveTextContent('2 of 2')
    await user.click(screen.getByRole('tab', { name: 'Preview' }))
    const paper = screen.getByTestId('cv-preview')
    expect(paper).toHaveTextContent('Seat finder')
    // the location is printed after the organisation, and the project's link as plain text
    expect(paper).toHaveTextContent('BSc Statistics, Strathmore University, Nairobi')
    expect(within(paper).getByText('https://example.org/dash').closest('a')).toBeNull()
    expect(paper).toHaveTextContent('[Your name]')
    expect(api.calls.some((call) => call.includes('/file'))).toBe(false)
  })

  it('adds an entry from a section in a sheet over the CV: saved to the record and ticked here in one press', async () => {
    const user = userEvent.setup()
    let saved = null
    open({
      'POST /api/record/entries': (init) => {
        saved = JSON.parse(init.body)
        return reply(201, entry(9, 'work', saved.title, { organisation: saved.organisation, location: saved.location }))
      },
    })
    await user.click(await screen.findByRole('button', { name: /^Work experience/ }))
    await user.click(screen.getByRole('button', { name: 'Add to work experience' }))
    const form = within(await screen.findByRole('dialog', { name: 'Add to work experience' })).getByRole('form')
    await user.type(within(form).getByLabelText('Role'), 'Data intern')
    await user.type(within(form).getByLabelText('Where'), 'Nairobi')
    await user.click(within(form).getByRole('button', { name: 'Add to my record and this CV' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(saved).toMatchObject({ kind: 'work', title: 'Data intern', location: 'Nairobi', source: 'form' })
    expect(screen.getByRole('button', { name: /^Work experience/ })).toHaveTextContent('1 of 1')
    expect(screen.getByRole('checkbox', { name: 'Include Data intern' })).toBeChecked()
  })

  it('keeps the contact details and referees in this browser and sends them nowhere but the file', async () => {
    const user = userEvent.setup()
    open()
    await user.click(await screen.findByRole('button', { name: /^Contact details/ }))
    await user.type(screen.getByLabelText('Your name'), 'Amina Otieno')
    await user.type(screen.getByLabelText('Phone'), '0712 345 678')
    await user.type(screen.getByLabelText('Email'), 'amina@example.com')
    expect(screen.getByRole('button', { name: /^Contact details/ })).toHaveTextContent('Filled')
    await waitFor(() => expect(JSON.parse(window.localStorage.getItem('careerguidance.cvDetails')).name).toBe('Amina Otieno'))
    // nothing that was typed left the browser
    expect(api.calls.filter((call) => !call.startsWith('GET'))).toEqual([])
  })

  it('checks the CV as lists, with the words of the advert marked in or not, and never a score', async () => {
    const user = userEvent.setup()
    open({ 'GET /api/cv-versions/5/advert-words': reply(200, { jobTitle: 'Analyst advert', words: ['SQL', 'Power BI', 'Excel'] }) }, { jobDescriptionId: 8, jobTitle: 'Analyst advert' })
    await user.click(await screen.findByRole('tab', { name: 'Check' }))
    expect(screen.getByRole('heading', { name: 'Can a machine read it' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Does it make your case' })).toBeInTheDocument()
    expect(screen.getByText('Add your name, a phone number and an email under Contents.')).toBeInTheDocument()
    const words = await screen.findByText('Excel')
    expect(words.closest('li')).toHaveTextContent('Not in this CV yet')
    expect(screen.getByText('SQL').closest('li')).toHaveTextContent('In this CV')
    expect(screen.getByText('Power BI').closest('li')).toHaveTextContent('In this CV')
    expect(screen.getByRole('tabpanel').textContent).not.toMatch(/score|%|\d+ of \d+|\d+\/\d+|match/i)
  })
})

describe("the Check's rules", () => {
  it('finds a number in each ticked project and work entry, and names those without', () => {
    const lists = checkLists('', [DASHBOARD, FINDER, SQL], { name: 'A', phone: '1', email: 'a@b.c' })
    expect(lists.reader.find((item) => item.title === 'Results with a number')).toMatchObject({ ok: false, detail: 'No number yet in: Seat finder.' })
    expect(lists.machine.find((item) => item.title === 'Contact details').ok).toBe(true)
    expect(lists.reader.find((item) => item.title === 'Work experience').ok).toBe(false)
    // each item is a name and a line; nothing is a number out of a total
    for (const item of [...lists.machine, ...lists.reader]) {
      expect(Object.keys(item).sort()).toEqual(['detail', 'ok', 'title'])
    }
  })

  it('marks a word as present only when the CV holds it as a whole word', () => {
    expect(holdsWord('built in r and sql', 'R')).toBe(true)
    expect(holdsWord('a report on rivers', 'R')).toBe(false)
    expect(advertList(['SQL', 'Excel'], '', [SQL])).toEqual([
      { word: 'SQL', present: true },
      { word: 'Excel', present: false },
    ])
  })
})
