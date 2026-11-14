import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { CLOSE_HEADING, CLOSE_LOADING, CLOSE_NONE } from '../aspiration.js'
import { CHECK_ENTRY_DESCRIPTION, CHECK_HEADING } from '../interestText.js'
import { MORE_CLOSE, MORE_LINKED } from '../recommendationsText.js'
import { LIST_HEADING, PANEL_TAKE } from '../interestText.js'
import { NETWORK_MESSAGE } from '../errors.js'
import {
  ACTIVITIES_LABEL,
  KNOWLEDGE_LABEL,
  TOOLS_LABEL,
  ASK_IN_CHAT,
  EDIT_PROFILE,
  LOADING,
  THE_WORK_I_WANT,
  PRACTISE_AN_INTERVIEW,
  REVIEW_MY_CV,
  DIFFERENT_HEADING,
  DIRECTIONS_HEADING,
  INTERESTED,
  NOT_FOR_ME,
  SET_ASIDE_HEADING,
  SHOW_AGAIN,
  SUBTITLE,
  TAKE_HEADING,
  reasonsLine,
  WHY_HEADING,
  chatQuestion,
  setAsideNow,
} from '../recommendationsText.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

// The server's own words, as sent (the specification, Part 4).
const INSUFFICIENT =
  'Recommendations need your programme and at least one skill. Add them to your profile, then come back.'
const NO_NOTE = 'You have not saved a note about what you enjoy. Add one on your profile to see careers close to it.'
const UNAVAILABLE =
  'Recommendations are temporarily unavailable. Nothing was saved. Please try again in a few minutes.'

const EXAM_NOTE =
  "You said: Avoid extra professional or licensure exams after my degree. This career's recorded route: “CPA(K): KASNEB sets the curriculum and examinations, and completing the course is required for ICPAK registration.”"
const INTERNSHIP_NOTE =
  "You said: Avoid a compulsory internship or pupillage after my degree. This career's recorded route: “Medical Practitioners and Dentists Act: full registration needs a recognised degree and internship.”"

/** A result as the server sends it: the eight fields and no others. */
function career(rank, title, extra = {}) {
  return {
    rank,
    careerId: `C0${rank}0`,
    title,
    industry: `Industry of ${title}`,
    description: `What a ${title} does, in the dataset's words.`,
    requiredSkills: [`Skill A of ${title}`, `Skill B of ${title}`],
    entryRoutes: `How to become a ${title}, as recorded.`,
    routeNotes: [],
    ...extra,
  }
}

const FIVE = [
  career(1, 'Accountant', { routeNotes: [EXAM_NOTE] }),
  career(2, 'Actuary'),
  career(3, 'Medical Practitioner', { routeNotes: [INTERNSHIP_NOTE] }),
  career(4, 'Statistical Assistant'),
  career(5, 'Software Engineer'),
]

let api

function open(routes, { path = '/careers', strict = false } = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }),
    // a student who has kept no note about what they enjoy (Decision 73), unless a test says otherwise
    'POST /api/recommendations/aspiration': reply(409, { status: 409, detail: NO_NOTE }),
    // Decision 142: a student about whom nothing is known yet has no directions beyond the catalogue, unless a test says otherwise
    'POST /api/recommendations/directions': reply(409, { status: 409, detail: INSUFFICIENT }),
    ...routes,
  })
  const tree = (
    <MemoryRouter initialEntries={[path]}>
      <App />
      <LocationState />
    </MemoryRouter>
  )
  return render(strict ? <StrictMode>{tree}</StrictMode> : tree)
}

/** What the router carries with the current entry, so a test can see that a draft is not left behind. */
function LocationState() {
  const location = useLocation()
  // Not <output>: its implicit role is "status", which the loading message also has.
  return <span data-testid="location-state">{JSON.stringify(location.state)}</span>
}

// The two rankings are POSTs because the first stores its result; neither changes anything the student keeps.
const READS = [
  'POST /api/recommendations',
  'POST /api/recommendations/aspiration',
  'POST /api/recommendations/interests',
  'POST /api/recommendations/directions',
]
// The careers' own headings: the third list's heading (Decision 83) is a heading of its own, with or without careers under it.
const careerHeadings = () => screen.getAllByRole('heading', { level: 2 }).filter((h) => h.textContent !== LIST_HEADING)
const ranked = (results = FIVE) => ({ 'POST /api/recommendations': reply(200, { results }) })
const card = (name) => screen.getByRole('button', { name: new RegExp(name) })

afterEach(() => {
  expect(api.unexpected, 'the screen asked for nothing it should not').toEqual([])
})

