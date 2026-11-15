import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { CLOSE_NONE, CLOSE_SUBTITLE } from '../aspiration.js'
import { CHECK_ENTRY_DESCRIPTION, CHECK_HEADING, LIST_NONE } from '../interestText.js'
import { NETWORK_MESSAGE } from '../errors.js'
import {
  ACTIVITIES_LABEL,
  ADD_TO_PROFILE,
  ASK_IN_CHAT,
  ASK_LINE,
  BACK_TO_CAREERS,
  CAREER_NOT_FOUND,
  CLOSE,
  COACH_MY_CV,
  DIFFERENT_HEADING,
  DIRECTIONS_ENTER,
  DIRECTIONS_NEAREST,
  DIRECTION_EYEBROW,
  DIRECTION_MARKS_LABEL,
  DIRECTION_NOT_FOUND,
  DIRECTION_WHY_FOOTNOTE,
  EDIT_PROFILE,
  FIELD_NAMES,
  FROM_CATALOGUE,
  INTERESTED,
  KNOWLEDGE_LABEL,
  LOADING,
  NEXT_STEPS,
  NOT_FOR_ME,
  PAGE_HEADING,
  PRACTISE_AN_INTERVIEW,
  PRACTISE_LINE,
  SET_ASIDE_HEADING,
  SHOW,
  SHOW_AGAIN,
  SKILLS_LABEL,
  SOURCES_LABEL,
  SOURCE_BEYOND,
  SOURCE_FOR_YOU,
  SOURCE_INTERESTS,
  SOURCE_NOTE,
  SUBTITLE,
  TAKE_HEADING,
  THE_WORK_I_WANT,
  TOOLS_LABEL,
  WHY_FOOTNOTE,
  WHY_HEADING,
  chatQuestion,
  directionQuestion,
  directionSetAsideNow,
  reasonsLine,
  setAsideLine,
  setAsideNow,
  sourceCount,
} from '../recommendationsText.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

// Careers in layout C (Decision 148): the sources as tabs, one list at a time, one-line rows, and a career's detail at its own address,
// a sheet below 1024 px and a panel beside the rows from there. jsdom has no media queries, so a screen is narrow unless a test says wide.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

// The server's own words, as sent (the specification, Part 4).
const INSUFFICIENT = 'Recommendations need your programme and at least one skill. Add them to your profile, then come back.'
const NO_NOTE = 'You have not saved a note about what you enjoy. Add one on your profile to see careers close to it.'
const UNAVAILABLE = 'Recommendations are temporarily unavailable. Nothing was saved. Please try again in a few minutes.'
const EXAM_NOTE =
  "You said: Avoid extra professional or licensure exams after my degree. This career's recorded route: “CPA(K): KASNEB sets the curriculum and examinations, and completing the course is required for ICPAK registration.”"

/** A result as the server sends it. */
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
    knowledge: [],
    tools: [],
    activities: [],
    ...extra,
  }
}

const FIVE = [
  career(1, 'Accountant', { routeNotes: [EXAM_NOTE], field: 'business', reasons: ['Numbers and money'] }),
  career(2, 'Actuary', { field: 'business' }),
  career(3, 'Medical Practitioner', { field: 'health' }),
  career(4, 'Statistical Assistant'),
  career(5, 'Software Engineer', { field: 'computing' }),
]
const DIFFERENT = career(6, 'Chef', { careerId: 'C219', field: 'services' })

let api

function wideScreen() {
  vi.stubGlobal('matchMedia', (query) => ({
    matches: query.includes('min-width: 64rem'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }))
}

function open(routes, { path = '/careers', strict = false } = {}) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }),
    'POST /api/recommendations/aspiration': reply(409, { status: 409, detail: NO_NOTE }),
    'POST /api/recommendations/directions': reply(409, { status: 409, detail: INSUFFICIENT }),
    ...routes,
  })
  const tree = (
    <MemoryRouter initialEntries={[path]}>
      <App />
      <Where />
    </MemoryRouter>
  )
  return render(strict ? <StrictMode>{tree}</StrictMode> : tree)
}

/** Where the router is, and what it carries, so a test can see the address and that nothing is left behind in the entry. */
function Where() {
  const location = useLocation()
  return (
    <>
      <span data-testid="where">{location.pathname}</span>
      <span data-testid="location-state">{JSON.stringify(location.state)}</span>
    </>
  )
}

const where = () => screen.getByTestId('where').textContent
const READS = ['POST /api/recommendations', 'POST /api/recommendations/aspiration', 'POST /api/recommendations/interests', 'POST /api/recommendations/directions']
const ranked = (results = FIVE, extra = {}) => ({ 'POST /api/recommendations': reply(200, { results, ...extra }) })
const fused = (extra = {}) => ranked(FIVE, { different: DIFFERENT, setAside: [], marking: true, ...extra })
const heading = () => screen.findByRole('heading', { level: 1, name: PAGE_HEADING })
const list = (name) => screen.getByRole('list', { name })
/** A row: a link whose name starts with the career's title (its number is hidden; the ordered list says the place). */
const row = (title) => screen.getByRole('link', { name: new RegExp(`^${title}`) })
const rowTitles = (name) => within(list(name)).getAllByRole('link').map((link) => link.querySelector('.font-semibold').textContent)
const numbers = (name) => [...list(name).querySelectorAll('.career-numeral')].map((n) => n.textContent)

async function openRow(user, title) {
  await user.click(row(title))
  return screen.findByRole('dialog', { name: title })
}

afterEach(() => {
  expect(api.unexpected, 'the screen asked for nothing it should not').toEqual([])
})

