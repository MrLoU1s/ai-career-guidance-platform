import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import {
  CAREER_HELP,
  FILE_HELP,
  MAX_FILE_BYTES,
  NEXT_IN_LINE,
  NO_FILE,
  NO_PAST_REVIEWS,
  NO_SUGGESTIONS,
  OUTSIDE_KENYA,
  PAST_REVIEWS,
  PROGRESS,
  SLOW,
  START_NEW_REVIEW,
  TOO_LARGE,
  formatSize,
  formatWhen,
  pastReviewLabel,
} from '../cvReviewText.js'
import { NETWORK_MESSAGE } from '../errors.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

// Shortened so that a test waits a fraction of a second instead of five minutes.
vi.mock('../chat/timing.js', () => ({ SLOW_AFTER_MS: 400, STATUS_POLL_MS: 100 }))
vi.mock('../review/timing.js', () => ({ REVIEW_SLOW_AFTER_MS: 400 }))

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const CAREERS = [
  { careerId: 'C001', title: 'Accountant' },
  { careerId: 'C002', title: 'Software Engineer' },
]

const DOCUMENT = { documentId: 'cv-content', title: 'CV content: what to include and how to show your skills' }

/** A review as the server sends it (specification Part 2, Output): the panels, Relevance only with a career, no score. */
const REVIEW = {
  cvReviewId: 7,
  createdAt: '2026-10-10T09:41:00Z',
  career: null,
  content: [
    { section: 'Work experience', quote: 'Helped with data entry duties', change: 'Say what you did and what came of it.' },
  ],
  structure: [],
  presentation: [{ section: 'Layout', quote: '', change: 'Use one font size for the body text.' }],
  relevance: null,
  retrievedFrom: [DOCUMENT, { documentId: 'cv-structure', title: 'CV structure: how to organise your CV' }],
}

const WITH_CAREER = {
  ...REVIEW,
  cvReviewId: 8,
  career: CAREERS[1],
  relevance: [
    { skill: 'Programming', shown: true, quote: 'Built a web app in Django for the campus library' },
    { skill: 'Critical Thinking', shown: false, quote: '' },
  ],
}

// The server's own words, as sent (specification Part 2, Exceptions).
const REFUSALS = [
  [413, 'This file is larger than 5 MB, so it cannot be read. Upload a smaller copy of your CV as a PDF or Word (.docx) file.'],
  [415, 'This file is not a PDF or a Word (.docx) file, so it cannot be read. Save your CV as one of those and upload it again.'],
  [422, 'This file is password-protected, so it cannot be read. Remove the password, save it again and upload it.'],
  [422, 'This file could not be opened. It may be damaged. Save your CV again as a PDF or Word (.docx) file and upload it.'],
  [422, 'This CV is longer than 4 pages or 1,000 words, so it cannot be reviewed. Upload a shorter version.'],
  [
    422,
    'No text could be found in this file. It may be a scan or a photo, and scanned CVs cannot be read. Upload a PDF or Word file that contains text.',
  ],
  [422, 'That career can no longer be chosen. Choose another, or review without one.'],
  [429, 'You already have a question or a CV review in progress. Wait for it to finish, then try again.'],
  [503, 'The careers assistant is busy. Please try again in a moment.'],
  [503, 'A review could not be produced right now. Nothing was saved. Please try again.'],
]

let api

function open(routes = {}, { path = '/cv-review' } = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }),
    'GET /api/careers': reply(200, CAREERS),
    'GET /api/cv-reviews': reply(200, []),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const pdf = (name = 'cv.pdf') => new File(['%PDF-1.4 a made-up CV'], name, { type: 'application/pdf' })
const input = () => screen.getByLabelText('Your CV')
const select = () => screen.getByLabelText('Target career (optional)')
const submit = () => screen.getByRole('button', { name: 'Review this CV' })
const main = () => screen.getByRole('main')

/** The calls that uploaded a CV: [url, init] of each POST to /api/cv-reviews, with or without a career. */
const uploads = () =>
  api.fetchMock.mock.calls.filter(([url, init]) => (init?.method ?? 'GET') === 'POST' && url.startsWith('/api/cv-reviews'))

async function chooseAndSend(file = pdf(), career = null) {
  await screen.findByRole('option', { name: 'Software Engineer' })
  if (career !== null) {
    await userEvent.selectOptions(select(), career)
  }
  await userEvent.upload(input(), file)
  await userEvent.click(submit())
}