describe('the Recommendations screen (FR-04, UC-04; Figure 4.12)', () => {
  it('asks for the ranking once, when it is opened, and shows five careers in rank order', async () => {
    open(ranked())

    expect(await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })).toBeInTheDocument()
    expect(screen.getByText(SUBTITLE)).toBeInTheDocument()
    expect(careerHeadings().map((h) => h.textContent)).toEqual([
      // a card is one line: its number, the career and its field (Sprint 8E.3)
      '1Accountant · Industry of Accountant',
      '2Actuary · Industry of Actuary',
      '3Medical Practitioner · Industry of Medical Practitioner',
      '4Statistical Assistant · Industry of Statistical Assistant',
      '5Software Engineer · Industry of Software Engineer',
    ])
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('has a quiet Edit profile link to the profile, the way back for UC-04: a tonal pill, not the one filled button (Decision 125)', async () => {
    open(ranked())
    const link = await screen.findByRole('link', { name: EDIT_PROFILE })
    expect(link).toHaveAttribute('href', '/you')
    expect(link.className).toContain('bg-grouped')
    expect(link.className).toContain('rounded-full')
    expect(link.className).not.toContain('bg-action')
    expect(link.querySelector('svg')).toHaveAttribute('aria-hidden', 'true')
  })

  it('shows what sets a career apart: its knowledge areas, work activities and tools (Decision 98, D2)', async () => {
    const results = [
      career(1, 'Accountant', {
        knowledge: ['Economics and Accounting', 'Law and Government'],
        activities: ['Examine financial records'],
        tools: ['Intuit QuickBooks'],
      }),
      ...FIVE.slice(1),
    ]
    open(ranked(results))
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    expect(screen.getByRole('list', { name: KNOWLEDGE_LABEL })).toHaveTextContent('Economics and Accounting')
    expect(screen.getByRole('list', { name: ACTIVITIES_LABEL })).toHaveTextContent('Examine financial records')
    expect(screen.getByRole('list', { name: TOOLS_LABEL })).toHaveTextContent('Intuit QuickBooks')
    // a career with none of them shows no empty heading
    await userEvent.setup().click(card('Actuary'))
    expect(screen.getAllByRole('heading', { name: KNOWLEDGE_LABEL })).toHaveLength(1)
  })

  it('opens the first card and closes the others', async () => {
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    expect(card('Accountant')).toHaveAttribute('aria-expanded', 'true')
    for (const title of ['Actuary', 'Medical Practitioner', 'Statistical Assistant', 'Software Engineer']) {
      expect(card(title)).toHaveAttribute('aria-expanded', 'false')
    }
    // one card's details are open (the third list's section is a region too, with or without careers under it)
    expect(screen.getAllByRole('region').filter((region) => region.id.endsWith('-details'))).toHaveLength(1)
  })

  it('shows on an open card exactly the listed fields, and on a closed one the number, the career and its field on one line', async () => {
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    const details = screen.getByRole('region', { name: /Accountant/ })
    expect(within(details).getByText("What a Accountant does, in the dataset's words.")).toBeInTheDocument()
    expect(within(details).getByRole('heading', { level: 3, name: 'Required skills' })).toBeInTheDocument()
    expect(within(details).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Skill A of Accountant',
      'Skill B of Accountant',
    ])
    expect(within(details).getByRole('heading', { level: 3, name: 'Kenyan routes' })).toBeInTheDocument()
    expect(within(details).getByText('How to become a Accountant, as recorded.')).toBeInTheDocument()

    // A closed card has no description or route: only what is on its header.
    expect(screen.queryByText("What a Actuary does, in the dataset's words.")).not.toBeInTheDocument()
    expect(screen.queryByText('How to become a Actuary, as recorded.')).not.toBeInTheDocument()
    expect(card('Actuary')).toHaveTextContent('Industry of Actuary')
    // the skills are in the card's body, opened, not repeated on its line (Sprint 8E.3)
    expect(card('Actuary')).not.toHaveTextContent('Skill A of Actuary')
  })

  it('opens and closes a card with the keyboard alone', async () => {
    const user = userEvent.setup()
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    card('Actuary').focus()
    await user.keyboard('{Enter}')
    expect(card('Actuary')).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByText("What a Actuary does, in the dataset's words.")).toBeInTheDocument()
    await user.keyboard(' ')
    expect(card('Actuary')).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByText("What a Actuary does, in the dataset's words.")).not.toBeInTheDocument()
  })

  it('lets each card open and close on its own', async () => {
    const user = userEvent.setup()
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    await user.click(card('Software Engineer'))
    await user.click(card('Accountant'))

    expect(card('Software Engineer')).toHaveAttribute('aria-expanded', 'true')
    expect(card('Accountant')).toHaveAttribute('aria-expanded', 'false')
    expect(card('Actuary')).toHaveAttribute('aria-expanded', 'false')
  })

  it('shows no score, percentage, label, save, history, sort or refresh control', async () => {
    const user = userEvent.setup()
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    for (const title of ['Actuary', 'Medical Practitioner', 'Statistical Assistant', 'Software Engineer']) {
      await user.click(card(title))
    }

    const main = screen.getByRole('main')
    expect(main.textContent).not.toMatch(/score|similar|percent|%|match|\bfit\b|save|bookmark|past recommendations|previous|sort|filter|refresh|competitive/i)
    // The only buttons are the five card headers and, on each open card, "Why this might suit you" (Decision 94 option 6): nothing
    // to save, sort or refresh. A student whose memory is off has no marks to press.
    expect(within(main).getAllByRole('button').map((button) => button.getAttribute('aria-expanded'))).toEqual(
      // the headers expand; "Why this might suit you" opens a sheet and expands nothing (T-10)
      Array(5).fill(['true', null]).flat(),
    )
    expect(within(main).getAllByRole('button', { name: WHY_HEADING })).toHaveLength(5)
    // The only links are the way back to the profile and, per open card, interview practice and the CV review of that career
    // and "Ask in chat": each opens a module with the career, and none shows a result. A student who has not taken the interest
    // check is also invited to (Decision 83).
    expect(within(main).getAllByRole('link').map((link) => link.textContent)).toEqual([
      THE_WORK_I_WANT,
      EDIT_PROFILE,
      // the interest check's entry, at the top of the Careers screen (T-04)
      `${CHECK_HEADING}${CHECK_ENTRY_DESCRIPTION}`,
      ...Array(5).fill([PRACTISE_AN_INTERVIEW, REVIEW_MY_CV, ASK_IN_CHAT]).flat(),
      PANEL_TAKE,
    ])
  })

  it('shows a route note exactly as the server sent it, and none on a career without one', async () => {
    const user = userEvent.setup()
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    await user.click(card('Actuary'))
    await user.click(card('Medical Practitioner'))

    expect(within(screen.getByRole('region', { name: /Accountant/ })).getByText(EXAM_NOTE)).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: /Medical Practitioner/ })).getByText(INTERNSHIP_NOTE)).toBeInTheDocument()
    const actuary = screen.getByRole('region', { name: /Actuary/ })
    expect(actuary.textContent).not.toContain('You said')
  })

  it('shows two notes, one per preference, when the server sends two', async () => {
    const both = [EXAM_NOTE.replace('CPA(K): KASNEB sets', 'Practising requires'), INTERNSHIP_NOTE]
    open(ranked([career(1, 'Nurse', { routeNotes: both }), ...FIVE.slice(1)]))

    const details = await screen.findByRole('region', { name: /Nurse/ })
    expect(within(details).getAllByText(/^You said:/)).toHaveLength(2)
  })

  it('shows Practise an interview, Review my CV and Ask in chat as links, none of them marked Not available yet', async () => {
    open(ranked())
    const details = await screen.findByRole('region', { name: /Accountant/ })

    // The interview module is built (item G3): a link to its screen, which has the career chosen (G-c acceptance test 2).
    const interview = within(details).getByRole('link', { name: PRACTISE_AN_INTERVIEW })
    expect(interview).toHaveAttribute('href', '/interview')
    expect(interview.closest('[aria-disabled="true"]')).toBeNull()
    expect(details.textContent).not.toContain('Not available yet')
    // The CV review is built (Sprint 3): a link to its screen, worded as G-b words it, and no "Not available yet".
    const review = within(details).getByRole('link', { name: REVIEW_MY_CV })
    expect(review).toHaveAttribute('href', '/cv')
    expect(review.closest('[aria-disabled="true"]')).toBeNull()
    expect(REVIEW_MY_CV).toBe('Coach my CV for this career')
    expect(within(details).getByRole('link', { name: ASK_IN_CHAT })).toHaveAttribute('href', '/assistant')
  })

  it('writes "Top 3 careers" when only three are active', async () => {
    open(ranked(FIVE.slice(0, 3)))
    expect(await screen.findByRole('heading', { level: 1, name: 'Top 3 careers in rank order' })).toBeInTheDocument()
    expect(careerHeadings()).toHaveLength(3)
  })

  it('makes one request even where React runs the effect twice (development)', async () => {
    open(ranked(), { strict: true })

    expect(await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })).toBeInTheDocument()
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('makes a new request on each visit, since there is no history', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'GET /api/conversations': reply(200, []) })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    const tabs = within(screen.getByRole('navigation', { name: 'Main' }))
    await user.click(tabs.getByRole('link', { name: 'Assistant' }))
    await screen.findByRole('heading', { level: 1, name: 'Assistant' })
    await user.click(tabs.getByRole('link', { name: 'Careers' }))
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    expect(api.count('POST /api/recommendations')).toBe(2)
  })
})