describe('Careers, the list (FR-04, UC-04; Decision 148 layout C)', () => {
  it('asks for the ranking once and shows For you as one-line rows in rank order, under a heading in Lora', async () => {
    open(ranked())

    const h1 = await heading()
    expect(h1).toHaveClass('editorial-heading')
    expect(screen.getByText(SUBTITLE)).toBeInTheDocument()
    expect(rowTitles(SOURCE_FOR_YOU)).toEqual(['Accountant', 'Actuary', 'Medical Practitioner', 'Statistical Assistant', 'Software Engineer'])
    expect(numbers(SOURCE_FOR_YOU)).toEqual(['1', '2', '3', '4', '5'])
    expect(row('Accountant')).toHaveAttribute('href', '/careers/C010')
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('draws the tabs only for lists that exist: For you alone when there is no check, no note and no directions', async () => {
    open(ranked())
    await heading()
    await waitFor(() => expect(api.count('POST /api/recommendations/directions')).toBe(1))

    const tabs = within(screen.getByRole('tablist', { name: SOURCES_LABEL })).getAllByRole('tab')
    expect(tabs.map((tab) => tab.getAttribute('aria-label'))).toEqual([sourceCount(SOURCE_FOR_YOU, 5)])
    expect(tabs[0]).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByRole('tabpanel')).toHaveAttribute('aria-labelledby', tabs[0].id)
  })

  it('puts the tabs on glass under the bar, a hairline strip, and the selected tab underlined, never by colour alone', async () => {
    open(ranked())
    await heading()
    const strip = screen.getByRole('tablist').parentElement
    expect(strip).toHaveClass('careers-strip', 'glass', 'border-b')
    const tab = screen.getByRole('tab', { name: sourceCount(SOURCE_FOR_YOU, 5) })
    expect(tab).toHaveClass('border-b-2', 'border-action', 'font-semibold', 'min-h-11')
  })

  it('shows on a row the number in Lora in its field, the title, the field in small capitals with its dot, the reasons line and a chevron', async () => {
    open(ranked())
    await heading()

    const accountant = row('Accountant')
    const numeral = accountant.querySelector('.career-numeral')
    expect(numeral).toHaveAttribute('data-field', 'business')
    expect(numeral).toHaveAttribute('aria-hidden', 'true')
    expect(numeral.textContent).toBe('1')
    const label = accountant.querySelector('.label-caps')
    expect(label.textContent).toBe(FIELD_NAMES.business)
    expect(label.querySelector('.field-dot')).toHaveAttribute('aria-hidden', 'true')
    expect(accountant).toHaveTextContent(reasonsLine(['Numbers and money']))
    expect(accountant).toHaveClass('min-h-15')
    expect(accountant.querySelector('svg.lucide-chevron-right')).not.toBeNull()
    // a career with no field shows its industry, with no dot and a numeral in the action colour
    const assistant = row('Statistical Assistant')
    expect(assistant.querySelector('.label-caps').textContent).toBe('Industry of Statistical Assistant')
    expect(assistant.querySelector('.field-dot')).toBeNull()
    expect(assistant.querySelector('.career-numeral')).not.toHaveAttribute('data-field')
  })

  it('shows no score, percentage, label, save, history, sort or refresh control', async () => {
    open(ranked())
    await heading()

    const main = screen.getByRole('main')
    expect(main.textContent).not.toMatch(/score|similar|percent|%|match|\bfit\b|save|bookmark|past recommendations|previous|sort|filter|refresh|competitive/i)
    // the only links: the two pills, the interest check's entry (T-04) and the five rows
    expect(within(main).getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
      '/you/work',
      '/you',
      '/careers/interests',
      '/careers/C010',
      '/careers/C020',
      '/careers/C030',
      '/careers/C040',
      '/careers/C050',
    ])
    expect(within(main).getByRole('link', { name: `${CHECK_HEADING}${CHECK_ENTRY_DESCRIPTION}` })).toBeInTheDocument()
    expect(within(main).getByRole('link', { name: THE_WORK_I_WANT })).toBeInTheDocument()
    expect(within(main).getByRole('link', { name: EDIT_PROFILE })).toHaveAttribute('href', '/you')
  })

  it('makes one request even where React runs the effect twice (development)', async () => {
    open(ranked(), { strict: true })
    await heading()
    await screen.findByRole('link', { name: /^Accountant/ })
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('makes a new request on each visit, since there is no history', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'GET /api/conversations': reply(200, []) })
    await screen.findByRole('link', { name: /^Accountant/ })

    const tabs = within(screen.getByRole('navigation', { name: 'Main' }))
    await user.click(tabs.getByRole('link', { name: 'Assistant' }))
    await screen.findByRole('heading', { level: 1, name: 'Assistant' })
    await user.click(tabs.getByRole('link', { name: 'Careers' }))
    await screen.findByRole('link', { name: /^Accountant/ })

    expect(api.count('POST /api/recommendations')).toBe(2)
  })
})

describe('Careers while waiting and when it cannot show careers', () => {
  it('says it is ranking while the request is out, under its heading, with the way back to the profile already there', async () => {
    const held = deferred()
    open({ 'POST /api/recommendations': () => held.promise })

    expect(await screen.findByRole('status')).toHaveTextContent(LOADING)
    expect(screen.getByRole('heading', { level: 1, name: PAGE_HEADING })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: EDIT_PROFILE })).toBeInTheDocument()
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument()

    held.resolve(reply(200, { results: FIVE }))
    expect(await screen.findByRole('tablist')).toBeInTheDocument()
  })

  it("directs a student whose profile is not enough to the profile, in the server's words, with the two ways to give it", async () => {
    open({ 'POST /api/recommendations': reply(409, { status: 409, detail: INSUFFICIENT }) })

    expect(await screen.findByText(INSUFFICIENT)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: ADD_TO_PROFILE })).toHaveAttribute('href', '/you')
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    // no other list is asked for when the first could not be made
    expect(api.count('POST /api/recommendations/aspiration')).toBe(0)
    expect(api.count('POST /api/recommendations/interests')).toBe(0)
    expect(api.count('POST /api/recommendations/directions')).toBe(0)
  })

  it("shows the server's unavailable message with Try again, and does not try again by itself", async () => {
    open({ 'POST /api/recommendations': reply(503, { status: 503, detail: UNAVAILABLE }) })

    expect(await screen.findByRole('alert')).toHaveTextContent(UNAVAILABLE)
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument()
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('says so when the platform cannot be reached', async () => {
    open({ 'POST /api/recommendations': () => Promise.reject(new Error('offline')) })

    // a read is tried once more after a short pause before the screen says so (ledger V-31)
    expect(await screen.findByRole('alert', {}, { timeout: 4000 })).toHaveTextContent(NETWORK_MESSAGE)
    expect(api.calls.filter((c) => c === 'POST /api/recommendations')).toHaveLength(2)
  })

  it('does not disturb the screen the student went to when an answer arrives late', async () => {
    const user = userEvent.setup()
    const held = deferred()
    open({ 'POST /api/recommendations': () => held.promise, 'GET /api/conversations': reply(200, []) })
    await screen.findByRole('status')

    await user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Assistant' }))
    held.resolve(reply(200, { results: FIVE }))
    await waitFor(() => expect(screen.getByRole('link', { name: 'New conversation' })).toBeInTheDocument())
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument()
  })
})

