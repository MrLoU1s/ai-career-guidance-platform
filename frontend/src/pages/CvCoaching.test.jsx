import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import * as text from '../coachingText.js'
import { chooseCareer, deferred, fileInputOf, reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-10-28T10:00:00Z'
const CAREERS = [
  { careerId: 'C014', title: 'Actuary' },
  { careerId: 'C001', title: 'Software Engineer' },
]
const JOB = { jobDescriptionId: 3, title: 'Junior Data Analyst', createdAt: at, words: 120 }

let api

function open(entry, routes = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/careers': reply(200, CAREERS),
    'GET /api/job-descriptions': reply(200, [JOB]),
    'GET /api/cv-coaching': reply(200, []),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

const cvFile = () => new File(['%PDF-1.4 a CV'], 'my-cv.pdf', { type: 'application/pdf' })

describe('CV coaching: starting a run (Decision 98)', () => {
  it('keeps "Coach my CV" enabled and, pressed with no CV, says so beside the file and sends nothing (T-03)', async () => {
    const user = userEvent.setup()
    open('/cv', { 'GET /api/job-descriptions': reply(200, []) })
    await waitFor(() => expect(screen.getByLabelText(text.CAREER_LABEL)).toBeEnabled())

    const submit = screen.getByRole('button', { name: text.SUBMIT })
    expect(submit).toBeEnabled()
    await user.click(submit)

    expect(screen.getByText(text.NEEDS_FILE)).toBeInTheDocument()
    expect(screen.getByLabelText(text.FILE_LABEL)).toHaveFocus()
    expect(screen.getByLabelText(text.FILE_LABEL)).toHaveAttribute('aria-invalid', 'true')
    expect(api.calls.filter((c) => c.startsWith('POST'))).toEqual([])

    await user.upload(fileInputOf('cv-file'), cvFile())
    expect(screen.queryByText(text.NEEDS_FILE)).not.toBeInTheDocument()
  })

  it('keeps "Keep this job description" enabled and, pressed with an empty box, says so beside it (T-03)', async () => {
    const user = userEvent.setup()
    open('/cv', { 'GET /api/job-descriptions': reply(200, []) })
    await waitFor(() => expect(screen.getByLabelText(text.CAREER_LABEL)).toBeEnabled())

    // the job description is chosen in a sheet (Sprint 8E.5): none are kept yet, so it opens on Paste
    await user.click(screen.getByRole('button', { name: /^Job description/ }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Job description' })).getByRole('button', { name: text.KEEP_JOB }))

    expect(screen.getByText(text.NEEDS_JOB_TEXT)).toBeInTheDocument()
    expect(screen.getByLabelText(text.JOB_TEXT_LABEL)).toHaveFocus()
    expect(api.calls.filter((c) => c.startsWith('POST'))).toEqual([])
  })

  it('needs a career or a job description, and says so without sending anything', async () => {
    const user = userEvent.setup()
    open('/cv', { 'GET /api/job-descriptions': reply(200, []) })
    await waitFor(() => expect(screen.getByLabelText(text.CAREER_LABEL)).toBeEnabled())

    await user.upload(fileInputOf('cv-file'), cvFile())
    await user.click(screen.getByRole('button', { name: text.SUBMIT }))

    expect(await screen.findByText(text.NEEDS_TARGET)).toBeInTheDocument()
    expect(api.calls.filter((c) => c.startsWith('POST'))).toEqual([])
  })

  it('sends the CV with the chosen career and job description, then opens the run', async () => {
    const user = userEvent.setup()
    open('/cv', {
      'POST /api/cv-coaching?careerId=C014&jobDescriptionId=3': reply(202, { coachingRunId: 11 }),
      'GET /api/cv-coaching/11': reply(200, { coachingRunId: 11, createdAt: at, status: 'RUNNING', career: CAREERS[0],
        jobTitle: JOB.title, parts: {} }),
    })
    await waitFor(() => expect(screen.getByLabelText(text.CAREER_LABEL)).toBeEnabled())

    await user.upload(fileInputOf('cv-file'), cvFile())
    await chooseCareer(user, text.CAREER_LABEL, 'Actuary')
    await user.click(screen.getByRole('button', { name: /^Job description/ }))
    await user.click(await screen.findByRole('button', { name: text.jobOption(JOB) }))
    // the sheet closes on a choice, and the field shows the chosen job description
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Job description' })).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: /^Job description/ })).toHaveTextContent(JOB.title)
    await user.click(screen.getByRole('button', { name: text.SUBMIT }))

    expect(await screen.findByText(text.RUNNING)).toBeInTheDocument()
    expect(api.calls).toContain('POST /api/cv-coaching?careerId=C014&jobDescriptionId=3')
  })

  it('keeps a pasted job description and chooses it, and deletes one', async () => {
    const user = userEvent.setup()
    const kept = { jobDescriptionId: 4, title: 'Analyst', createdAt: at, words: 40 }
    open('/cv', {
      'POST /api/job-descriptions': reply(201, kept),
      'DELETE /api/job-descriptions/3': reply(204),
    })
    await user.click(await screen.findByRole('button', { name: /^Job description/ }))
    const sheet = await screen.findByRole('dialog', { name: 'Job description' })
    // Saved, Paste, Upload and None
    expect(within(sheet).getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Saved', 'Paste', 'Upload', 'None'])
    await within(sheet).findByRole('button', { name: text.jobOption(JOB) })

    // paste one: it is kept, chosen, and the sheet closes
    await user.click(within(sheet).getByRole('tab', { name: 'Paste' }))
    await user.type(within(sheet).getByLabelText(text.JOB_TITLE_LABEL), 'Analyst')
    await user.type(within(sheet).getByLabelText(text.JOB_TEXT_LABEL), 'We need SQL and Tableau for reporting.')
    await user.click(within(sheet).getByRole('button', { name: text.KEEP_JOB }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Job description' })).not.toBeInTheDocument())
    expect(api.bodyOf('POST /api/job-descriptions')).toEqual({ title: 'Analyst', text: 'We need SQL and Tableau for reporting.' })
    expect(screen.getByRole('button', { name: /^Job description/ })).toHaveTextContent('Analyst')

    // delete a saved one: it goes at once with Undo, and the request is held
    await user.click(screen.getByRole('button', { name: /^Job description/ }))
    await user.click(await screen.findByRole('button', { name: text.deleteJobLabel(JOB) }))
    expect(screen.getByRole('status')).toHaveTextContent(text.JOB_DELETED)
    expect(screen.queryByRole('button', { name: text.jobOption(JOB) })).not.toBeInTheDocument()
    expect(api.calls).not.toContain('DELETE /api/job-descriptions/3')
  })

  it('chooses no job description from the sheet, and the field says so', async () => {
    const user = userEvent.setup()
    open('/cv', {})
    await user.click(await screen.findByRole('button', { name: /^Job description/ }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Job description' })).getByRole('tab', { name: 'None' }))
    await user.click(screen.getByRole('button', { name: 'Use no job description' }))
    expect(screen.getByRole('button', { name: /^Job description/ })).toHaveTextContent(text.NO_JOB)
  })

  it('pins "Coach my CV" above the tab bar and draws two short groups, your CV and what to coach it against (Sprint 8E.5)', async () => {
    open('/cv', {})
    await waitFor(() => expect(screen.getByLabelText(text.CAREER_LABEL)).toBeEnabled())
    expect(screen.getByRole('heading', { level: 2, name: 'Your CV' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 2, name: 'What to coach it against' })).toBeInTheDocument()
    const submit = screen.getByRole('button', { name: text.SUBMIT })
    // sticky above the navigation's own height, so it is never below the fold
    expect(submit.parentElement.parentElement.className).toMatch(/sticky/)
    expect(submit.parentElement.parentElement.className).toMatch(/bottom-\(--shell-bottom\)/)
    // and the history is where the past runs are, not under the form
    expect(screen.queryByRole('heading', { name: 'Past coaching' })).not.toBeInTheDocument()
  })

  it('says beside the file, as soon as it is chosen, that a file over 5 MB cannot be read, and sends nothing (K-12, T-14)', async () => {
    const user = userEvent.setup()
    open('/cv')
    await waitFor(() => expect(screen.getByLabelText(text.CAREER_LABEL)).toBeEnabled())
    const big = new File(['x'], 'big-cv.pdf', { type: 'application/pdf' })
    Object.defineProperty(big, 'size', { value: text.MAX_FILE_BYTES + 1 })

    await user.upload(fileInputOf('cv-file'), big)
    expect(screen.getByText(text.TOO_LARGE)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /^Your CV/ })).toHaveAttribute('aria-invalid', 'true')
    await chooseCareer(user, text.CAREER_LABEL, 'Actuary')
    await user.click(screen.getByRole('button', { name: text.SUBMIT }))
    expect(screen.getByRole('button', { name: /^Your CV/ })).toHaveFocus()
    // only the picker's request for the recommended careers was made; nothing was sent
    expect(api.calls.filter((c) => c.startsWith('POST'))).toEqual(['POST /api/recommendations'])
  })
})

const RUN = {
  coachingRunId: 11,
  createdAt: at,
  status: 'DONE',
  career: null,
  jobTitle: 'Junior Data Analyst',
  parts: {
    requirements: { status: 'done', from: 'job', items: [
      { id: 'R1', text: 'SQL for reporting', kind: 'tool', need: 'required', quote: 'strong SQL skills' },
      { id: 'R2', text: 'Tableau dashboards', kind: 'tool', need: 'preferred', quote: 'dashboards in Tableau' },
    ] },
    evidence: { status: 'done', items: [
      { requirement: 'R1', status: 'partly', quotes: ['Skills: SQL, Python, Excel'], note: 'Your CV names SQL.' },
      { requirement: 'R2', status: 'missing', quotes: [], note: '' },
    ] },
    projects: { status: 'done', items: [
      { requirement: 'R2', title: 'County budget dashboard', build: 'A Tableau dashboard of county spending.', proves: 'Tableau.',
        buildsOn: { kind: 'module', text: 'Public finance' }, link: 'It builds on your Public finance module.',
        stack: ['Tableau'], weeks: 4, milestones: ['Collect', 'Build'], show: 'A public link.',
        cvLine: 'Built a Tableau dashboard of budget absorption across 47 counties.',
        data: { id: 'cob', name: 'Controller of Budget reports', publisher: 'Office of the Controller of Budget', url: 'https://cob.go.ke/' } },
    ] },
    rewrites: { status: 'done', items: [
      { original: 'Made an attendance app in Django.', rewrite: 'Built a Django attendance app for [add the number] students.',
        requirement: null, why: 'Leads with the verb.', adds: [] },
      { original: 'Helped with data entry.', rewrite: 'Entered data for Safaricom field reports.', requirement: null, why: 'Says what.',
        adds: ['Safaricom'] },
    ] },
    strongCv: { status: 'failed', message: 'The knowledge base holds no CV guidance to ground this part in.' },
    analysis: { status: 'done', analysis: { shows: ['An education section.'], lookAt: [] } },
    screening: { status: 'done', file: 'pdf', order: ['Wanjiru Example', 'SKILLS', 'WORK EXPERIENCE'], findings: [
      { kind: 'columns', finding: 'Parts of this file sit side by side, as columns or a table.', quotes: ['SKILLS'],
        fix: 'Put everything in one column, read from top to bottom, with each section under its own heading.',
        sources: [{ documentId: 'cv-screening-software', title: 'How screening software may read a CV file', section: 'Layout' }] },
    ] },
  },
}

describe('CV coaching: a run (Decision 98, C6)', () => {
  it('shows every part as the server sent it, a failed part in its own words, and no score anywhere', async () => {
    open('/cv/11', { 'GET /api/cv-coaching/11': reply(200, RUN) })

    const evidence = await screen.findByRole('region', { name: text.PART_TITLES.evidence })
    expect(within(evidence).getByText('· Partly shown')).toBeInTheDocument()
    expect(within(evidence).getByText('· Not shown yet')).toBeInTheDocument()
    expect(within(evidence).getByText(text.yourLine('Skills: SQL, Python, Excel'))).toBeInTheDocument()
    expect(screen.getByText(text.theJobSays('strong SQL skills'))).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Controller of Budget reports' })).toHaveAttribute('href', 'https://cob.go.ke/')
    // Decision 100(d) and (e): what the project builds on, its line in full with the notice beside it, a rewrite's additions named
    const projects = screen.getByRole('region', { name: text.PART_TITLES.projects })
    expect(within(projects).getByText('It builds on your Public finance module.')).toBeInTheDocument()
    expect(within(projects).getByText('Built a Tableau dashboard of budget absorption across 47 counties.')).toBeInTheDocument()
    expect(within(projects).getByRole('note')).toHaveTextContent(text.PROJECT_NOTICE)
    const rewrites = screen.getByRole('region', { name: text.PART_TITLES.rewrites })
    expect(within(rewrites).getAllByRole('note')).toHaveLength(1)
    expect(within(rewrites).getByText(text.addsNote(['Safaricom']))).toBeInTheDocument()
    // Decision 100(f): how screening software may read the file, with its fix and its guidance
    const screeningPart = screen.getByRole('region', { name: text.PART_TITLES.screening })
    expect(within(screeningPart).getByText(text.SCREENING_NOTE)).toBeInTheDocument()
    expect(within(screeningPart).getByText('Parts of this file sit side by side, as columns or a table.')).toBeInTheDocument()
    expect(within(screeningPart).getByText(text.fromGuidance(['How screening software may read a CV file']))).toBeInTheDocument()
    expect(within(screeningPart).getByText(text.ORDER_TITLE)).toBeInTheDocument()
    expect(screen.getByText('The knowledge base holds no CV guidance to ground this part in.')).toBeInTheDocument()
    expect(screen.getByRole('main').textContent).not.toMatch(/score|percent|%|rating|readiness|\bfit\b/i)
  })

  it('opens on a summary of counts, with each part closed on its title and a count, and the part that could not be made open (T-09)', async () => {
    open('/cv/11', { 'GET /api/cv-coaching/11': reply(200, RUN) })

    // 6 of 7 parts are ready: the seventh failed. What the CV shows of each requirement, and the projects, as counts and not a grade.
    expect(await screen.findByText('6 of 7 parts ready')).toBeInTheDocument()
    expect(screen.getByText('What your CV shows: 0 shown, 1 partly shown, 1 not shown yet')).toBeInTheDocument()
    expect(screen.getByText('1 project to show what is missing')).toBeInTheDocument()

    const closed = (name) => screen.getByRole('heading', { name }).closest('details')
    for (const name of ['requirements', 'evidence', 'projects', 'rewrites', 'analysis', 'screening']) {
      expect(closed(text.PART_TITLES[name])).not.toHaveAttribute('open')
    }
    // a part that could not be made opens, so its words are seen without a tap
    expect(closed(text.PART_TITLES.strongCv)).toHaveAttribute('open')
    expect(within(closed(text.PART_TITLES.strongCv)).getByText('Could not be made')).toBeInTheDocument()

    // each closed part says what is inside it
    expect(closed(text.PART_TITLES.requirements)).toHaveTextContent('2 requirements')
    expect(closed(text.PART_TITLES.rewrites)).toHaveTextContent('2 lines reworded')
    expect(closed(text.PART_TITLES.analysis)).toHaveTextContent('Nothing needs a second look')
    expect(closed(text.PART_TITLES.screening)).toHaveTextContent('1 thing to change')
    expect(closed(text.PART_TITLES.projects)).toHaveTextContent('1 project')
    expect(screen.getByRole('main').textContent).not.toMatch(/score|percent|%|rating|readiness|fit/i)
  })

  it('shows a part still being made as its title and what it is doing, with nothing to open', async () => {
    const running = { ...RUN, status: 'RUNNING', parts: { requirements: RUN.parts.requirements, evidence: { status: 'running' } } }
    open('/cv/11', { 'GET /api/cv-coaching/11': reply(200, running) })

    expect(await screen.findByText('1 of 7 parts ready')).toBeInTheDocument()
    const evidence = screen.getByRole('heading', { name: text.PART_TITLES.evidence })
    expect(evidence.closest('details')).toBeNull()
    expect(screen.getByText(text.PART_RUNNING)).toBeInTheDocument()
    expect(screen.getAllByText(text.PART_PENDING)).toHaveLength(5)
  })

  it('reads a running run again until it is done, showing each part when it arrives', async () => {
    const running = { ...RUN, status: 'RUNNING', parts: { requirements: RUN.parts.requirements, evidence: { status: 'running' } } }
    open('/cv/11', { 'GET /api/cv-coaching/11': [reply(200, running), reply(200, RUN)] })

    expect(await screen.findByText(text.RUNNING)).toBeInTheDocument()
    expect(screen.getByText(text.PART_RUNNING)).toBeInTheDocument()
    expect(await screen.findByText('County budget dashboard', {}, { timeout: 5000 })).toBeInTheDocument()
    expect(screen.queryByText(text.RUNNING)).not.toBeInTheDocument()
  })

  it('says a run from before the screening part existed has none, without calling it failed', async () => {
    const old = { ...RUN, parts: { ...RUN.parts, screening: { status: 'absent' } } }
    open('/cv/11', { 'GET /api/cv-coaching/11': reply(200, old) })

    const screeningPart = await screen.findByRole('region', { name: text.PART_TITLES.screening })
    expect(within(screeningPart).getByText(text.SCREENING_ABSENT)).toBeInTheDocument()
  })

  it("shows the server's words for a run that is not the student's", async () => {
    const held = deferred()
    open('/cv/12', { 'GET /api/cv-coaching/12': () => held.promise })
    held.resolve(reply(404, { status: 404, detail: 'That coaching or job description was not found.' }))

    expect(await screen.findByText('That coaching or job description was not found.')).toBeInTheDocument()
  })
})

describe('the words coaching adds (FR-05 non-outputs, kept)', () => {
  it('never name a score, a percentage, a rating, readiness or a hiring chance', () => {
    const words = Object.values(text).filter((value) => typeof value === 'string').join(' ')
    expect(words).not.toMatch(/score|percent|rating|readiness|hired|employab|chance/i)
  })
})