describe('the Recommendations screen while waiting and when it cannot show careers', () => {
  it('says it is ranking while the request is out, with the way back to the profile already there', async () => {
    const held = deferred()
    open({ 'POST /api/recommendations': () => held.promise })

    expect(await screen.findByRole('status')).toHaveTextContent(LOADING)
    expect(screen.getByRole('heading', { level: 1, name: 'Recommendations' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: EDIT_PROFILE })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Careers in rank order' })).not.toBeInTheDocument()

    held.resolve(reply(200, { results: FIVE }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })).toBeInTheDocument()
  })

  it('directs a student whose profile is not enough to the profile, in the server\'s words', async () => {
    open({ 'POST /api/recommendations': reply(409, { detail: INSUFFICIENT }) })

    expect(await screen.findByText(INSUFFICIENT)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: EDIT_PROFILE })).toHaveAttribute('href', '/you')
    expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('shows the server\'s unavailable message and no careers, and does not try again by itself', async () => {
    open({ 'POST /api/recommendations': reply(503, { detail: UNAVAILABLE }) })

    expect(await screen.findByRole('alert')).toHaveTextContent(UNAVAILABLE)
    expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0)
    expect(screen.getByRole('link', { name: EDIT_PROFILE })).toBeInTheDocument()
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('says so when the platform cannot be reached', async () => {
    open({ 'POST /api/recommendations': () => Promise.reject(new Error('offline')) })

    // a read is tried once more after a short pause before the screen says so (ledger V-31)
    expect(await screen.findByRole('alert', {}, { timeout: 4000 })).toHaveTextContent(NETWORK_MESSAGE)
    expect(api.calls.filter((c) => c === 'POST /api/recommendations')).toHaveLength(2)
    expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0)
  })

  it('does not disturb the screen the student went to when an answer arrives late', async () => {
    const user = userEvent.setup()
    const held = deferred()
    open({ 'POST /api/recommendations': () => held.promise, 'GET /api/conversations': reply(200, []) })
    await screen.findByRole('status')

    await user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Assistant' }))
    held.resolve(reply(200, { results: FIVE }))
    await waitFor(() => expect(screen.getByRole('link', { name: 'New conversation' })).toBeInTheDocument())

    expect(screen.queryByRole('heading', { name: 'Top five careers in rank order' })).not.toBeInTheDocument()
  })
})