// ===== the sources as tabs ===========================================================================================================

const REASON = (soc) => `Why it is listed: your strongest interests are investigating. The closest occupation it describes (${soc}) rates highest on it.`
const LINKED = [
  career(1, 'Data Analyst', { careerId: 'C330', reason: REASON('Data Scientists'), field: 'computing' }),
  career(2, 'Accountant', { careerId: 'C010', reason: REASON('Accountants') }), // already in For you
  career(3, 'Statistician', { careerId: 'C340', reason: REASON('Statisticians') }),
]
const linkedList = (results = LINKED, extra = {}) => ({
  'POST /api/recommendations/interests': reply(200, { takenAt: '2026-10-22T08:30:00Z', results, ...extra }),
})
const WILDLIFE = [
  career(1, 'Conservation Scientist', { careerId: 'C480' }),
  career(2, 'Accountant', { careerId: 'C010' }), // already in For you
  career(3, 'Forester', { careerId: 'C470' }),
]
const DIRECTION = {
  title: 'Conservation technologist',
  why: 'You build software and you care about wildlife; this joins the two.',
  howPeopleEnter: 'People usually come from computing with projects on ecological data.',
  nearest: [{ careerId: 'C001', title: 'Software Developer' }],
  reasons: ['AI and data, within computing'],
  field: 'computing',
}
const NOTICE = 'Written by the language model from everything you have told the platform.'
const directionsList = (items = [DIRECTION]) => ({ 'POST /api/recommendations/directions': reply(200, { directions: items, notice: NOTICE }) })

describe('the sources as tabs, one list at a time (Decision 148)', () => {
  it('draws a tab for each list that exists, with its count, and shows one list at a time with its numbering restarted', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...linkedList(), 'POST /api/recommendations/aspiration': reply(200, { results: WILDLIFE }), ...directionsList() })
    await heading()

    await waitFor(() => expect(screen.getAllByRole('tab')).toHaveLength(4))
    await waitFor(() =>
      expect(screen.getAllByRole('tab').map((tab) => tab.getAttribute('aria-label'))).toEqual([
        sourceCount(SOURCE_FOR_YOU, 5),
        sourceCount(SOURCE_INTERESTS, 2),
        sourceCount(SOURCE_NOTE, 2),
        sourceCount(SOURCE_BEYOND, 1),
      ]),
    )
    await user.click(screen.getByRole('tab', { name: sourceCount(SOURCE_INTERESTS, 2) }))
    expect(screen.queryByRole('list', { name: SOURCE_FOR_YOU })).not.toBeInTheDocument()
    // a career an earlier list shows is not repeated, and the rest are numbered from 1
    expect(rowTitles(SOURCE_INTERESTS)).toEqual(['Data Analyst', 'Statistician'])
    expect(numbers(SOURCE_INTERESTS)).toEqual(['1', '2'])
    expect(within(list(SOURCE_INTERESTS)).getByText(REASON('Data Scientists'))).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: sourceCount(SOURCE_NOTE, 2) }))
    expect(screen.getByText(CLOSE_SUBTITLE)).toBeInTheDocument()
    expect(rowTitles(SOURCE_NOTE)).toEqual(['Conservation Scientist', 'Forester'])
    expect(numbers(SOURCE_NOTE)).toEqual(['1', '2'])
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('moves between tabs with the arrow keys, Home and End, one tab stop for the strip', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...linkedList(), ...directionsList() })
    await waitFor(() => expect(screen.getAllByRole('tab')).toHaveLength(3))
    const tabs = screen.getAllByRole('tab')
    expect(tabs.map((tab) => tab.tabIndex)).toEqual([0, -1, -1])

    tabs[0].focus()
    await user.keyboard('{ArrowRight}')
    expect(screen.getAllByRole('tab')[1]).toHaveFocus()
    expect(screen.getAllByRole('tab')[1]).toHaveAttribute('aria-selected', 'true')
    await user.keyboard('{End}')
    expect(screen.getAllByRole('tab')[2]).toHaveAttribute('aria-selected', 'true')
    await user.keyboard('{ArrowRight}')
    expect(screen.getAllByRole('tab')[0]).toHaveAttribute('aria-selected', 'true')
  })

  it('shows the interests list with its subtitle and Take it again, and says so when everything in it is above', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...linkedList([LINKED[1]]) })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_INTERESTS, 0) }))

    expect(
      screen.getByText('From the kinds of work you said you want, including your interest check of 22 October 2026. Each career says which of them it involves.'),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Take it again' })).toHaveAttribute('href', '/careers/interests')
    expect(screen.getByText(LIST_NONE)).toBeInTheDocument()
  })

  it('shows a failure of a list in its own tab with Try again, and leaves For you alone', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(503, { status: 503, detail: UNAVAILABLE }) })
    await user.click(await screen.findByRole('tab', { name: SOURCE_NOTE }))

    expect(await screen.findByText(UNAVAILABLE)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: sourceCount(SOURCE_FOR_YOU, 5) }))
    expect(rowTitles(SOURCE_FOR_YOU)).toHaveLength(5)
  })

  it('says so when everything close to the note is already in For you', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'POST /api/recommendations/aspiration': reply(200, { results: [FIVE[0], FIVE[1]] }) })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_NOTE, 0) }))
    expect(screen.getByText(CLOSE_NONE)).toBeInTheDocument()
  })

  it('names no score, percentage, match or fit in any tab (FR-04 non-outputs)', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...linkedList(), 'POST /api/recommendations/aspiration': reply(200, { results: WILDLIFE }), ...directionsList() })
    await waitFor(() => expect(screen.getAllByRole('tab')).toHaveLength(4))
    for (const tab of screen.getAllByRole('tab')) {
      await user.click(tab)
      expect(screen.getByRole('main').textContent).not.toMatch(/score|percent|%|match|\bfit\b/i)
    }
  })
})