describe('the form (FR-05 inputs; specification Part 6, CR1)', () => {
  it('opens at /cv-review with a heading, a labelled file input, an optional career and one action', async () => {
    open()
    expect(screen.getByRole('heading', { level: 1, name: 'CV review' })).toBeInTheDocument()
    expect(input()).toHaveAttribute('type', 'file')
    expect(input()).toHaveAttribute('accept', expect.stringContaining('.pdf'))
    expect(input()).toHaveAttribute('accept', expect.stringContaining('.docx'))
    expect(screen.getByText(FILE_HELP)).toBeInTheDocument()
    expect(screen.getByText(CAREER_HELP)).toBeInTheDocument()
    expect(screen.getByText(NO_FILE)).toBeInTheDocument()
    expect(within(main()).getAllByRole('button').map((button) => button.textContent)).toEqual(['Review this CV'])
    await screen.findByRole('option', { name: 'Software Engineer' })
  })

  it('states the limits the server enforces: 5 MB, 4 pages, not kept', () => {
    open()
    expect(FILE_HELP).toBe(
      'A text-based PDF or Word (.docx) file, up to 5 MB and 4 pages. Scanned CVs cannot be read. Your file is read and not kept.',
    )
  })

  it('offers "No target career" first, then the active careers in the order the server sent', async () => {
    open()
    await screen.findByRole('option', { name: 'Accountant' })
    expect(within(select()).getAllByRole('option').map((option) => option.textContent)).toEqual([
      'No target career',
      'Accountant',
      'Software Engineer',
    ])
    expect(select()).toHaveValue('')
  })

  it('keeps the review button off until a file is chosen', async () => {
    open()
    await screen.findByRole('option', { name: 'Accountant' })
    expect(submit()).toBeDisabled()
    await userEvent.upload(input(), pdf('my-cv.pdf'))
    expect(submit()).toBeEnabled()
  })

  it("shows the chosen file's name and size, once, and sends neither", async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await userEvent.upload(input(), pdf('my-cv.pdf'))
    expect(screen.getByText(`my-cv.pdf · ${formatSize(pdf().size)}`)).toBeInTheDocument()
    expect(screen.queryByText(NO_FILE)).not.toBeInTheDocument()
    await userEvent.click(submit())
    await screen.findByText(/^Review of /)
    expect(JSON.stringify(uploads().map(([url, init]) => [url, init.headers]))).not.toContain('my-cv')
  })

  it('still lets a review be asked for when the careers cannot be read, with no target career', async () => {
    open({
      'GET /api/careers': reply(500, { status: 500, detail: 'Something went wrong. Please try again.' }),
      'POST /api/cv-reviews': reply(201, REVIEW),
    })
    expect(await screen.findByText('Something went wrong. Please try again.')).toBeInTheDocument()
    expect(within(select()).getAllByRole('option')).toHaveLength(1)
    await userEvent.upload(input(), pdf())
    await userEvent.click(submit())
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
  })

  it('opens the file picker from the visible button, and from the keyboard through the real input', async () => {
    open()
    await screen.findByRole('option', { name: 'Accountant' })
    const click = vi.spyOn(HTMLInputElement.prototype, 'click')
    await userEvent.click(screen.getByText('Choose a file'))
    expect(click).toHaveBeenCalledOnce()
    // The input a keyboard reaches is the real one, and a screen reader hears its help text with it.
    expect(input()).toHaveAccessibleDescription(FILE_HELP)
    expect(select()).toHaveAccessibleDescription(CAREER_HELP)
  })
})