describe('"Coach my CV for this career" (G-b point 3 and acceptance test 8; RS1; Decision 98)', () => {
  const careers = (list) => ({
    'GET /api/careers': reply(200, list),
    'GET /api/cv-coaching': reply(200, []),
    'GET /api/job-descriptions': reply(200, []),
  })

  it('opens the CV Coaching screen with that career chosen, and sends nothing', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...careers(FIVE.map((c) => ({ careerId: c.careerId, title: c.title }))) })
    await screen.findByRole('region', { name: /Accountant/ })
    // Only the first card is open on arrival; open the second.
    await user.click(card('Actuary'))
    const actuary = await screen.findByRole('region', { name: /Actuary/ })

    await user.click(within(actuary).getByRole('link', { name: REVIEW_MY_CV }))

    expect(await screen.findByRole('heading', { level: 1, name: 'CV coaching' })).toBeInTheDocument()
    await waitFor(() => expect(screen.getByLabelText('Career (optional)')).toHaveTextContent('Actuary'))
    // Nothing was reviewed: no write of any kind except the recommendation that opened the first screen.
    expect(api.calls.filter((call) => call.startsWith('POST') && !READS.includes(call))).toEqual([])
  })

  it('does not put the career in the address, and does not leave it in the history entry', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...careers(FIVE.map((c) => ({ careerId: c.careerId, title: c.title }))) })
    const details = await screen.findByRole('region', { name: /Accountant/ })

    await user.click(within(details).getByRole('link', { name: REVIEW_MY_CV }))
    await screen.findByRole('heading', { level: 1, name: 'CV coaching' })

    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
    expect(screen.getByLabelText('Career (optional)')).toHaveTextContent('Accountant')
    expect(api.calls.some((call) => /C010/.test(call))).toBe(false)
  })

  it('leaves "No career" chosen when the career is no longer on the active list', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...careers([{ careerId: 'C020', title: 'Actuary' }]) })
    const details = await screen.findByRole('region', { name: /Accountant/ })

    await user.click(within(details).getByRole('link', { name: REVIEW_MY_CV }))

    await waitFor(() => expect(screen.getByLabelText('Career (optional)')).toBeEnabled())
    expect(screen.getByLabelText('Career (optional)')).toHaveTextContent('No career')
  })
})

describe('"Practise an interview" (UC-04 link; G-c point 7 and acceptance test 2)', () => {
  const interview = (list) => ({
    'GET /api/careers': reply(200, list),
    'GET /api/job-descriptions': reply(200, []),
    'GET /api/interviews': reply(200, { sessions: [], earlier: [] }),
    'GET /api/interviews/progress': reply(200, { sessions: 0, practised: [], returning: [] }),
    'GET /api/record': reply(200, { entries: [], stories: [], maxEntries: 60 }),
  })

  it('opens interview practice with that career chosen, and starts nothing', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...interview(FIVE.map((c) => ({ careerId: c.careerId, title: c.title }))) })
    await screen.findByRole('region', { name: /Accountant/ })
    await user.click(card('Actuary'))
    const actuary = await screen.findByRole('region', { name: /Actuary/ })

    await user.click(within(actuary).getByRole('link', { name: PRACTISE_AN_INTERVIEW }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Interview practice' })).toBeInTheDocument()
    await waitFor(() => expect(screen.getByLabelText('Career to practise for')).toHaveTextContent('Actuary'))
    // Only choosing happened: no session was started, and the career is neither in the address nor left in the history entry.
    expect(api.calls.filter((call) => call.startsWith('POST') && !READS.includes(call))).toEqual([])
    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
    expect(api.calls.some((call) => /C020/.test(call))).toBe(false)
  })

  it('leaves no career chosen when it is no longer on the active list', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...interview([{ careerId: 'C020', title: 'Actuary' }]) })
    const details = await screen.findByRole('region', { name: /Accountant/ })

    await user.click(within(details).getByRole('link', { name: PRACTISE_AN_INTERVIEW }))

    await waitFor(() => expect(screen.getByLabelText('Career to practise for')).toBeEnabled())
    expect(screen.getByLabelText('Career to practise for')).not.toHaveTextContent(/Actuary|Accountant/)
    // nothing is chosen, so Start practice says so when pressed and starts nothing (T-03)
    await user.click(screen.getByRole('button', { name: 'Start practice' }))
    expect(screen.getByText('Choose a career first.')).toBeInTheDocument()
    expect(api.calls.some((call) => call.startsWith('POST /api/interviews'))).toBe(false)
  })
})