// ===== the different direction and the careers set aside ==========================================================================

describe('For you: the different direction and the careers set aside (Decision 94 options 5 and 7)', () => {
  it('keeps the different direction as the last row of For you under a thin label, not a section, with no word about how well it suits', async () => {
    open(fused())
    await heading()

    expect(screen.queryByRole('heading', { name: DIFFERENT_HEADING })).not.toBeInTheDocument()
    const items = within(list(SOURCE_FOR_YOU)).getAllByRole('listitem')
    expect(items).toHaveLength(6)
    expect(items[5]).toHaveTextContent(DIFFERENT_HEADING)
    expect(within(items[5]).getByRole('link', { name: /^Chef/ })).toHaveAttribute('href', '/careers/C219')
    expect(numbers(SOURCE_FOR_YOU)).toEqual(['1', '2', '3', '4', '5', '6'])
    expect(document.body.textContent).not.toMatch(/score|percent|%|\bfit\b|match|suits you best|ideal/i)
  })

  it('shows the careers set aside as one quiet line under the list, and Show lists them with Bring back', async () => {
    const user = userEvent.setup()
    open({ ...fused({ setAside: [{ careerId: 'C999', title: 'Surgeon' }] }), 'PUT /api/recommendations/C999/mark': reply(204) })
    await heading()

    expect(screen.getByText(setAsideLine(1), { exact: false })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: SET_ASIDE_HEADING })).not.toBeInTheDocument()
    const show = screen.getByRole('button', { name: SHOW })
    expect(show).toHaveAttribute('aria-expanded', 'false')
    await user.click(show)
    const aside = list(SET_ASIDE_HEADING)
    expect(aside).toHaveTextContent('Surgeon')

    await user.click(within(aside).getByRole('button', { name: `${SHOW_AGAIN}: Surgeon` }))
    await waitFor(() => expect(screen.queryByText(setAsideLine(1), { exact: false })).not.toBeInTheDocument())
  })
})

// ===== the detail at its own address =================================================================================================

