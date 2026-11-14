import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import * as coaching from '../coachingText.js'
import { PICKER } from '../components/CareerPicker.jsx'
import * as T from '../recordText.js'
import { FROM_DIRECTION, MODEL_WRITTEN } from '../targetText.js'
import { fileInputOf, reply, stubApi } from '../test/helpers.js'

// Decision 149 (Sprint SO): a career outside the catalogue as a target for CV coaching, interview practice and a CV version. The picker's
// "Your directions" and "Something else"; a direction handed over from Careers in router state; the one sentence wherever a target is a
// direction (the coaching review, the transcript, the CV builder and the forms).
const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-11-14T10:00:00Z'
const CAREERS = [
  { careerId: 'C014', title: 'Actuary' },
  { careerId: 'C001', title: 'Software Engineer' },
]
const PROFILE = {
  id: 12,
  target: 'direction:12',
  kind: 'direction',
  title: 'Data ethics specialist',
  description: 'They review how data is used.',
  skills: [],
  knowledge: [],
  tools: [],
  activities: [],
  field: 'computing',
  notice: MODEL_WRITTEN,
}
const KEPT = { directions: [{ title: 'Data ethics specialist', why: 'Because.', howPeopleEnter: 'From law.', nearest: [] }], notice: '', writtenAt: at }

let api

function open(entry, routes = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/careers': reply(200, CAREERS),
    'GET /api/job-descriptions': reply(200, []),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <App />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  window.localStorage.clear()
  window.sessionStorage.clear()
})

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

const cvFile = () => new File(['%PDF-1.4 a CV'], 'my-cv.pdf', { type: 'application/pdf' })

describe('the career picker with directions (Decision 149)', { timeout: 30_000 }, () => {
  it('lists "Your directions" between the recommended careers and every career, and "Something else" last', async () => {
    const user = userEvent.setup()
    open('/cv', { 'GET /api/recommendations/directions': reply(200, KEPT) })
    await waitFor(() => expect(screen.getByLabelText(coaching.CAREER_LABEL)).toBeEnabled())
    await user.click(screen.getByLabelText(coaching.CAREER_LABEL))
    const sheet = await screen.findByRole('dialog')
    await within(sheet).findByRole('heading', { name: PICKER.directions })
    const headings = within(sheet).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)
    expect(headings.indexOf(PICKER.directions)).toBeLessThan(headings.indexOf(PICKER.all))
    expect(within(sheet).getByText(PICKER.directionsNote)).toBeInTheDocument()
    const buttons = within(sheet).getAllByRole('button').map((b) => b.textContent)
    expect(buttons.at(-1)).toContain(PICKER.somethingElse)
  })

  it('chooses one of the student\'s directions by asking for its profile, then coaches against it as a target', async () => {
    const user = userEvent.setup()
    open('/cv', {
      'GET /api/recommendations/directions': reply(200, KEPT),
      'POST /api/directions/profiles': (init) => {
        expect(JSON.parse(init.body)).toEqual({ title: 'Data ethics specialist' })
        return reply(200, PROFILE)
      },
      'POST /api/cv-coaching?careerId=direction%3A12': reply(202, { coachingRunId: 11 }),
      'GET /api/cv-coaching/11': reply(200, { coachingRunId: 11, createdAt: at, status: 'RUNNING',
        career: { careerId: null, title: 'Data ethics specialist', kind: 'direction', target: 'direction:12' }, jobTitle: null, parts: {} }),
    })
    await waitFor(() => expect(screen.getByLabelText(coaching.CAREER_LABEL)).toBeEnabled())
    await user.upload(fileInputOf('cv-file'), cvFile())
    await user.click(screen.getByLabelText(coaching.CAREER_LABEL))
    const sheet = await screen.findByRole('dialog')
    await user.click(await within(sheet).findByRole('button', { name: 'Data ethics specialist' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.getByLabelText(coaching.CAREER_LABEL)).toHaveTextContent('Data ethics specialist')
    expect(screen.getByText(MODEL_WRITTEN)).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: coaching.SUBMIT }))
    await waitFor(() => expect(api.calls).toContain('POST /api/cv-coaching?careerId=direction%3A12'))
  })

  it('takes a typed title under "Something else", and says why when it is not a career, keeping the sheet open', async () => {
    const user = userEvent.setup()
    const refusal = '“Banana smoothie” does not read as a career or a kind of work, so no profile was written.'
    open('/cv', {
      'POST /api/directions/profiles': [reply(422, { status: 422, detail: refusal }), reply(200, { ...PROFILE, id: 13, target: 'direction:13',
        title: 'Climate risk analyst' })],
    })
    await waitFor(() => expect(screen.getByLabelText(coaching.CAREER_LABEL)).toBeEnabled())
    await user.click(screen.getByLabelText(coaching.CAREER_LABEL))
    const sheet = await screen.findByRole('dialog')
    // a student with no directions sees no group for them
    expect(within(sheet).queryByRole('heading', { name: PICKER.directions })).not.toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: new RegExp(PICKER.somethingElse) }))
    const typed = within(sheet).getByLabelText(PICKER.typeLabel)
    await user.type(typed, 'Banana smoothie')
    await user.click(within(sheet).getByRole('button', { name: PICKER.use }))
    expect(await within(sheet).findByRole('alert')).toHaveTextContent(refusal)
    expect(screen.getByRole('dialog')).toBeInTheDocument()

    await user.clear(typed)
    await user.type(typed, 'Climate risk analyst{Enter}')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.getByLabelText(coaching.CAREER_LABEL)).toHaveTextContent('Climate risk analyst')
    expect(api.calls.filter((call) => call === 'POST /api/directions/profiles')).toHaveLength(2)
  })
})