describe('sending a review (UC-05 main flow; Decision 58, R1)', () => {
  it('sends the file itself as the raw body, with no name and no career in the address, then shows the review', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    const file = pdf('private-name.pdf')
    await chooseAndSend(file)
    expect(await screen.findByRole('heading', { level: 2, name: `Review of ${formatWhen(REVIEW.createdAt)}` })).toBeInTheDocument()
    expect(uploads()).toHaveLength(1)
    const [url, init] = uploads()[0]
    expect(url).toBe('/api/cv-reviews')
    expect(init.body).toBe(file)
    expect(init.headers['Content-Type']).toBe('application/octet-stream')
    expect(init.headers.Authorization).toBe('Bearer t')
    expect(JSON.stringify([url, init.headers])).not.toContain('private-name')
    expect(api.unexpected).toEqual([])
  })

  it('names the chosen career in the query and nothing else', async () => {
    open({ 'POST /api/cv-reviews?careerId=C002': reply(201, WITH_CAREER) })
    await chooseAndSend(pdf(), 'C002')
    await screen.findByRole('heading', { level: 3, name: 'Required skills for Software Engineer' })
    expect(uploads()[0][0]).toBe('/api/cv-reviews?careerId=C002')
  })

  it('shows Content, Structure and Presentation in that order, each as a heading over a list', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    const panels = within(main()).getAllByRole('heading', { level: 3 })
    expect(panels.map((heading) => heading.textContent)).toEqual(['Content', 'Structure', 'Presentation'])

    const content = screen.getByRole('region', { name: 'Content' })
    expect(within(content).getByRole('list')).toBeInTheDocument()
    expect(within(content).getByText('Work experience: the line "Helped with data entry duties". Say what you did and what came of it.')).toBeInTheDocument()
  })

  it("shows what the CV shows and what to look at before the model's panels, only when the server sent them (Decision 75)", async () => {
    const analysis = {
      shows: ['Near the top of your CV I found an email address, a phone number.', 'Length: 212 words.'],
      lookAt: [
        { finding: 'I could not find a link to a professional network profile, such as LinkedIn.', quotes: [], advice: 'A link is worth adding if you have one.' },
        { finding: 'A date range ends before it starts.', quotes: ['Aug 2025 – Jan 2024'], advice: 'Check the dates you attended or worked.' },
      ],
    }
    open({ 'POST /api/cv-reviews': reply(201, { ...REVIEW, analysis }) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)

    const panels = within(main()).getAllByRole('heading', { level: 3 })
    expect(panels.map((heading) => heading.textContent)).toEqual(['What your CV shows', 'Things to look at', 'Content', 'Structure', 'Presentation'])
    const shows = screen.getByRole('region', { name: 'What your CV shows' })
    expect(within(shows).getByText('Length: 212 words.')).toBeInTheDocument()
    const lookAt = screen.getByRole('region', { name: 'Things to look at' })
    expect(within(lookAt).getByText('I could not find a link to a professional network profile, such as LinkedIn. A link is worth adding if you have one.')).toBeInTheDocument()
    expect(within(lookAt).getByText('A date range ends before it starts. Your line: "Aug 2025 – Jan 2024". Check the dates you attended or worked.')).toBeInTheDocument()
    expect(main().textContent).toMatch(/read straight from your CV's text, without a model/)
  })

  it('says nothing needs a second look when no check failed, and shows no analysis panels without the field', async () => {
    open({ 'POST /api/cv-reviews': reply(201, { ...REVIEW, analysis: { shows: ['Length: 212 words.'], lookAt: [] } }) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    expect(within(screen.getByRole('region', { name: 'Things to look at' })).getByText('Nothing in these checks needs a second look.')).toBeInTheDocument()
  })

  it('writes a suggestion about something missing without a quote', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    const presentation = await screen.findByRole('region', { name: 'Presentation' })
    expect(within(presentation).getByText('Layout: Use one font size for the body text.')).toBeInTheDocument()
    expect(within(presentation).queryByText(/the line/)).not.toBeInTheDocument()
  })

  it('says so when a panel has no suggestion', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    const structure = await screen.findByRole('region', { name: 'Structure' })
    expect(within(structure).getByText(NO_SUGGESTIONS)).toBeInTheDocument()
    expect(within(structure).queryByRole('list')).not.toBeInTheDocument()
  })

  it('adds a panel for the career\'s required skills, in the server\'s order, worded about what the CV shows', async () => {
    open({ 'POST /api/cv-reviews?careerId=C002': reply(201, WITH_CAREER) })
    await chooseAndSend(pdf(), 'C002')
    const skills = await screen.findByRole('region', { name: 'Required skills for Software Engineer' })
    expect(within(skills).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Programming: shown, in the line "Built a web app in Django for the campus library"',
      'Critical Thinking: not clearly shown in the CV',
    ])
    expect(screen.getByText('Target career: Software Engineer')).toBeInTheDocument()
  })

  it('reports a skill as shown only with the line that shows it', async () => {
    const odd = { ...WITH_CAREER, relevance: [{ skill: 'Reading Comprehension', shown: true, quote: '' }] }
    open({ 'POST /api/cv-reviews?careerId=C002': reply(201, odd) })
    await chooseAndSend(pdf(), 'C002')
    const skills = await screen.findByRole('region', { name: 'Required skills for Software Engineer' })
    expect(within(skills).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Reading Comprehension: not clearly shown in the CV',
    ])
  })

  it('makes no skills panel for skills the server sent without a career', async () => {
    const odd = { ...REVIEW, relevance: [{ skill: 'Programming', shown: false, quote: '' }] }
    open({ 'POST /api/cv-reviews': reply(201, odd) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    expect(screen.queryByRole('region', { name: /Required skills/ })).not.toBeInTheDocument()
    expect(screen.queryByText(/Programming/)).not.toBeInTheDocument()
  })

  it('has no skills panel without a career, and says there was none', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    expect(screen.queryByRole('region', { name: /Required skills/ })).not.toBeInTheDocument()
    expect(screen.getByText('No target career', { selector: 'p' })).toBeInTheDocument()
  })

  it('names the documents the guidance came from, once, with the link to the credits, then the outside-Kenya line', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    const line = screen.getByText('Retrieved from:').closest('p')
    // Each document title once, in the order the server sent them, joined as the chat's "Retrieved from:" line joins them.
    expect(
      screen.getByText('CV content: what to include and how to show your skills; CV structure: how to organise your CV'),
    ).toBeInTheDocument()
    expect(within(line).getByRole('link', { name: 'Sources and credits' })).toHaveAttribute('href', '/sources')
    expect(screen.getByText(OUTSIDE_KENYA)).toBeInTheDocument()
    expect(OUTSIDE_KENYA).toBe(
      'Some of this guidance comes from the UK National Careers Service and other sources outside Kenya. Practice in Kenya may differ.',
    )
    // Under "Retrieved from:", not above it.
    expect(line.compareDocumentPosition(screen.getByText(OUTSIDE_KENYA)) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('shows the outside-Kenya line under every review, even one that names no document', async () => {
    open({ 'POST /api/cv-reviews': reply(201, { ...REVIEW, retrievedFrom: [] }) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    expect(screen.queryByText('Retrieved from:')).not.toBeInTheDocument()
    expect(screen.getByText(OUTSIDE_KENYA)).toBeInTheDocument()
  })

  it('shows what the model wrote as plain text: no markup becomes an element', async () => {
    const hostile = {
      ...REVIEW,
      content: [{ section: 'Summary', quote: '', change: 'Add <b>bold</b> and <img src=x onerror=alert(1)> text.' }],
    }
    open({ 'POST /api/cv-reviews': reply(201, hostile) })
    await chooseAndSend()
    expect(await screen.findByText('Summary: Add <b>bold</b> and <img src=x onerror=alert(1)> text.')).toBeInTheDocument()
    expect(main().querySelector('b, img')).toBeNull()
  })

  it('shows the newest review in place of the one before it', async () => {
    open({ 'POST /api/cv-reviews': [reply(201, REVIEW), reply(201, { ...REVIEW, cvReviewId: 9, content: [{ section: 'Skills', quote: '', change: 'Group your skills.' }] })] })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    await userEvent.click(submit())
    expect(await screen.findByText('Skills: Group your skills.')).toBeInTheDocument()
    expect(screen.queryByText(/Helped with data entry/)).not.toBeInTheDocument()
    expect(screen.getAllByText(/^Review of /)).toHaveLength(1)
  })
})

describe('no grade, rewrite or extra control (FR-05 Not output; G-b point 7; G-h point 6)', () => {
  it('renders a review with no percentage, mark, rating, label or count of shown skills', async () => {
    open({ 'POST /api/cv-reviews?careerId=C002': reply(201, WITH_CAREER) })
    await chooseAndSend(pdf(), 'C002')
    await screen.findByText(/^Review of /)
    expect(main().textContent).not.toMatch(/%|\bscore|rating|rated|percent|\bmatch|\bfit\b|\bATS\b|chance|\d+\s*\/\s*\d+|\d+ of \d+/i)
    expect(within(main()).queryAllByRole('progressbar')).toHaveLength(0)
    expect(within(main()).queryAllByRole('meter')).toHaveLength(0)
  })

  it('offers no control to delete, export, rename, share or run a review again', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    // the one control added to a review is the way into a conversation about it (item J4); nothing deletes, exports or re-runs
    expect(within(main()).getAllByRole('button').map((button) => button.textContent).sort()).toEqual(['Discuss this review', 'Review this CV'])
    expect(within(main()).getAllByRole('link').map((link) => link.textContent)).toEqual(['Sources and credits'])
    expect(main().textContent).not.toMatch(/delete|export|download|share|rename|review again|re-run/i)
  })

  it('asks for nothing but the careers, the list of past reviews and the one review (Stage 3)', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend()
    await screen.findByText(/^Review of /)
    // The list is read when the screen opens and again once the review exists; no opened review, nothing else.
    expect(api.calls.filter((call) => call.startsWith('GET /api/cv-reviews'))).toEqual([
      'GET /api/cv-reviews',
      'GET /api/cv-reviews',
    ])
    expect(api.calls.filter((call) => call.startsWith('POST ') || call.startsWith('PUT ') || call.startsWith('DELETE '))).toEqual([
      'POST /api/cv-reviews',
    ])
    expect(api.unexpected).toEqual([])
  })
})

describe('while a review runs (NFR-10, NFR-11; Decision 35(e); R2(g))', () => {
  it('shows an indicator and one sentence, locks the form, and shows the review when it arrives', async () => {
    const gate = deferred()
    open({ 'POST /api/cv-reviews': () => gate.promise })
    await chooseAndSend()
    expect(await screen.findByText(PROGRESS)).toBeInTheDocument()
    expect(PROGRESS).toBe('Reading your CV and writing feedback. This usually takes two to four minutes.')
    expect(screen.getByRole('status')).toHaveTextContent(PROGRESS)
    expect(main().textContent).not.toMatch(/%|\d+ ?s\b|countdown/i)
    expect(submit()).toBeDisabled()
    expect(input()).toBeDisabled()
    expect(select()).toBeDisabled()

    gate.resolve(reply(201, REVIEW))
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()
    expect(submit()).toBeEnabled()
    expect(uploads()).toHaveLength(1)
  })

  it('sends one review only, however many times the key is pressed', async () => {
    const gate = deferred()
    open({ 'POST /api/cv-reviews': () => gate.promise })
    await chooseAndSend()
    await screen.findByText(PROGRESS)
    await userEvent.keyboard('{Enter}{Enter}')
    expect(uploads()).toHaveLength(1)
    gate.resolve(reply(201, REVIEW))
    await screen.findByText(/^Review of /)
  })

  it('admits after a while that the review is slow', async () => {
    const gate = deferred()
    open({ 'POST /api/cv-reviews': () => gate.promise })
    await chooseAndSend()
    expect(await screen.findByText(PROGRESS)).toBeInTheDocument()
    expect(await screen.findByText(SLOW, {}, { timeout: 3000 })).toBeInTheDocument()
    expect(SLOW).toBe('This is taking longer than usual. It can take up to ten minutes.')
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()
    gate.resolve(reply(201, REVIEW))
    await screen.findByText(/^Review of /)
  })

  it('polls the answer status only while its review is in flight, and says when it is next in line', async () => {
    const gate = deferred()
    open({
      'POST /api/cv-reviews': () => gate.promise,
      'GET /api/conversations/answer-status': [reply(200, { state: 'ANSWERING' }), reply(200, { state: 'WAITING' })],
    })
    await screen.findByRole('option', { name: 'Accountant' })
    await new Promise((resolve) => setTimeout(resolve, 350))
    expect(api.count('GET /api/conversations/answer-status')).toBe(0) // idle: no polling

    await chooseAndSend()
    expect(await screen.findByText(NEXT_IN_LINE, {}, { timeout: 3000 })).toBeInTheDocument()
    expect(NEXT_IN_LINE).toBe('Your review is next in line.')
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()

    gate.resolve(reply(201, REVIEW))
    await screen.findByText(/^Review of /)
    const polled = api.count('GET /api/conversations/answer-status')
    await new Promise((resolve) => setTimeout(resolve, 350))
    expect(api.count('GET /api/conversations/answer-status')).toBe(polled) // stopped with the review
  })

  it('carries on, unchanged, if the status call fails', async () => {
    const gate = deferred()
    open({
      'POST /api/cv-reviews': () => gate.promise,
      'GET /api/conversations/answer-status': reply(500, { status: 500, detail: 'Something went wrong. Please try again.' }),
    })
    await chooseAndSend()
    await screen.findByText(PROGRESS)
    await waitFor(() => expect(api.count('GET /api/conversations/answer-status')).toBeGreaterThan(0))
    expect(screen.getByText(PROGRESS)).toBeInTheDocument()
    expect(screen.queryByText('Something went wrong. Please try again.')).not.toBeInTheDocument()
    gate.resolve(reply(201, REVIEW))
    await screen.findByText(/^Review of /)
  })

  it('keeps running when the student goes to another screen, and shows the review on coming back', async () => {
    const gate = deferred()
    open({ 'POST /api/cv-reviews': () => gate.promise })
    await chooseAndSend()
    await screen.findByText(PROGRESS)

    const nav = screen.getByRole('navigation', { name: 'Main' })
    await userEvent.click(within(nav).getByRole('link', { name: 'Dashboard' }))
    expect(await screen.findByRole('heading', { name: 'Welcome' })).toBeInTheDocument()

    await userEvent.click(within(nav).getByRole('link', { name: 'CV Review' }))
    expect(await screen.findByText(PROGRESS)).toBeInTheDocument()
    expect(submit()).toBeDisabled()

    gate.resolve(reply(201, REVIEW))
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(uploads()).toHaveLength(1)
  })
})

describe('when no review is produced (UC-05 alternate flow; G-b point 6; G-e point 6)', () => {
  it.each(REFUSALS)('shows the server\'s words as sent for a %i: %s', async (status, detail) => {
    open({ 'POST /api/cv-reviews?careerId=C001': reply(status, { status, detail }) })
    const file = pdf('keep-me.pdf')
    await chooseAndSend(file, 'C001')

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent(detail)
    expect(screen.queryByText(/^Review of /)).not.toBeInTheDocument()
    expect(screen.queryByText(PROGRESS)).not.toBeInTheDocument()
    // Above the form, and the file and the career stay chosen so the student can simply try again (UC-05).
    expect(alert.compareDocumentPosition(input()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(screen.getByText(`keep-me.pdf · ${formatSize(file.size)}`)).toBeInTheDocument()
    expect(select()).toHaveValue('C001')
    expect(submit()).toBeEnabled()
  })

  it('says so, in the app\'s own words, when the platform cannot be reached', async () => {
    open({ 'POST /api/cv-reviews': () => Promise.reject(new TypeError('Failed to fetch')) })
    await chooseAndSend()
    expect(await screen.findByRole('alert')).toHaveTextContent(NETWORK_MESSAGE)
    expect(submit()).toBeEnabled()
  })

  it('clears the message when the next review is sent, and shows that review', async () => {
    open({
      'POST /api/cv-reviews': [
        reply(503, { status: 503, detail: 'A review could not be produced right now. Nothing was saved. Please try again.' }),
        reply(201, REVIEW),
      ],
    })
    await chooseAndSend()
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    await userEvent.click(submit())
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(uploads()).toHaveLength(2)
  })

  it('sends a student whose session has ended back to sign-in, with no message of its own', async () => {
    open({ 'POST /api/cv-reviews': reply(401, { status: 401, detail: 'A valid sign-in is required.' }) })
    await chooseAndSend()
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('leaves nothing of a review behind when the student signs out and the next one signs in', async () => {
    open({
      'POST /api/cv-reviews': reply(201, REVIEW),
      'POST /api/auth/login': reply(200, { accessToken: 't2', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' }),
    })
    await chooseAndSend()
    await screen.findByText(/^Review of /)

    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))
    await userEvent.type(await screen.findByLabelText('Email'), 'next@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'a-long-enough-passphrase')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await userEvent.click(
      within(await screen.findByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'CV Review' }),
    )

    expect(await screen.findByRole('heading', { level: 1, name: 'CV review' })).toBeInTheDocument()
    expect(screen.queryByText(/^Review of /)).not.toBeInTheDocument()
    expect(screen.queryByText(/Helped with data entry/)).not.toBeInTheDocument()
    expect(screen.getByText(NO_FILE)).toBeInTheDocument()
  })
})

describe('a file larger than 5 MB (the size check before sending)', () => {
  it('is not sent: the server\'s own words appear and the file stays chosen', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    const big = new File([new Uint8Array(MAX_FILE_BYTES + 1)], 'big.pdf', { type: 'application/pdf' })
    await chooseAndSend(big)

    expect(await screen.findByRole('alert')).toHaveTextContent(TOO_LARGE)
    expect(TOO_LARGE).toBe(
      'This file is larger than 5 MB, so it cannot be read. Upload a smaller copy of your CV as a PDF or Word (.docx) file.',
    )
    expect(uploads()).toHaveLength(0)
    expect(screen.getByText(`big.pdf · ${formatSize(big.size)}`)).toBeInTheDocument()
    expect(submit()).toBeEnabled()
  })

  it('sends a file of exactly 5 MB, which the server accepts', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    const edge = new File([new Uint8Array(MAX_FILE_BYTES)], 'edge.pdf', { type: 'application/pdf' })
    await chooseAndSend(edge)
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(uploads()).toHaveLength(1)
  })

  it('lets the student choose a smaller copy and send it, after which the message is gone', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await chooseAndSend(new File([new Uint8Array(MAX_FILE_BYTES + 1)], 'big.pdf', { type: 'application/pdf' }))
    await screen.findByRole('alert')
    await userEvent.upload(input(), pdf('small.pdf'))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    await userEvent.click(submit())
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(uploads()).toHaveLength(1)
  })

  it('reads 5 MB as 5 * 1024 * 1024 bytes, as the server does', () => {
    expect(MAX_FILE_BYTES).toBe(5_242_880)
    expect(formatSize(MAX_FILE_BYTES)).toBe('5.0 MB')
  })
})

describe('by keyboard (design-system.md: visible focus, every control reachable)', () => {
  it('reaches the file input, the career and the button in order, and sends with Enter', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) })
    await screen.findByRole('option', { name: 'Accountant' })
    await userEvent.upload(input(), pdf())

    input().focus()
    expect(input()).toHaveFocus()
    await userEvent.tab()
    expect(select()).toHaveFocus()
    await userEvent.tab()
    expect(submit()).toHaveFocus()
    await userEvent.keyboard('{Enter}')
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(uploads()).toHaveLength(1)
  })

  it('makes the review a labelled section with headings and lists a screen reader can move between', async () => {
    open({ 'POST /api/cv-reviews?careerId=C002': reply(201, WITH_CAREER) })
    await chooseAndSend(pdf(), 'C002')
    const review = await screen.findByRole('region', { name: /^Review of / })
    expect(within(review).getAllByRole('heading').map((heading) => heading.tagName)).toEqual(['H2', 'H3', 'H3', 'H3', 'H3'])
    expect(within(review).getAllByRole('region')).toHaveLength(4)
  })
})