describe("a career's detail at its own address (Decision 148)", () => {
  it('opens a row in a sheet at /careers/:careerId with the record, and ranks nothing again', async () => {
    const user = userEvent.setup()
    open(ranked([career(1, 'Accountant', { routeNotes: [EXAM_NOTE], knowledge: ['Accounting'], tools: ['Spreadsheets', 'Ledgers'], activities: ['Preparing accounts'] }), ...FIVE.slice(1)]))
    await heading()

    const sheet = await openRow(user, 'Accountant')
    expect(where()).toBe('/careers/C010')
    expect(sheet).toHaveAttribute('aria-modal', 'true')
    expect(within(sheet).getByText(SOURCE_FOR_YOU)).toBeInTheDocument()
    expect(within(sheet).getByText("What a Accountant does, in the dataset's words.")).toBeInTheDocument()
    // chips in the body are text separated by " · ", still a list
    const skills = within(sheet).getByRole('list', { name: SKILLS_LABEL })
    expect(skills).toHaveClass('inline-list')
    expect(within(skills).getAllByRole('listitem').map((li) => li.textContent)).toEqual(['Skill A of Accountant', 'Skill B of Accountant'])
    expect(within(sheet).getByRole('list', { name: KNOWLEDGE_LABEL })).toHaveTextContent('Accounting')
    expect(within(sheet).getByRole('list', { name: ACTIVITIES_LABEL })).toHaveTextContent('Preparing accounts')
    expect(within(sheet).getByRole('list', { name: TOOLS_LABEL })).toHaveTextContent('SpreadsheetsLedgers')
    expect(within(sheet).getByText('How to become a Accountant, as recorded.')).toBeInTheDocument()
    expect(within(sheet).getByText(EXAM_NOTE)).toBeInTheDocument()
    // the list stays behind the sheet, and the screen is the same one: no second ranking
    expect(list(SOURCE_FOR_YOU)).toBeInTheDocument()
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('closes with Close or Escape back to the list, focus returning to the row it was opened from', async () => {
    const user = userEvent.setup()
    open(ranked())
    await heading()

    const sheet = await openRow(user, 'Actuary')
    expect(sheet).toContainElement(document.activeElement)
    await user.click(within(sheet).getByRole('button', { name: CLOSE }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(where()).toBe('/careers')
    expect(row('Actuary')).toHaveFocus()

    await openRow(user, 'Actuary')
    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(where()).toBe('/careers')
  })

  it('loads what it needs on a direct visit: the list is ranked once and the career found in it', async () => {
    open(ranked(), { path: '/careers/C020' })

    const sheet = await screen.findByRole('dialog', { name: 'Actuary' })
    expect(within(sheet).getByText("What a Actuary does, in the dataset's words.")).toBeInTheDocument()
    expect(api.count('POST /api/recommendations')).toBe(1)
    expect(api.count('GET /api/recommendations/careers/C020')).toBe(0)
  })

  it('reads a career in none of the lists on its own, and Close goes to the list in its place', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'GET /api/recommendations/careers/C777': reply(200, { career: career(0, 'Geologist', { careerId: 'C777', field: 'science' }), marking: false }) }, { path: '/careers/C777' })

    const sheet = await screen.findByRole('dialog', { name: 'Geologist' })
    expect(within(sheet).getByText(FROM_CATALOGUE)).toBeInTheDocument()
    expect(within(sheet).getByText(FIELD_NAMES.science)).toBeInTheDocument()
    expect(api.count('GET /api/recommendations/careers/C777')).toBe(1)

    await user.click(within(sheet).getByRole('button', { name: CLOSE }))
    await waitFor(() => expect(where()).toBe('/careers'))
  })

  it('says so when the career is not in the catalogue, with the way back to the list', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'GET /api/recommendations/careers/C404': reply(404, { status: 404, detail: "That career is not in the platform's list." }) }, { path: '/careers/C404' })

    expect(await screen.findByText(CAREER_NOT_FOUND)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: BACK_TO_CAREERS }))
    await waitFor(() => expect(where()).toBe('/careers'))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('has its own loading and failure states, and tries again from the sheet', async () => {
    const user = userEvent.setup()
    let tries = 0
    open(
      {
        ...ranked(),
        'GET /api/recommendations/careers/C777': () =>
          ++tries === 1 ? reply(503, { status: 503, detail: UNAVAILABLE }) : reply(200, { career: career(0, 'Geologist', { careerId: 'C777' }), marking: false }),
      },
      { path: '/careers/C777' },
    )

    const sheet = await screen.findByRole('dialog')
    expect(await within(sheet).findByText(UNAVAILABLE)).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('dialog', { name: 'Geologist' })).toBeInTheDocument()
  })

  it('shows a loading state in the sheet while the list it needs is still being ranked', async () => {
    const held = deferred()
    open({ 'POST /api/recommendations': () => held.promise }, { path: '/careers/C010' })

    const sheet = await screen.findByRole('dialog')
    expect(within(sheet).getByRole('status')).toBeInTheDocument()
    held.resolve(reply(200, { results: FIVE }))
    expect(await screen.findByRole('dialog', { name: 'Accountant' })).toBeInTheDocument()
  })

  it('from 1024 px opens the detail in a panel beside the rows, not modal, the row highlighted, and another row replaces it', async () => {
    wideScreen()
    const user = userEvent.setup()
    open(ranked())
    await heading()

    await user.click(row('Actuary'))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    const panel = await screen.findByRole('region', { name: 'Actuary' })
    expect(panel).toHaveClass('career-panel')
    expect(row('Actuary')).toHaveAttribute('aria-current', 'true')
    expect(panel).toContainElement(document.activeElement)
    // the next steps are rows, each saying what opens
    expect(within(panel).getByRole('heading', { level: 3, name: NEXT_STEPS })).toBeInTheDocument()
    expect(within(panel).getByText(PRACTISE_LINE)).toBeInTheDocument()
    expect(within(panel).getByText(ASK_LINE)).toBeInTheDocument()

    await user.click(row('Software Engineer'))
    expect(await screen.findByRole('region', { name: 'Software Engineer' })).toBeInTheDocument()
    expect(row('Actuary')).not.toHaveAttribute('aria-current')
    // a row opened from a detail replaced it: Close returns to the list in one step
    await user.click(within(screen.getByRole('region', { name: 'Software Engineer' })).getByRole('button', { name: CLOSE }))
    await waitFor(() => expect(where()).toBe('/careers'))
    expect(screen.queryByRole('region', { name: 'Software Engineer' })).not.toBeInTheDocument()
  })
})

// ===== "Why this might suit you" =====================================================================================================

const EXPLAINED = {
  careerId: 'C010',
  title: 'Accountant',
  why: 'You said you enjoy working with numbers, and this work is about preparing and checking accounts.',
  whatItTakes: 'You have not shown auditing yet; a course unit in auditing would build it.',
  skillsNotShown: ['Auditing'],
  entryRoutes: 'How to become a Accountant, as recorded.',
}

describe('"Why this might suit you" as a disclosure (Decision 94 option 6; Decision 148)', () => {
  it('asks for nothing until it is opened, then shows the two parts with their footnote, and keeps them', async () => {
    const user = userEvent.setup()
    open({ ...fused(), 'POST /api/recommendations/C010/explanation': reply(200, EXPLAINED) })
    await heading()

    let sheet = await openRow(user, 'Accountant')
    expect(api.calls).not.toContain('POST /api/recommendations/C010/explanation')
    const why = within(sheet).getByRole('button', { name: WHY_HEADING })
    expect(why).toHaveAttribute('aria-expanded', 'false')
    expect(why.querySelector('svg.lucide-sparkle')).not.toBeNull()

    await user.click(why)
    expect(why).toHaveAttribute('aria-expanded', 'true')
    const region = await within(sheet).findByRole('region', { name: WHY_HEADING })
    expect(await within(region).findByText(EXPLAINED.why)).toBeInTheDocument()
    expect(within(region).getByRole('heading', { level: 3, name: TAKE_HEADING })).toBeInTheDocument()
    expect(within(region).getByText(EXPLAINED.whatItTakes)).toBeInTheDocument()
    expect(within(region).getByRole('list', { name: /does not show yet/ })).toHaveTextContent('Auditing')
    expect(within(region).getByText(WHY_FOOTNOTE)).toBeInTheDocument()
    expect(region.textContent).not.toMatch(/score|percent|%|\bfit\b|match/i)

    // closed and opened again, and the detail closed and opened again: nothing more is asked for
    await user.click(why)
    await user.click(why)
    await user.click(within(sheet).getByRole('button', { name: CLOSE }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    sheet = await openRow(user, 'Accountant')
    await user.click(within(sheet).getByRole('button', { name: WHY_HEADING }))
    expect(within(sheet).getByText(EXPLAINED.why)).toBeInTheDocument()
    expect(api.calls.filter((c) => c === 'POST /api/recommendations/C010/explanation')).toHaveLength(1)
  })

  it('says when it could not be written, and tries again from there', async () => {
    const user = userEvent.setup()
    let tries = 0
    open({
      ...fused(),
      'POST /api/recommendations/C010/explanation': () => (++tries === 1 ? reply(503, { status: 503, detail: 'Try again in a moment.' }) : reply(200, EXPLAINED)),
    })
    await heading()

    const sheet = await openRow(user, 'Accountant')
    await user.click(within(sheet).getByRole('button', { name: WHY_HEADING }))
    expect(await within(sheet).findByRole('alert')).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'Try again' }))
    expect(await within(sheet).findByText(EXPLAINED.why)).toBeInTheDocument()
    expect(tries).toBe(2)
  })
})