describe('"Ask in chat" (UC-04 link; G-c point 7 and acceptance test 8)', () => {
  const guidance = { 'GET /api/conversations': reply(200, []) }

  it('opens a new conversation with an editable question in the box, and sends nothing', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...guidance })
    const details = await screen.findByRole('region', { name: /Accountant/ })

    await user.click(within(details).getByRole('link', { name: ASK_IN_CHAT }))

    const box = await screen.findByRole('textbox', { name: 'Your question' })
    expect(box).toHaveValue(chatQuestion('Accountant'))
    expect(box).toHaveValue('Tell me about the Accountant career: what the work involves and how to enter it.')
    expect(screen.getByRole('button', { name: 'Send' })).toBeEnabled()
    // Nothing was created and nothing was asked: only the list of conversations was read.
    expect(api.count('POST /api/conversations')).toBe(0)
    expect(api.calls.filter((call) => call.startsWith('POST') && !READS.includes(call))).toEqual([])
    expect(screen.queryByRole('list', { name: 'Messages' })?.children ?? []).toHaveLength(0)

    // It is a draft: the student can change it.
    await user.type(box, ' Also: what about pay?')
    expect(box).toHaveValue(`${chatQuestion('Accountant')} Also: what about pay?`)
  })

  it('does not leave the draft behind in the history entry, so a reload starts with an empty box', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...guidance })
    const details = await screen.findByRole('region', { name: /Accountant/ })
    expect(screen.getByTestId('location-state')).toHaveTextContent('null')

    await user.click(within(details).getByRole('link', { name: ASK_IN_CHAT }))
    await screen.findByRole('textbox', { name: 'Your question' })

    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
    expect(screen.getByRole('textbox', { name: 'Your question' })).toHaveValue(chatQuestion('Accountant'))
  })

  it('leaves an empty box when the chat is opened any other way', async () => {
    open(guidance, { path: '/assistant' })

    expect(await screen.findByRole('textbox', { name: 'Your question' })).toHaveValue('')
  })

  it('names the career it was opened from, whichever card it was', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...guidance })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    await user.click(card('Software Engineer'))

    const details = screen.getByRole('region', { name: /Software Engineer/ })
    await user.click(within(details).getByRole('link', { name: ASK_IN_CHAT }))

    expect(await screen.findByRole('textbox', { name: 'Your question' })).toHaveValue(chatQuestion('Software Engineer'))
  })

  // ===== Decision 73: Careers close to what you said you enjoy ========================================================

  // the lists after the top careers are one at a time behind a segmented control (T-09): the one close to the note is its second tab
  const showClose = async () => userEvent.click(await screen.findByRole('tab', { name: MORE_CLOSE }))

  const WILDLIFE = [
    career(1, 'Conservation Scientist', { careerId: 'C480' }),
    career(2, 'Accountant', { careerId: 'C020' }), // already in the first list: not shown again
    career(3, 'Forester', { careerId: 'C470' }),
  ]

  it('shows nothing for the note when the student kept none: no heading, no empty list, no message', async () => {
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    await waitFor(() => expect(api.count('POST /api/recommendations/aspiration')).toBe(1))

    expect(screen.queryByRole('heading', { name: CLOSE_HEADING })).not.toBeInTheDocument()
    expect(screen.queryByText(NO_NOTE)).not.toBeInTheDocument()
  })

  it('shows the careers close to the kept note after the main list, without repeating a career the main list has', async () => {
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(200, { results: WILDLIFE }) })

    await showClose()
    expect(await screen.findByRole('heading', { level: 2, name: CLOSE_HEADING })).toBeInTheDocument()
    const list = await screen.findByRole('list', { name: CLOSE_HEADING })
    const titles = within(list).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)
    expect(titles).toEqual([
      expect.stringMatching(/^1Conservation Scientist/),
      expect.stringMatching(/^2Forester/),
    ])
    expect(within(list).queryByText(/Accountant/)).not.toBeInTheDocument()
    // the main list is exactly what it was
    expect(screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)).toContain(CLOSE_HEADING)
    expect(screen.getByRole('list', { name: 'Careers in rank order' })).toBeInTheDocument()
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('says so when everything close to the note is already in the main list', async () => {
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(200, { results: [FIVE[0], FIVE[1]] }) })

    await showClose()
    expect(await screen.findByText(CLOSE_NONE)).toBeInTheDocument()
  })

  it("opens a second-list card on its own, apart from the first list's", async () => {
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(200, { results: WILDLIFE }) })
    const user = userEvent.setup()
    await showClose()
    const toggle = await screen.findByRole('button', { name: /Conservation Scientist/ })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')

    await user.click(toggle)

    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('button', { name: /Accountant/ })).toHaveAttribute('aria-expanded', 'true') // the first list's own first card
    expect(document.getElementById('close-1-details')).not.toBeNull()
    expect(document.getElementById('career-1-details')).not.toBeNull()
  })

  it('shows a failure of the second list as its own message and leaves the main list alone', async () => {
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(503, { status: 503, detail: UNAVAILABLE }) })

    await showClose()
    expect(await screen.findByText(UNAVAILABLE)).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Careers in rank order' })).toBeInTheDocument()
  })

  it('does not ask for the second list when the main list could not be made', async () => {
    open({ 'POST /api/recommendations': reply(409, { status: 409, detail: INSUFFICIENT }) })

    expect(await screen.findByText(INSUFFICIENT)).toBeInTheDocument()
    expect(api.count('POST /api/recommendations/aspiration')).toBe(0)
  })

  it('names no score, percentage, match or fit anywhere on the screen (FR-04 non-outputs)', async () => {
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(200, { results: WILDLIFE }) })
    await showClose()
    await screen.findByRole('heading', { level: 2, name: CLOSE_HEADING })

    expect(document.body.textContent).not.toMatch(/(score|percent|match|fit)|%/i)
    expect(CLOSE_LOADING).not.toMatch(/score|match|fit/i)
  })
})

// ===== Decision 83: Careers linked to your interests ================================================================

const REASON = (soc) =>
  `Why it is listed: your strongest interests are investigating: studying and working out answers to problems (Investigative) and organising information, records and procedures (Conventional). The O*NET database, from the United States, rates the closest occupation it describes (${soc}) highest on investigating: studying and working out answers to problems (Investigative) and organising information, records and procedures (Conventional).`

const LINKED = [
  career(1, 'Data Analyst', { careerId: 'C330', reason: REASON('Data Scientists') }),
  career(2, 'Accountant', { careerId: 'C020', reason: REASON('Accountants and Auditors') }), // already in the first list
  career(3, 'Statistician', { careerId: 'C340', reason: REASON('Statisticians') }),
]
const linkedList = (results = LINKED) => ({
  'POST /api/recommendations/interests': reply(200, { takenAt: '2026-10-22T08:30:00Z', results }),
})