// ===== Stage 3: past reviews, the opened review, and the career chosen from a recommendation ======================

/** What the server lists for a past review (G-h point 1): identifier, time and career. Nothing of the CV or the feedback. */
const PAST = [
  { cvReviewId: 8, createdAt: '2026-10-11T08:00:00Z', career: CAREERS[1] },
  { cvReviewId: 7, createdAt: '2026-10-10T09:41:00Z', career: null },
]
const pastSection = () => screen.getByRole('region', { name: PAST_REVIEWS })

describe('past reviews (G-h point 1; specification Part 6, R7)', () => {
  it('says so when there are none, and shows no list', async () => {
    open()
    expect(await screen.findByText(NO_PAST_REVIEWS)).toBeInTheDocument()
    expect(within(pastSection()).queryByRole('list')).not.toBeInTheDocument()
  })

  it('lists them newest first as the server sends them, each a link to its own read-only screen', async () => {
    open({ 'GET /api/cv-reviews': reply(200, PAST) })
    const links = await within(await screen.findByRole('region', { name: PAST_REVIEWS })).findAllByRole('link')

    expect(links.map((link) => link.textContent)).toEqual([
      `${formatWhen('2026-10-11T08:00:00Z')} · Software Engineer`,
      `${formatWhen('2026-10-10T09:41:00Z')} · No target career`,
    ])
    expect(links.map((link) => link.getAttribute('href'))).toEqual(['/cv-review/8', '/cv-review/7'])
    expect(pastReviewLabel(PAST[1].createdAt, PAST[1].career)).toBe(links[1].textContent)
  })

  it('offers nothing to do to a past review but to open it: no delete, export, rename, share or re-run', async () => {
    open({ 'GET /api/cv-reviews': reply(200, PAST) })
    await within(await screen.findByRole('region', { name: PAST_REVIEWS })).findAllByRole('link')
    expect(within(pastSection()).queryAllByRole('button')).toHaveLength(0)
    expect(pastSection().textContent).not.toMatch(/delete|remove|export|download|rename|share|again|re-?run/i)
    // And no file name, extracted text or feedback: the list is an identifier, a time and a career.
    expect(pastSection().textContent).not.toMatch(/\.pdf|\.docx|Helped with data entry/)
  })

  it('adds a review to the list as soon as it has been made, by reading the list again', async () => {
    open({
      'GET /api/cv-reviews': [reply(200, []), reply(200, [{ cvReviewId: 7, createdAt: REVIEW.createdAt, career: null }])],
      'POST /api/cv-reviews': reply(201, REVIEW),
    })
    expect(await screen.findByText(NO_PAST_REVIEWS)).toBeInTheDocument()

    await chooseAndSend()
    const link = await within(pastSection()).findByRole('link')

    expect(link).toHaveAttribute('href', '/cv-review/7')
    expect(screen.queryByText(NO_PAST_REVIEWS)).not.toBeInTheDocument()
    expect(api.count('GET /api/cv-reviews')).toBe(2)
  })

  it('shows the server\'s message when the list cannot be read, and the form still works', async () => {
    open({
      'GET /api/cv-reviews': reply(500, { status: 500, detail: 'Something went wrong. Please try again.' }),
      'POST /api/cv-reviews': reply(201, REVIEW),
    })
    expect(await within(await screen.findByRole('region', { name: PAST_REVIEWS })).findByText('Something went wrong. Please try again.')).toBeInTheDocument()
    await chooseAndSend()
    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
  })
})