// ===== the three actions =============================================================================================================

describe('the three actions on a phone: tiles, none of them the filled button (Decision 148)', () => {
  it('draws Practise an interview, Coach my CV and Ask in chat as three tiles, an icon over a short label', async () => {
    const user = userEvent.setup()
    open(ranked())
    await heading()
    const sheet = await openRow(user, 'Accountant')

    const tiles = within(within(sheet).getByRole('list', { name: NEXT_STEPS })).getAllByRole('link')
    expect(tiles.map((tile) => tile.textContent)).toEqual([PRACTISE_AN_INTERVIEW, COACH_MY_CV, ASK_IN_CHAT])
    expect(tiles.map((tile) => tile.getAttribute('href'))).toEqual(['/interview', '/cv', '/assistant'])
    for (const tile of tiles) {
      expect(tile.querySelector('svg')).toHaveAttribute('aria-hidden', 'true')
      expect(tile).not.toHaveClass('bg-action')
      expect(tile).toHaveClass('min-h-18')
    }
    // nothing on the sheet is the filled button
    expect(sheet.querySelector('.bg-action')).toBeNull()
  })

  it('opens CV coaching with that career chosen, sends nothing, and leaves nothing in the address or the history entry', async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      'GET /api/careers': reply(200, FIVE.map((c) => ({ careerId: c.careerId, title: c.title }))),
      'GET /api/cv-coaching': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
    })
    await heading()
    const sheet = await openRow(user, 'Actuary')

    await user.click(within(sheet).getByRole('link', { name: COACH_MY_CV }))

    expect(await screen.findByRole('heading', { level: 1, name: 'CV coaching' })).toBeInTheDocument()
    await waitFor(() => expect(screen.getByLabelText('Career (optional)')).toHaveTextContent('Actuary'))
    expect(api.calls.filter((call) => call.startsWith('POST') && !READS.includes(call))).toEqual([])
    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
    expect(where()).toBe('/cv')
  })

  it('opens interview practice with that career chosen, and starts nothing; a career no longer active leaves none chosen', async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      'GET /api/careers': reply(200, [{ careerId: 'C020', title: 'Actuary' }]),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/interviews': reply(200, { sessions: [], earlier: [] }),
      'GET /api/interviews/progress': reply(200, { sessions: 0, practised: [], returning: [] }),
      'GET /api/record': reply(200, { entries: [], stories: [], maxEntries: 60 }),
    })
    await heading()
    const sheet = await openRow(user, 'Actuary')

    await user.click(within(sheet).getByRole('link', { name: PRACTISE_AN_INTERVIEW }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Interview practice' })).toBeInTheDocument()
    await waitFor(() => expect(screen.getByLabelText('Career to practise for')).toHaveTextContent('Actuary'))
    expect(api.calls.filter((call) => call.startsWith('POST') && !READS.includes(call))).toEqual([])
    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
  })

  it('opens a new conversation with an editable question in the box, sending nothing, and leaves no draft in the history entry', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'GET /api/conversations': reply(200, []) })
    await heading()
    const sheet = await openRow(user, 'Software Engineer')

    await user.click(within(sheet).getByRole('link', { name: ASK_IN_CHAT }))

    const box = await screen.findByRole('textbox', { name: 'Your question' })
    expect(box).toHaveValue(chatQuestion('Software Engineer'))
    expect(api.count('POST /api/conversations')).toBe(0)
    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
    await user.type(box, ' Also: what about pay?')
    expect(box).toHaveValue(`${chatQuestion('Software Engineer')} Also: what about pay?`)
  })
})

// ===== the marks =====================================================================================================================