describe('Careers linked to your interests (Decision 83(b), (g)(5))', () => {
  it('invites a student who has not taken the check to take it, and says nothing else about it', async () => {
    open(ranked())

    const heading = await screen.findByRole('heading', { level: 2, name: LIST_HEADING })
    expect(heading).toBeInTheDocument()
    expect(screen.getByText('Take the interest check to see careers linked to your interests.')).toBeInTheDocument()
    const link = screen.getByRole('link', { name: 'Take the interest check' })
    expect(link).toHaveAttribute('href', '/careers/interests')
    expect(screen.queryByRole('list', { name: LIST_HEADING })).not.toBeInTheDocument()
  })

  it('shows the list after the first, with the subtitle and the date, and the reason under each career', async () => {
    open({ ...ranked(), ...linkedList() })

    expect(await screen.findByRole('heading', { level: 2, name: LIST_HEADING })).toBeInTheDocument()
    expect(
      screen.getByText("From the kinds of work you said you want, including your interest check of 22 October 2026. Each career says which of them it involves."),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Take it again' })).toHaveAttribute('href', '/careers/interests')
    const list = await screen.findByRole('list', { name: LIST_HEADING })
    // a career the first list already shows is not repeated; the rest are numbered from 1
    expect(within(list).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)).toEqual([
      expect.stringMatching(/^1Data Analyst/),
      expect.stringMatching(/^2Statistician/),
    ])
    // the reason is on the card whether it is open or not, word for word as the server sent it
    expect(within(list).getByText(REASON('Data Scientists'))).toBeInTheDocument()
    expect(within(list).getByText(REASON('Statisticians'))).toBeInTheDocument()
    expect(within(list).queryByText(REASON('Accountants and Auditors'))).not.toBeInTheDocument()
  })

  it('adds "and ordered with what you kept about the work you enjoy" to the subtitle when facets ordered the list (Decision 95(d))', async () => {
    open({
      ...ranked(),
      'POST /api/recommendations/interests': reply(200, { takenAt: '2026-10-22T08:30:00Z', orderedByFacets: true, results: LINKED }),
    })

    expect(await screen.findByRole('heading', { level: 2, name: LIST_HEADING })).toBeInTheDocument()
    expect(
      screen.getByText(
        "From the kinds of work you said you want, including your interest check of 22 October 2026 and what you kept about the work you enjoy. Each career says which of them it involves.",
      ),
    ).toBeInTheDocument()
  })

  it('comes after the first list and before the list close to the note, and no career is in two lists', async () => {
    open({
      ...ranked(),
      ...linkedList(),
      'POST /api/recommendations/aspiration': reply(200, {
        results: [career(1, 'Data Analyst', { careerId: 'C330' }), career(2, 'Forester', { careerId: 'C470' })],
      }),
    })

    // the two lists are one at a time: the interests' first, then the note's from its tab (T-09)
    await screen.findByRole('tab', { name: MORE_LINKED })
    expect(screen.getAllByRole('heading', { level: 2 }).at(-1)).toHaveTextContent(LIST_HEADING)
    await userEvent.click(screen.getByRole('tab', { name: MORE_CLOSE }))
    await screen.findByRole('list', { name: CLOSE_HEADING })
    expect(screen.getAllByRole('heading', { level: 2 }).at(-1)).toHaveTextContent(CLOSE_HEADING)
    expect(screen.queryByRole('heading', { level: 2, name: LIST_HEADING })).not.toBeInTheDocument()
    const close = screen.getByRole('list', { name: CLOSE_HEADING })
    expect(within(close).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)).toEqual([expect.stringMatching(/^1Forester/)])
  })

  it('says so when everything linked to the interests is already in the lists above', async () => {
    open({ ...ranked(), ...linkedList([LINKED[1]]) })

    expect(await screen.findByText('Everything linked to your interests is already in the lists above.')).toBeInTheDocument()
  })

  it("shows a failure of the third list as its own message and leaves the first list alone", async () => {
    open({ ...ranked(), 'POST /api/recommendations/interests': reply(503, { status: 503, detail: UNAVAILABLE }) })

    expect(await screen.findByText(UNAVAILABLE)).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Careers in rank order' })).toBeInTheDocument()
  })

  it('does not ask for it when the first list could not be made', async () => {
    open({ 'POST /api/recommendations': reply(409, { status: 409, detail: INSUFFICIENT }) })

    expect(await screen.findByText(INSUFFICIENT)).toBeInTheDocument()
    expect(api.count('POST /api/recommendations/interests')).toBe(0)
  })

  it('names no score, percentage or fit, only the reason the server composed', async () => {
    open({ ...ranked(), ...linkedList() })
    await screen.findByRole('list', { name: LIST_HEADING })

    expect(document.body.textContent).not.toMatch(/(score|percent|fit)|%/i)
  })
})

// ===== Decision 94: marks, the explanation, the different direction, the careers set aside ===========================

const EXPLAINED = {
  careerId: 'C010',
  title: 'Accountant',
  why: 'You said you enjoy working with numbers, and this work is about preparing and checking accounts.',
  whatItTakes: 'You have not shown auditing yet; a course unit in auditing would build it.',
  skillsNotShown: ['Auditing'],
  entryRoutes: 'How to become a Accountant, as recorded.',
}
const DIFFERENT = career(6, 'Chef', { careerId: 'C219' })
const fused = (extra = {}) => ({
  'POST /api/recommendations': reply(200, { results: FIVE, different: DIFFERENT, setAside: [], marking: true, ...extra }),
})