describe('an opened review (G-h point 1: read-only; G-h acceptance test 2)', () => {
  it('shows the stored review as the server sent it, its documents and the outside-Kenya line', async () => {
    open({ 'GET /api/cv-reviews/8': reply(200, WITH_CAREER) }, { path: '/cv-review/8' })

    expect(await screen.findByRole('heading', { level: 2, name: `Review of ${formatWhen(WITH_CAREER.createdAt)}` })).toBeInTheDocument()
    expect(screen.getByText('Target career: Software Engineer')).toBeInTheDocument()
    expect(screen.getByText('Work experience: the line "Helped with data entry duties". Say what you did and what came of it.')).toBeInTheDocument()
    expect(screen.getByText('Programming: shown, in the line "Built a web app in Django for the campus library"')).toBeInTheDocument()
    expect(screen.getByText('Critical Thinking: not clearly shown in the CV')).toBeInTheDocument()
    expect(screen.getByText(OUTSIDE_KENYA)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sources and credits' })).toBeInTheDocument()
  })

  it('is only a read: one GET, no write of any kind, so opening a review stores nothing', async () => {
    open({ 'GET /api/cv-reviews/7': reply(200, REVIEW) }, { path: '/cv-review/7' })
    await screen.findByText(/^Review of /)

    expect(api.calls.filter((call) => !call.startsWith('GET '))).toEqual([])
    expect(api.count('GET /api/cv-reviews/7')).toBe(1)
    expect(api.unexpected).toEqual([])
  })

  it('has no control but the link to a new review and the way into a conversation about it: no file input, nothing to delete or re-run', async () => {
    open({ 'GET /api/cv-reviews/7': reply(200, REVIEW) }, { path: '/cv-review/7' })
    await screen.findByText(/^Review of /)

    expect(within(main()).getAllByRole('button').map((button) => button.textContent)).toEqual(['Discuss this review'])
    expect(screen.queryByLabelText('Your CV')).not.toBeInTheDocument()
    expect(within(main()).getAllByRole('link').map((link) => link.textContent)).toEqual([START_NEW_REVIEW, 'Sources and credits'])
    expect(main().textContent).not.toMatch(/delete|export|download|rename|share|again|re-?run/i)
  })

  it('takes the student back to the form with "Start a new review"', async () => {
    open({ 'GET /api/cv-reviews/7': reply(200, REVIEW) }, { path: '/cv-review/7' })
    await screen.findByText(/^Review of /)

    await userEvent.click(screen.getByRole('link', { name: START_NEW_REVIEW }))

    expect(await screen.findByLabelText('Your CV')).toBeInTheDocument()
    expect(screen.queryByText(/^Review of /)).not.toBeInTheDocument()
  })

  it('shows the server\'s own message, as sent, for a review that is not the student\'s, and offers a new one', async () => {
    open({ 'GET /api/cv-reviews/99': reply(404, { status: 404, detail: 'CV review not found.' }) }, { path: '/cv-review/99' })

    expect(await screen.findByRole('alert')).toHaveTextContent('CV review not found.')
    expect(screen.getByRole('link', { name: START_NEW_REVIEW })).toBeInTheDocument()
    expect(screen.queryByText(/^Review of /)).not.toBeInTheDocument()
  })

  it('never shows the extracted text, a score or any percentage', async () => {
    open({ 'GET /api/cv-reviews/8': reply(200, WITH_CAREER) }, { path: '/cv-review/8' })
    await screen.findByText(/^Review of /)

    expect(main().textContent).not.toMatch(/%|\bscore|rating|rated|percent|\bmatch|\bfit\b|\bATS\b|chance|\d+\s*\/\s*\d+|\d+ of \d+/i)
    expect(main().textContent).not.toContain('Wanjiru')
  })

  it('keeps the CV Review entry current in the navigation, and the heading a level-one heading', async () => {
    open({ 'GET /api/cv-reviews/7': reply(200, REVIEW) }, { path: '/cv-review/7' })
    await screen.findByText(/^Review of /)

    expect(screen.getByRole('heading', { level: 1, name: 'CV review' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'CV Review' })).toHaveAttribute('aria-current', 'page')
  })
})

describe('a career chosen from a recommendation (G-b point 3 and acceptance test 8; RS1)', () => {
  const from = (careerId) => ({ path: { pathname: '/cv-review', state: { careerId } } })

  it('opens with that career chosen, and sends nothing', async () => {
    open({}, from('C002'))

    await waitFor(() => expect(select()).toHaveValue('C002'))
    expect(screen.getByRole('option', { name: 'Software Engineer' }).selected).toBe(true)
    expect(uploads()).toHaveLength(0)
    expect(submit()).toBeDisabled()
  })

  it('leaves "No target career" when the career is not on the active list (unknown, or retired since)', async () => {
    open({}, from('C999'))

    await screen.findByRole('option', { name: 'Accountant' })
    expect(select()).toHaveValue('')
  })

  it('sends no career at all when the requested one is not on the list: a stale id is never sent', async () => {
    open({ 'POST /api/cv-reviews': reply(201, REVIEW) }, from('C999'))
    await screen.findByRole('option', { name: 'Accountant' })

    await userEvent.upload(input(), pdf())
    await userEvent.click(submit())

    expect(await screen.findByText(/^Review of /)).toBeInTheDocument()
    expect(uploads()[0][0]).toBe('/api/cv-reviews')
  })

  it('leaves "No target career" when it is opened any other way', async () => {
    open()
    await screen.findByRole('option', { name: 'Accountant' })
    expect(select()).toHaveValue('')
  })

  it('asks for that career in the review it sends, as the query parameter and nothing else', async () => {
    open({ 'POST /api/cv-reviews?careerId=C002': reply(201, WITH_CAREER) }, from('C002'))
    await waitFor(() => expect(select()).toHaveValue('C002'))

    await userEvent.upload(input(), pdf())
    await userEvent.click(submit())

    expect(await screen.findByText('Target career: Software Engineer')).toBeInTheDocument()
    expect(uploads()[0][0]).toBe('/api/cv-reviews?careerId=C002')
  })
})