describe('Interested and Not for me, last in the detail (Decision 94 option 5)', () => {
  it("marks a career Interested and clears it, in the student's memory, kept in the list's memory on the click", async () => {
    const user = userEvent.setup()
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': reply(204) })
    await heading()
    let sheet = await openRow(user, 'Accountant')

    const interested = within(sheet).getByRole('button', { name: INTERESTED })
    expect(interested).toHaveAttribute('aria-pressed', 'false')
    await user.click(interested)
    await waitFor(() => expect(interested).toHaveAttribute('aria-pressed', 'true'))
    // closed and opened again, the mark is as it was left
    await user.click(within(sheet).getByRole('button', { name: CLOSE }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    sheet = await openRow(user, 'Accountant')
    expect(within(sheet).getByRole('button', { name: INTERESTED })).toHaveAttribute('aria-pressed', 'true')
    await user.click(within(sheet).getByRole('button', { name: INTERESTED }))
    await waitFor(() => expect(within(sheet).getByRole('button', { name: INTERESTED })).toHaveAttribute('aria-pressed', 'false'))
    expect(api.calls.filter((c) => c === 'PUT /api/recommendations/C010/mark')).toHaveLength(2)
  })

  it('comes after the actions, and locks the marks while one is saving (ledger V-31)', async () => {
    const user = userEvent.setup()
    const held = deferred()
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': () => held.promise })
    await heading()
    const sheet = await openRow(user, 'Accountant')

    const interested = within(sheet).getByRole('button', { name: INTERESTED })
    const tiles = within(sheet).getByRole('list', { name: NEXT_STEPS })
    expect(tiles.compareDocumentPosition(interested) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    await user.click(interested)
    expect(interested).toBeDisabled()
    expect(within(sheet).getByRole('button', { name: NOT_FOR_ME })).toBeDisabled()
    await user.click(interested)
    expect(api.calls.filter((c) => c === 'PUT /api/recommendations/C010/mark')).toHaveLength(1)
    held.resolve(reply(204))
    await waitFor(() => expect(interested).toHaveAttribute('aria-pressed', 'true'))
  })

  it('sets a career aside at once: the detail closes, the row leaves the list, and the line says so', async () => {
    const user = userEvent.setup()
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': reply(204) })
    await heading()
    const sheet = await openRow(user, 'Accountant')

    await user.click(within(sheet).getByRole('button', { name: NOT_FOR_ME }))
    expect(await screen.findByText(setAsideNow('Accountant'))).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(where()).toBe('/careers')
    expect(rowTitles(SOURCE_FOR_YOU)).not.toContain('Accountant')
    expect(screen.getByText(setAsideLine(1), { exact: false })).toBeInTheDocument()
  })

  it("shows the server's words when a mark is refused, and changes nothing", async () => {
    const user = userEvent.setup()
    const refused = 'Marking careers uses your memory, which is off. Switch it on in your Profile to mark careers.'
    open({ ...fused(), 'PUT /api/recommendations/C010/mark': reply(409, { status: 409, detail: refused }) })
    await heading()
    const sheet = await openRow(user, 'Accountant')

    await user.click(within(sheet).getByRole('button', { name: NOT_FOR_ME }))
    expect(await within(sheet).findByText(refused)).toBeInTheDocument()
    expect(screen.getByRole('dialog', { name: 'Accountant' })).toBeInTheDocument()
  })

  it("offers no marks when the student's memory is off", async () => {
    const user = userEvent.setup()
    open(fused({ marking: false }))
    await heading()
    const sheet = await openRow(user, 'Accountant')
    expect(within(sheet).queryByRole('button', { name: INTERESTED })).not.toBeInTheDocument()
    expect(within(sheet).queryByRole('button', { name: NOT_FOR_ME })).not.toBeInTheDocument()
  })
})

// ===== directions beyond the catalogue, in the same shape ============================================================================

describe('directions beyond the catalogue by the same row and detail (Decision 142; Decision 148)', () => {
  it('lists the directions under their own tab with the notice above, as rows with the field and the reasons line', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...directionsList([DIRECTION, { ...DIRECTION, title: 'Policy analyst', reasons: [], field: null, nearest: [] }]) })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 2) }))

    const notice = screen.getByText(NOTICE)
    const directions = list(SOURCE_BEYOND)
    expect(notice.compareDocumentPosition(directions) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(rowTitles(SOURCE_BEYOND)).toEqual(['Conservation technologist', 'Policy analyst'])
    expect(numbers(SOURCE_BEYOND)).toEqual(['1', '2'])
    const first = row('Conservation technologist')
    expect(first).toHaveAttribute('href', '/careers/beyond/1')
    expect(first).toHaveTextContent(reasonsLine(DIRECTION.reasons))
    expect(first.querySelector('.label-caps')).toHaveTextContent(FIELD_NAMES.computing)
    expect(row('Policy analyst')).not.toHaveTextContent(/Shares with the work you want/)
    expect(directions.textContent).not.toMatch(/\d{2,}|%|score/i)
  })

  it('opens a direction with the eyebrow, the why in place of the disclosure, how people enter, the nearest careers as links and the tiles', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...directionsList() })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))

    const sheet = await openRow(user, 'Conservation technologist')
    expect(where()).toBe('/careers/beyond/1')
    expect(within(sheet).getByText(DIRECTION_EYEBROW)).toBeInTheDocument()
    expect(within(sheet).getByText(DIRECTION.why)).toBeInTheDocument()
    expect(within(sheet).getByText(DIRECTION_WHY_FOOTNOTE)).toBeInTheDocument()
    expect(within(sheet).queryByRole('button', { name: WHY_HEADING })).not.toBeInTheDocument()
    expect(within(sheet).getByRole('heading', { level: 3, name: DIRECTIONS_ENTER })).toBeInTheDocument()
    expect(within(within(sheet).getByRole('list', { name: DIRECTIONS_NEAREST })).getByRole('link', { name: 'Software Developer' })).toHaveAttribute('href', '/careers/C001')
    const tiles = within(within(sheet).getByRole('list', { name: NEXT_STEPS })).getAllByRole('link')
    expect(tiles.map((tile) => tile.getAttribute('href'))).toEqual(['/interview', '/cv', '/assistant'])
    expect(within(sheet).queryByRole('button', { name: INTERESTED })).not.toBeInTheDocument()
  })

  it("takes Ask in chat to a drafted question about the direction, sending nothing", async () => {
    const user = userEvent.setup()
    open({ ...ranked(), ...directionsList(), 'GET /api/conversations': reply(200, []) })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))
    const sheet = await openRow(user, 'Conservation technologist')

    await user.click(within(sheet).getByRole('link', { name: ASK_IN_CHAT }))
    expect(await screen.findByRole('textbox', { name: 'Your question' })).toHaveValue(directionQuestion(DIRECTION.title))
    expect(api.count('POST /api/conversations')).toBe(0)
  })

  it("gives practice and coaching the direction's title in router state, which CV coaching makes its target (Decision 149)", async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      ...directionsList(),
      'GET /api/careers': reply(200, []),
      'GET /api/cv-coaching': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'POST /api/directions/profiles': reply(200, { id: 4, target: 'direction:4', kind: 'direction', title: DIRECTION.title }),
    })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))
    const sheet = await openRow(user, 'Conservation technologist')

    await user.click(within(sheet).getByRole('link', { name: COACH_MY_CV }))
    expect(await screen.findByRole('heading', { level: 1, name: 'CV coaching' })).toBeInTheDocument()
    // the title arrived in router state: CV coaching asked for its profile, chose it, and cleared the state as it does for a career
    await waitFor(() => expect(screen.getByLabelText('Career (optional)')).toHaveTextContent(DIRECTION.title))
    expect(api.count('POST /api/directions/profiles')).toBe(1)
    await waitFor(() => expect(screen.getByTestId('location-state')).toHaveTextContent('null'))
  })

  it("opens a nearest career's detail, read on its own, and Close returns to the list in one step", async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      ...directionsList(),
      'GET /api/recommendations/careers/C001': reply(200, { career: career(0, 'Software Developer', { careerId: 'C001', field: 'computing' }), marking: true }),
    })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))
    const sheet = await openRow(user, 'Conservation technologist')

    await user.click(within(sheet).getByRole('link', { name: 'Software Developer' }))
    const detail = await screen.findByRole('dialog', { name: 'Software Developer' })
    expect(where()).toBe('/careers/C001')
    await user.click(within(detail).getByRole('button', { name: CLOSE }))
    await waitFor(() => expect(where()).toBe('/careers'))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('loads the directions on a direct visit, and says so when the position is not in the list now', async () => {
    open({ ...ranked(), ...directionsList() }, { path: '/careers/beyond/2' })

    expect(await screen.findByText(DIRECTION_NOT_FOUND)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: BACK_TO_CAREERS })).toBeInTheDocument()
    expect(api.count('POST /api/recommendations/directions')).toBe(1)
  })

  it('opens a direction directly with its own tab chosen', async () => {
    open({ ...ranked(), ...directionsList() }, { path: '/careers/beyond/1' })

    expect(await screen.findByRole('dialog', { name: 'Conservation technologist' })).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) })).toHaveAttribute('aria-selected', 'true'))
  })

  // Decision 150: Interested and Not for me on a direction, kept in memory by title
  it('offers Interested and Not for me on a direction while memory is on, and keeps Interested by its title', async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      'POST /api/recommendations/directions': reply(200, { directions: [DIRECTION], notice: NOTICE, marking: true }),
      'PUT /api/recommendations/directions/marks': reply(204),
    })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))
    const sheet = await openRow(user, 'Conservation technologist')

    expect(within(sheet).getByText(DIRECTION_MARKS_LABEL)).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: INTERESTED }))
    await waitFor(() => expect(within(sheet).getByRole('button', { name: INTERESTED })).toHaveAttribute('aria-pressed', 'true'))
    expect(api.bodyOf('PUT /api/recommendations/directions/marks')).toEqual({ title: DIRECTION.title, mark: 'interested' })
  })

  it('shows a direction already marked Interested pressed', async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      'POST /api/recommendations/directions': reply(200, { directions: [{ ...DIRECTION, mark: 'interested' }], notice: NOTICE, marking: true }),
    })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))
    const sheet = await openRow(user, 'Conservation technologist')
    expect(within(sheet).getByRole('button', { name: INTERESTED })).toHaveAttribute('aria-pressed', 'true')
  })

  it('takes a direction marked Not for me out of the list at once, with a line saying it will not be suggested again', async () => {
    const user = userEvent.setup()
    open({
      ...ranked(),
      'POST /api/recommendations/directions': reply(200, {
        directions: [DIRECTION, { ...DIRECTION, title: 'Policy analyst', reasons: [], field: null, nearest: [] }],
        notice: NOTICE,
        marking: true,
      }),
      'PUT /api/recommendations/directions/marks': reply(204),
    })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 2) }))
    const sheet = await openRow(user, 'Conservation technologist')

    await user.click(within(sheet).getByRole('button', { name: NOT_FOR_ME }))

    expect(api.bodyOf('PUT /api/recommendations/directions/marks')).toEqual({ title: DIRECTION.title, mark: 'not-for-me' })
    await waitFor(() => expect(where()).toBe('/careers'))
    expect(await screen.findByText(directionSetAsideNow(DIRECTION.title))).toBeInTheDocument()
    expect(rowTitles(SOURCE_BEYOND)).toEqual(['Policy analyst'])
    expect(numbers(SOURCE_BEYOND)).toEqual(['1'])
    expect(screen.getByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) })).toBeInTheDocument()
  })

  it("shows the server's refusal in its own words and keeps the direction when a mark is refused", async () => {
    const user = userEvent.setup()
    const refused = 'Marking directions uses your memory, which is off. Switch it on in your Profile to mark directions.'
    open({
      ...ranked(),
      'POST /api/recommendations/directions': reply(200, { directions: [DIRECTION], notice: NOTICE, marking: true }),
      'PUT /api/recommendations/directions/marks': reply(409, { status: 409, detail: refused }),
    })
    await user.click(await screen.findByRole('tab', { name: sourceCount(SOURCE_BEYOND, 1) }))
    const sheet = await openRow(user, 'Conservation technologist')

    await user.click(within(sheet).getByRole('button', { name: NOT_FOR_ME }))
    expect(await within(sheet).findByText(refused)).toBeInTheDocument()
    expect(screen.getByRole('dialog', { name: DIRECTION.title })).toBeInTheDocument()
  })

  it('draws no tab when nothing is known about the student yet, and Try again in its tab when the writing failed', async () => {
    const user = userEvent.setup()
    open({ ...ranked(), 'POST /api/recommendations/directions': reply(503, { status: 503, detail: UNAVAILABLE }) })
    await user.click(await screen.findByRole('tab', { name: SOURCE_BEYOND }))
    expect(await screen.findByText(UNAVAILABLE)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })
})
