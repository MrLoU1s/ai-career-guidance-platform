import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { END, END_TITLE, endWarning } from '../interviewText.js'
import { reply, stubApi } from '../test/helpers.js'

// The preparation is read again often in the tests, so they need not wait two and a half seconds.
vi.mock('../interviewText.js', async (importOriginal) => ({ ...(await importOriginal()), PREPARE_POLL_MS: 150 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const at = '2026-10-28T10:00:00Z'

const SOURCES = [
  { id: 'C', kind: 'career', title: 'Software Engineer: the platform careers data (KeSCO and O*NET)' },
  { id: 'J', kind: 'job', title: 'Junior Developer' },
  { id: 'K1', kind: 'passage', title: 'The STAR method', documentId: 'star-method' },
]
const Q1 = {
  id: 'Q1',
  number: 1,
  text: 'Tell me about a time you worked in a small team to meet a deadline.',
  type: 'behavioural',
  formatName: 'Competency (behavioural) question',
  formatSources: [{ title: 'Types of interview questions', publisher: 'Careers Service, The University of Manchester', url: 'https://example.ac.uk/' }],
  requirement: 'Teamwork',
  requirementQuote: 'working in a small team',
  drawOn: [{ from: 'memory', text: 'I organised the class timetable app in second year.' }],
}
const ready = (over = {}) => ({
  interviewSessionId: 9,
  createdAt: at,
  status: 'READY',
  career: { careerId: 'C001', title: 'Software Engineer' },
  jobTitle: 'Junior Developer',
  maxAnswerChars: 6000,
  field: { code: '25', name: 'Information and Communications Technology Professionals' },
  from: 'job',
  questions: [Q1],
  planned: 5,
  turns: [],
  sources: SOURCES,
  current: { question: 'Q1' },
  ...over,
})
const FEEDBACK = {
  covered: [{ point: 'P1', quote: 'I wrote the database myself', text: 'Names what they did themselves' }],
  missed: [{ point: 'P2', text: 'Gives the result of the work', sources: ['J', 'K1'] }],
  method: { label: 'STAR', parts: ['situation', 'task', 'action', 'result'], note: 'You gave your action; add the result.' },
  strong: 'You said what you did yourself.',
  illustration: { method: 'STAR', text: 'In my second year our drama club lights failed [situation].' },
}
const ANSWER = 'In my second year our team built a timetable app. I wrote the database myself and kept us on track.'
const answered = ready({
  turns: [{ n: 1, question: 'Q1', kind: 'answer', text: ANSWER, feedback: FEEDBACK, followUpOffered: { kind: 'dig', text: 'What was the result?' },
    canStrengthen: true }],
  current: { question: 'Q1', followUp: { kind: 'dig', text: 'What was the result?' } },
})

let api

function open(routes, path = '/interview/9') {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('A practice session, version 2 (FR-06; Decision 99)', { timeout: 30_000 }, () => {
  it('shows the question with what it tests and what the student could draw on, and never the points before an answer', async () => {
    open({ 'GET /api/interviews/9': reply(200, ready()) })
    expect(await screen.findByText(Q1.text)).toBeInTheDocument()
    // "Why this is asked" is closed on what it tests, so the question reads first
    const why = screen.getByText('Why this is asked').closest('details')
    expect(why).not.toHaveAttribute('open')
    expect(why.textContent).toMatch(/It tests:\s*Teamwork\. The job description says: "working in a small team"/)
    expect(screen.getByText('I organised the class timetable app in second year.')).toBeInTheDocument()
    expect(screen.getByText('Question 1 of 5 · Competency (behavioural) question')).toBeInTheDocument()
    expect(document.body.textContent).not.toContain('Names what they did themselves')
  })

  it('sends the answer with the turns it had seen, and shows covered and missed points with their sources and a follow-up', async () => {
    const user = userEvent.setup()
    let sent = null
    open({
      'GET /api/interviews/9': reply(200, ready()),
      'POST /api/interviews/9/turns': (init) => {
        sent = JSON.parse(init.body)
        return reply(200, answered)
      },
    })
    await user.type(await screen.findByLabelText('Your answer'), ANSWER)
    await user.click(screen.getByRole('button', { name: 'Send answer' }))

    expect(await screen.findByText('Names what they did themselves')).toBeInTheDocument()
    expect(sent).toEqual({ seen: 0, action: 'answer', text: ANSWER })
    expect(screen.getByText('You said: "I wrote the database myself"')).toBeInTheDocument()
    const missed = screen.getByText('Gives the result of the work').closest('li')
    expect(missed.textContent).toContain('From the job description; The STAR method')
    expect(screen.getByText('An example by a fictional candidate (STAR)')).toBeInTheDocument()
    expect(screen.getByText('What was the result?')).toBeInTheDocument()
    expect(screen.getByLabelText('Your answer to the follow-up')).toHaveValue('')
    expect(screen.getByRole('button', { name: 'Move on to the next question' })).toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/score|readiness|\bready\b|%|\d+\s*\/\s*10/i)
  })

  it('reads the stored session when the answer gets no reply, and keeps it if it was stored', async () => {
    const user = userEvent.setup()
    open({
      'GET /api/interviews/9': [reply(200, ready()), reply(200, answered)],
      'POST /api/interviews/9/turns': () => Promise.reject(new TypeError('Failed to fetch')),
    })
    await user.type(await screen.findByLabelText('Your answer'), ANSWER)
    await user.click(screen.getByRole('button', { name: 'Send answer' }))
    expect(await screen.findByText('Names what they did themselves')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(api.calls.filter((call) => call === 'POST /api/interviews/9/turns')).toHaveLength(1)
  })

  it('reads a session being prepared until it is ready', async () => {
    open({
      'GET /api/interviews/9': [
        reply(200, { ...ready(), status: 'PREPARING', stage: 'points', questions: undefined, turns: undefined }),
        reply(200, ready()),
      ],
    })
    expect(await screen.findByText('Working out what a strong answer to each question covers…')).toBeInTheDocument()
    expect(await screen.findByText(Q1.text)).toBeInTheDocument()
  })

  it('writes a stronger version on request and shows it under its heading', async () => {
    const user = userEvent.setup()
    open({
      'GET /api/interviews/9': reply(200, answered),
      'POST /api/interviews/9/turns/1/stronger': reply(200, {
        ...answered,
        turns: [{ ...answered.turns[0], canStrengthen: false, stronger: { heading: 'A stronger version of your answer, using only what you said:',
          text: 'In my second year our team built a timetable app. [add what the result was]' } }],
      }),
    })
    await user.click(await screen.findByRole('button', { name: 'Show a stronger version' }))
    expect(await screen.findByText('In my second year our team built a timetable app. [add what the result was]')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Show a stronger version' })).not.toBeInTheDocument()
    expect(screen.queryByRole('note')).not.toBeInTheDocument()
  })

  it('shows a stronger version that goes beyond the answer with its notice (Decision 100(e))', async () => {
    const user = userEvent.setup()
    const notice =
      'This version adds things your answer did not say. Make sure you understand everything in it, and could explain it in an interview, before you use it.'
    open({
      'GET /api/interviews/9': reply(200, answered),
      'POST /api/interviews/9/turns/1/stronger': reply(200, {
        ...answered,
        turns: [{ ...answered.turns[0], canStrengthen: false, stronger: { heading: 'A stronger version of your answer:',
          text: 'First I would profile the data in SQL, counting nulls in each column.', beyond: true, notice } }],
      }),
    })
    await user.click(await screen.findByRole('button', { name: 'Show a stronger version' }))
    expect(await screen.findByText('First I would profile the data in SQL, counting nulls in each column.')).toBeInTheDocument()
    expect(screen.getByRole('note')).toHaveTextContent(notice)
    expect(screen.getByText('A stronger version of your answer:')).toBeInTheDocument()
  })

  it('ends in a report of what was covered and what to work on, with no score', async () => {
    open({
      'GET /api/interviews/9': reply(200, ready({
        status: 'FINISHED',
        current: undefined,
        turns: answered.turns,
        report: {
          questions: [{ question: 'Q1', text: Q1.text, answered: true, covered: FEEDBACK.covered, missed: FEEDBACK.missed, strong: 'Clear.' }],
          answered: 1,
          practised: ['Teamwork'],
          toWorkOn: ['Teamwork'],
          storiesOffered: 1,
        },
      })),
    })
    const report = await screen.findByRole('region', { name: 'Your session' })
    expect(within(report).getByText('To work on next time')).toBeInTheDocument()
    expect(within(report).getByText(/One story you told is waiting for you to keep/)).toBeInTheDocument()
    // in sections (T-09): a count of answered questions, what to work on, then each question closed on a count of its points
    expect(within(report).getByText('1 of 1 question answered')).toBeInTheDocument()
    expect(within(report).getByRole('heading', { name: 'Question by question' })).toBeInTheDocument()
    const row = within(report).getByRole('heading', { level: 4, name: Q1.text })
    expect(row.closest('details')).not.toHaveAttribute('open')
    expect(within(report).getByText(`${FEEDBACK.covered.length} ${FEEDBACK.covered.length === 1 ? 'point' : 'points'} covered, ${FEEDBACK.missed.length} to add`)).toBeInTheDocument()
    expect(screen.queryByLabelText('Your answer')).not.toBeInTheDocument()
    await waitFor(() => expect(document.body.textContent).not.toMatch(/score|readiness|\bready\b|%/i))
  })


  it('asks in a sheet before the practice ends, and ends it only on the red button (T-11)', async () => {
    const user = userEvent.setup()
    let sent = null
    open({
      'GET /api/interviews/9': reply(200, ready()),
      'POST /api/interviews/9/turns': (init) => {
        sent = JSON.parse(init.body)
        return reply(200, ready({ status: 'FINISHED', current: undefined, report: { questions: [], answered: 0, practised: [], toWorkOn: [], storiesOffered: 0 } }))
      },
    })
    await user.click(await screen.findByRole('button', { name: 'More' }))
    await user.click(screen.getByRole('menuitem', { name: END }))
    const sheet = screen.getByRole('dialog', { name: END_TITLE })
    expect(within(sheet).getByText(endWarning(0, 5))).toBeInTheDocument()
    expect(within(sheet).getByRole('button', { name: 'Keep practising' })).toHaveFocus()
    await user.click(within(sheet).getByRole('button', { name: 'Keep practising' }))
    expect(sent).toBeNull()

    await user.click(screen.getByRole('button', { name: 'More' }))
    await user.click(screen.getByRole('menuitem', { name: END }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: END }))
    await waitFor(() => expect(sent).toMatchObject({ action: 'end' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })
})

describe('the practice as a chat (the redesign, phase 2)', { timeout: 30_000 }, () => {
  it('has Send dimmed while the box is empty, sends on Enter and keeps Shift+Enter for a new line, and counts only while typing', async () => {
    const user = userEvent.setup()
    let body = null
    open({
      'GET /api/interviews/9': reply(200, ready()),
      'POST /api/interviews/9/turns': (init) => {
        body = JSON.parse(init.body)
        return reply(200, answered)
      },
    })
    const box = await screen.findByLabelText('Your answer')
    expect(screen.getByRole('button', { name: 'Send answer' })).toBeDisabled()
    expect(screen.queryByText(/of 6,000 characters/)).not.toBeInTheDocument()
    await user.type(box, 'First line{Shift>}{Enter}{/Shift}second')
    expect(box).toHaveValue('First line\nsecond')
    expect(screen.getByText('17 of 6,000 characters')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Send answer' })).toBeEnabled()
    await user.type(box, '{Enter}')
    await waitFor(() => expect(body).toEqual({ seen: 0, action: 'answer', text: 'First line\nsecond' }))
  })

  it('shows the words just sent as a message with three dots while the answer is read', async () => {
    const user = userEvent.setup()
    let release
    open({
      'GET /api/interviews/9': reply(200, ready()),
      'POST /api/interviews/9/turns': () => new Promise((resolve) => (release = () => resolve(reply(200, answered)))),
    })
    await user.type(await screen.findByLabelText('Your answer'), 'My answer')
    await user.click(screen.getByRole('button', { name: 'Send answer' }))
    expect(await screen.findByRole('status', { name: 'Reading your answer' })).toBeInTheDocument()
    expect(document.querySelector('[data-bubble="user"]')).toHaveTextContent('My answer')
    release()
    expect(await screen.findByText('Names what they did themselves')).toBeInTheDocument()
    expect(screen.queryByRole('status', { name: 'Reading your answer' })).not.toBeInTheDocument()
  })

  it('puts Skip inside the composer, and shows ✓ for what was covered and ○ for what is missing, with the quoted line', async () => {
    const user = userEvent.setup()
    let body = null
    open({
      'GET /api/interviews/9': reply(200, answered),
      'POST /api/interviews/9/turns': (init) => {
        body = JSON.parse(init.body)
        return reply(200, ready())
      },
    })
    const covered = (await screen.findByText('Names what they did themselves')).closest('li')
    expect(covered.querySelector('svg.lucide-check')).not.toBeNull()
    expect(screen.getByText('Gives the result of the work').closest('li').querySelector('svg.lucide-circle')).not.toBeNull()
    expect(screen.getByText('You said: "I wrote the database myself"')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Show a stronger version' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next question' }))
    await waitFor(() => expect(body).toMatchObject({ action: 'move-on' }))
  })

  it('says in the sheet how many were answered and that the feedback is kept, and the header shows the progress ring', async () => {
    const user = userEvent.setup()
    open({ 'GET /api/interviews/9': reply(200, answered) })
    expect(await screen.findByRole('img', { name: '1 of 5' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'More' }))
    await user.click(screen.getByRole('menuitem', { name: END }))
    const sheet = screen.getByRole('dialog', { name: END_TITLE })
    expect(within(sheet).getByText(/1 of 5 answered\. Your answers and the feedback are kept/)).toBeInTheDocument()
  })
})