describe('a direction handed over from Careers (Decision 148\'s tiles become a target)', { timeout: 30_000 }, () => {
  it('makes "Coach my CV" on a direction its target in CV coaching', async () => {
    open({ pathname: '/cv', state: { direction: 'Data ethics specialist' } }, { 'POST /api/directions/profiles': reply(200, PROFILE) })
    await waitFor(() => expect(screen.getByLabelText(coaching.CAREER_LABEL)).toHaveTextContent('Data ethics specialist'))
    expect(screen.getByText(MODEL_WRITTEN)).toBeInTheDocument()
  })

  it('says so in a sentence when the direction\'s profile cannot be given, and leaves nothing chosen', async () => {
    open({ pathname: '/cv', state: { direction: 'Data ethics specialist' } }, {
      'POST /api/directions/profiles': reply(422, { status: 422, detail: 'A profile could not be written right now.' }),
    })
    expect(await screen.findByText('A profile could not be written right now.')).toBeInTheDocument()
    expect(screen.getByLabelText(coaching.CAREER_LABEL)).toHaveTextContent(coaching.NO_TARGET_CAREER)
  })

  it('makes "Practise an interview" on a direction the session\'s target', async () => {
    const user = userEvent.setup()
    open({ pathname: '/interview', state: { direction: 'Data ethics specialist' } }, {
      'GET /api/interviews/progress': reply(200, { sessions: 0, practised: [], returning: [] }),
      'POST /api/directions/profiles': reply(200, PROFILE),
      'POST /api/interviews': (init) => {
        expect(JSON.parse(init.body).careerId).toBe('direction:12')
        return reply(202, { interviewSessionId: 9 })
      },
      'GET /api/interviews/9': reply(200, { interviewSessionId: 9, createdAt: at, status: 'PREPARING', stage: 'requirements',
        career: { careerId: null, title: 'Data ethics specialist', kind: 'direction', target: 'direction:12' }, jobTitle: null,
        maxAnswerChars: 6000 }),
    })
    await waitFor(() => expect(screen.getByLabelText(/Career/)).toHaveTextContent('Data ethics specialist'))
    await user.click(screen.getByRole('button', { name: /Start practice/ }))
    // the transcript says, once at the top, that the career's data is the model's (waited for once the form has gone)
    await waitFor(() => expect(api.calls).toContain('GET /api/interviews/9'), { timeout: 5000 })
    await waitFor(() => expect(screen.queryByLabelText(/Career/)).not.toBeInTheDocument(), { timeout: 5000 })
    await waitFor(() => expect(screen.getByText(MODEL_WRITTEN)).toBeInTheDocument(), { timeout: 5000 })
    expect(api.calls).toContain('POST /api/interviews')
  })
})