describe('Recommendations, version 2 (Decision 94)', () => {
  it('writes "Why this might suit you" only when tapped, once, in a sheet, with the skills not shown and no score', async () => {
    const user = userEvent.setup()
    open({ ...fused(), 'POST /api/recommendations/C010/explanation': reply(200, EXPLAINED) })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    expect(api.calls).not.toContain('POST /api/recommendations/C010/explanation')
    const pageHeight = screen.getByRole('main').textContent

    const why = screen.getAllByRole('button', { name: WHY_HEADING })[0]
    await user.click(why)
    // T-10: it opens over the card in a sheet and the card does not grow; focus moves into the sheet
    const sheet = await screen.findByRole('dialog', { name: WHY_HEADING })
    expect(within(sheet).getByText(EXPLAINED.why)).toBeInTheDocument()
    expect(within(sheet).getByRole('heading', { level: 3, name: TAKE_HEADING })).toBeInTheDocument()
    expect(within(sheet).getByText(EXPLAINED.whatItTakes)).toBeInTheDocument()
    expect(within(sheet).getByRole('list', { name: /does not show yet/ })).toHaveTextContent('Auditing')
    expect(within(sheet).getByText('Accountant')).toBeInTheDocument()
    expect(sheet).toContainElement(document.activeElement)
    expect(screen.getByRole('main').textContent).toBe(pageHeight)

    // closing it returns focus to the button; opening it again asks for nothing
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(why).toHaveFocus()
    await user.click(why)
    expect(within(await screen.findByRole('dialog', { name: WHY_HEADING })).getByText(EXPLAINED.why)).toBeInTheDocument()
    expect(api.calls.filter((c) => c === 'POST /api/recommendations/C010/explanation')).toHaveLength(1)
    expect(screen.getByRole('dialog').textContent).not.toMatch(/score|percent|%|fit|match/i)
    expect(screen.getByRole('main').textContent).not.toMatch(/score|percent|%|fit|match/i)
  })

  it('says in the sheet when "Why this might suit you" could not be written, and tries again from there', async () => {
    const user = userEvent.setup()
    let tries = 0
    open({
      ...fused(),
      'POST /api/recommendations/C010/explanation': () => (++tries === 1 ? reply(503, { status: 503, detail: 'Try again in a moment.' }) : reply(200, EXPLAINED)),
    })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    await user.click(screen.getAllByRole('button', { name: WHY_HEADING })[0])
    const sheet = await screen.findByRole('dialog', { name: WHY_HEADING })
    expect(await within(sheet).findByRole('alert')).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'Try again' }))
    expect(await within(sheet).findByText(EXPLAINED.why)).toBeInTheDocument()
    expect(tries).toBe(2)
  })

  it('marks a career Interested and clears it, in the student\'s memory', async () => {
    const user = userEvent.setup()
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': reply(204) })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    const interested = screen.getByRole('button', { name: INTERESTED })
    expect(interested).toHaveAttribute('aria-pressed', 'false')
    await user.click(interested)
    await waitFor(() => expect(interested).toHaveAttribute('aria-pressed', 'true'))
    await user.click(interested)
    await waitFor(() => expect(interested).toHaveAttribute('aria-pressed', 'false'))
    expect(api.calls.filter((c) => c === 'PUT /api/recommendations/C010/mark')).toHaveLength(2)
  })

  it('locks the marks while one is saving, so repeated clicks send one request (ledger V-31)', async () => {
    const user = userEvent.setup()
    const held = deferred()
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': () => held.promise })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    const interested = screen.getByRole('button', { name: INTERESTED })
    await user.click(interested)
    expect(interested).toBeDisabled()
    expect(screen.getByRole('button', { name: NOT_FOR_ME })).toBeDisabled()
    await user.click(interested)
    await user.click(screen.getByRole('button', { name: NOT_FOR_ME }))
    expect(api.calls.filter((c) => c === 'PUT /api/recommendations/C010/mark')).toHaveLength(1)

    held.resolve(reply(204))
    await waitFor(() => expect(interested).toHaveAttribute('aria-pressed', 'true'))
    expect(interested).toBeEnabled()
  })

  it('sets a career aside at once and brings it back', async () => {
    const user = userEvent.setup()
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': reply(204) })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    await user.click(screen.getByRole('button', { name: NOT_FOR_ME }))
    expect(await screen.findByText(setAsideNow('Accountant'))).toBeInTheDocument()
    const ranked = screen.getByRole('list', { name: 'Careers in rank order' })
    expect(within(ranked).queryByText('Accountant')).not.toBeInTheDocument()
    const aside = screen.getByRole('list', { name: SET_ASIDE_HEADING })
    expect(aside).toHaveTextContent('Accountant')

    await user.click(within(aside).getByRole('button', { name: `${SHOW_AGAIN}: Accountant` }))
    await waitFor(() => expect(screen.queryByRole('list', { name: SET_ASIDE_HEADING })).not.toBeInTheDocument())
    expect(within(screen.getByRole('list', { name: 'Careers in rank order' })).getByText('Accountant')).toBeInTheDocument()
  })

  it('shows the server\'s words when a mark is refused, and changes nothing', async () => {
    const user = userEvent.setup()
    const refused = 'Marking careers uses your memory, which is off. Switch it on in your Profile to mark careers.'
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': reply(409, { status: 409, detail: refused }) })
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })

    await user.click(screen.getByRole('button', { name: NOT_FOR_ME }))
    expect(await screen.findByText(refused)).toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: 'Careers in rank order' })).getByText('Accountant')).toBeInTheDocument()
  })

  it('offers no marks when the student\'s memory is off', async () => {
    open(fused({ marking: false }))
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    expect(screen.queryByRole('button', { name: INTERESTED })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: NOT_FOR_ME })).not.toBeInTheDocument()
  })

  it('shows the different direction after the list, with no word about how well it suits, and the careers set aside', async () => {
    open(fused({ setAside: [{ careerId: 'C999', title: 'Surgeon' }] }))
    await screen.findByRole('heading', { level: 2, name: DIFFERENT_HEADING })

    expect(within(screen.getByRole('list', { name: DIFFERENT_HEADING })).getByText('Chef')).toBeInTheDocument()
    expect(screen.getByRole('list', { name: SET_ASIDE_HEADING })).toHaveTextContent('Surgeon')
    expect(document.body.textContent).not.toMatch(/score|percent|%|\bfit\b|match|suits you best|ideal/i)
  })
})