describe('the review and the CV say a direction is the model\'s (Decision 149)', { timeout: 30_000 }, () => {
  it('tags a coaching run for a direction, and says its requirements are the direction\'s as the model wrote them', async () => {
    const user = userEvent.setup()
    const failed = { status: 'failed', message: 'Not this time.' }
    open('/cv/11', {
      'GET /api/cv-coaching/11': reply(200, { coachingRunId: 11, createdAt: at, status: 'DONE',
        career: { careerId: null, title: 'Data ethics specialist', kind: 'direction', target: 'direction:12' }, jobTitle: null,
        parts: { requirements: { status: 'done', from: 'direction', items: [{ id: 'R1', text: 'Assessing data risks', kind: 'skill',
          need: 'required', quote: null }] }, evidence: failed, projects: failed, rewrites: failed, strongCv: failed, analysis: failed,
        screening: failed } }),
    })
    expect(await screen.findByText(MODEL_WRITTEN)).toBeInTheDocument()
    await user.click(screen.getByText(coaching.PART_TITLES.requirements))
    expect(await screen.findByText(FROM_DIRECTION)).toBeInTheDocument()
    expect(screen.queryByText(coaching.FROM_CAREER)).not.toBeInTheDocument()
  })

  it('makes a new CV aimed at a career or a direction from the same picker', async () => {
    const user = userEvent.setup()
    open('/cv/mine', {
      'GET /api/cv-versions': reply(200, []),
      'GET /api/recommendations/directions': reply(200, KEPT),
      'POST /api/directions/profiles': reply(200, PROFILE),
      'POST /api/cv-versions': (init) => {
        const body = JSON.parse(init.body)
        expect(body.target).toBe('direction:12')
        expect(body.start).toBe('fit')
        return reply(201, { id: 5, name: body.name, jobDescriptionId: null, jobTitle: null, profile: null, entries: [], wording: {},
          createdAt: at, updatedAt: at, target: 'direction:12', targetKind: 'direction', targetTitle: 'Data ethics specialist', fitted: true })
      },
      'GET /api/profile': reply(200, {}),
      'GET /api/cv-versions/5': reply(200, { version: { id: 5, name: 'For data ethics', jobDescriptionId: null, jobTitle: null, profile: null,
        entries: [], wording: {}, createdAt: at, updatedAt: at, target: 'direction:12', targetKind: 'direction',
        targetTitle: 'Data ethics specialist' }, entries: [], notBuilt: [] }),
    })
    await user.click((await screen.findAllByRole('button', { name: T.NEW_CV }))[0])
    const sheet = await screen.findByRole('dialog', { name: T.NEW_CV })
    await user.type(within(sheet).getByLabelText(new RegExp(`^${T.VERSION_NAME}`)), 'For data ethics')
    const picker = within(sheet).getByLabelText(T.VERSION_CAREER)
    await waitFor(() => expect(picker).toBeEnabled())
    await user.click(picker)
    const careers = (await screen.findAllByRole('dialog')).at(-1)
    await user.click(await within(careers).findByRole('button', { name: 'Data ethics specialist' }))
    await waitFor(() => expect(within(sheet).getByLabelText(T.VERSION_CAREER)).toHaveTextContent('Data ethics specialist'))
    expect(within(sheet).getByText(MODEL_WRITTEN)).toBeInTheDocument()
    expect(within(sheet).getByText(T.START_FIT_CAREER)).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: T.MAKE_VERSION }))
    // the builder says what it is for, and that the model wrote it
    expect(await screen.findByText(T.aimedAt('Data ethics specialist'))).toBeInTheDocument()
    expect(screen.getByText(MODEL_WRITTEN)).toBeInTheDocument()
  })
})