// Decision 142: directions beyond the catalogue, written by the model, shown under the list with the server's own notice.
describe('"Directions beyond our catalogue" (Decision 142)', () => {
  const DIRECTION = {
    title: 'Conservation technologist',
    why: 'You build software and you care about wildlife; this joins the two.',
    howPeopleEnter: 'People usually come from computing with projects on ecological data.',
    nearest: [{ careerId: 'C001', title: 'Software Engineer' }],
  }
  const NOTICE = 'Written by the language model from everything you have told the platform.'

  it('shows each direction with its reasons, how people enter, the nearest catalogue careers and the notice', async () => {
    open({ ...ranked(), 'POST /api/recommendations/directions': reply(200, { directions: [DIRECTION], notice: NOTICE }) })

    expect(await screen.findByRole('heading', { level: 2, name: DIRECTIONS_HEADING })).toBeInTheDocument()
    const list = screen.getByRole('list', { name: DIRECTIONS_HEADING })
    expect(within(list).getByRole('heading', { level: 3, name: 'Conservation technologist' })).toBeInTheDocument()
    expect(within(list).getByText(DIRECTION.why)).toBeInTheDocument()
    expect(within(list).getByText(DIRECTION.howPeopleEnter)).toBeInTheDocument()
    expect(within(list).getByText('Software Engineer')).toBeInTheDocument()
    expect(within(list).getByRole('link', { name: ASK_IN_CHAT })).toBeInTheDocument()
    expect(screen.getByText(NOTICE)).toBeInTheDocument()
    expect(api.count('POST /api/recommendations/directions')).toBe(1)
  })

  it('shows no section when nothing is known about the student yet, and Try again when the writing failed', async () => {
    open(ranked())
    await screen.findByRole('heading', { level: 1, name: 'Top five careers in rank order' })
    await waitFor(() => expect(api.count('POST /api/recommendations/directions')).toBe(1))
    expect(screen.queryByRole('heading', { level: 2, name: DIRECTIONS_HEADING })).not.toBeInTheDocument()
    cleanup()

    open({ ...ranked(), 'POST /api/recommendations/directions': reply(503, { status: 503, detail: UNAVAILABLE }) })
    expect(await screen.findByRole('heading', { level: 2, name: DIRECTIONS_HEADING })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: /Try again/ })).toBeInTheDocument()
  })
})

// Decision 147: the field on every career, and the reasons line under each direction beyond the catalogue.
describe('the field dot and the reasons of a direction (Decision 147)', () => {
  it('draws an 8 px dot of the field of a career before its industry, hidden from assistive technology, and tints the number', async () => {
    open(ranked([career(1, 'Accountant', { field: 'business' }), career(2, 'Medical Practitioner', { field: 'health' }), career(3, 'Surveyor')]))
    await screen.findByRole('heading', { level: 1, name: 'Top 3 careers in rank order' })

    const first = card('Accountant')
    const dot = first.querySelector('.field-dot')
    expect(dot).not.toBeNull()
    expect(dot).toHaveAttribute('data-field', 'business')
    expect(dot).toHaveAttribute('aria-hidden', 'true')
    // the name is always beside it: the dot is never the only carrier, and nothing is added to the card's accessible name
    expect(first.textContent).toContain('Industry of Accountant')
    expect(dot.nextSibling.textContent).toBe('Industry of Accountant')
    expect(first.textContent).not.toMatch(/business/i)
    // the number's circle names the same field, for its 16 percent tint
    const number = first.querySelector('.field-num, .field-num-open')
    expect(number).toHaveAttribute('data-field', 'business')
    expect(number.textContent).toBe('1')
    expect(card('Medical Practitioner').querySelector('.field-dot')).toHaveAttribute('data-field', 'health')
    // a career with no field has no dot and no tint
    expect(card('Surveyor').querySelector('.field-dot')).toBeNull()
    expect(card('Surveyor').querySelector('.field-num, .field-num-open')).not.toHaveAttribute('data-field')
  })

  it('shows the reasons of a direction under its title with the line the list uses, and nothing when it has none', async () => {
    const reasons = ['AI and data, within computing', 'Software and apps, within computing']
    open({
      ...ranked(),
      'POST /api/recommendations/directions': reply(200, {
        directions: [
          { title: 'Conservation technologist', why: 'Why one.', howPeopleEnter: '', nearest: [{ careerId: 'C001', title: 'Software Engineer' }], reasons, field: 'computing' },
          { title: 'Policy analyst', why: 'Why two.', howPeopleEnter: '', nearest: [], reasons: [], field: null },
        ],
        notice: 'Written by the language model.',
      }),
    })
    const list = await screen.findByRole('list', { name: DIRECTIONS_HEADING })
    const items = within(list).getAllByRole('listitem')
    expect(within(items[0]).getByText(reasonsLine(reasons))).toBeInTheDocument()
    expect(items[0].textContent).toContain('Shares with the work you want: AI and data, within computing and Software and apps, within computing.')
    // under the title and before the why text
    const heading = within(items[0]).getByRole('heading', { level: 3 })
    expect(heading.compareDocumentPosition(within(items[0]).getByText(reasonsLine(reasons))) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(within(items[1]).queryByText(/Shares with the work you want/)).toBeNull()
    // labels, never numbers (FR-04)
    expect(items[0].textContent).not.toMatch(/\d|%|score/i)
  })
})
