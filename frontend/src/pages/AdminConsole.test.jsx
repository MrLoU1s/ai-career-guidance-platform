import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { fullness, tokens } from '../adminText.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'
import { attention } from './AdminHome.jsx'

const future = new Date(Date.now() + 30 * 60 * 1000).toISOString()

function open(path) {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const day = (back) => {
  const date = new Date()
  date.setDate(date.getDate() - back)
  return date.toISOString().slice(0, 10)
}

const OVERVIEW = {
  accounts: { total: 41, students: 40, newToday: 9, newLast7Days: 22, pendingDeletion: 2, deactivated: 1, waitingForPassword: 3 },
  tokens: { usedToday: 1_700_000, dailyBudget: 3_000_000, perStudentBudget: 400_000, callsToday: 380 },
  emails: { sentLastDay: 14, limit: 80 },
  signUp: { open: true, setHere: false },
  versions: { knowledgeBase: '0.49.0', careers: '1.4.0', consent: 12 },
  trend: [0, 1, 2, 3, 4, 5, 6].map((back) => ({ day: day(6 - back), tokens: back * 200_000, newAccounts: back })),
}

describe('the administrator overview (Decision 154, redesigned)', () => {
  it('says what needs attention first, each with where to go, then today in counts with how full each limit is in words and a meter', async () => {
    const api = stubApi({ 'GET /api/admin/overview': reply(200, OVERVIEW) })
    open('/admin')

    expect(await screen.findByRole('heading', { name: 'Today' })).toBeInTheDocument()
    const list = within(screen.getByRole('list', { name: 'Needs your attention' }))
    expect(list.getByText('Tokens are over half used for today')).toBeInTheDocument()
    expect(list.getByRole('link', { name: /Tokens are over half used for today/ })).toHaveAttribute('href', '/admin/usage')
    expect(list.getByRole('link', { name: /3 students have not chosen a password/ })).toHaveAttribute('href', '/admin/accounts?show=waiting')
    expect(list.getByText('2 students asked to delete their account')).toBeInTheDocument()

    expect(screen.getByRole('meter', { name: 'Tokens used today' })).toHaveAttribute('aria-valuenow', '1700000')
    expect(screen.getByRole('meter', { name: 'Account emails in the last 24 hours' })).toHaveAttribute('aria-valuemax', '80')
    expect(screen.getByText('Over half used · 380 calls')).toBeInTheDocument()
    expect(screen.getByText('Plenty left · last 24 hours')).toBeInTheDocument()
    expect(screen.getByText('New accounts').nextElementSibling).toHaveTextContent('9')
    expect(screen.getByText(/Knowledge base 0\.49\.0 · careers 1\.4\.0 · consent version 12/)).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('draws the week as bars with the same numbers as a table for assistive technology', async () => {
    stubApi({ 'GET /api/admin/overview': reply(200, OVERVIEW) })
    open('/admin')
    await screen.findByRole('heading', { name: 'The last 7 days' })
    const tokenChart = screen.getByRole('img', { name: /^Tokens used each day: / })
    expect(tokenChart.getAttribute('aria-label')).toMatch(/1\.2M/)
    expect(screen.getByRole('img', { name: /^New student accounts each day: / })).toBeInTheDocument()
    expect(screen.getAllByRole('table')).toHaveLength(2)
  })

  it('pauses sign-up in one press and says it is set here and who still signs in', async () => {
    const api = stubApi({
      'GET /api/admin/overview': reply(200, OVERVIEW),
      'PUT /api/admin/settings/sign-up': reply(200, { open: false, setHere: true }),
    })
    open('/admin')
    const toggle = await screen.findByRole('switch', { name: /Anyone can create an account/ })
    expect(toggle).toHaveAttribute('aria-checked', 'true')

    await userEvent.click(toggle)

    expect(await screen.findByText(/Sign-up is paused\. People with accounts still sign in/)).toBeInTheDocument()
    expect(screen.getByText(/Set here, so it overrides the server setting/)).toBeInTheDocument()
    expect(screen.getByRole('switch')).toHaveAttribute('aria-checked', 'false')
    expect(api.bodyOf('PUT /api/admin/settings/sign-up')).toEqual({ open: false })
    // and the overview now says so at the top of what needs attention
    expect(within(screen.getByRole('list', { name: 'Needs your attention' })).getByText('Sign-up is paused')).toBeInTheDocument()
  })

  it('offers the two tools that are not an area of their own', async () => {
    stubApi({ 'GET /api/admin/overview': reply(200, OVERVIEW) })
    open('/admin')
    expect(await screen.findByRole('link', { name: /Look up a person/ })).toHaveAttribute('href', '/admin/personal-data')
    expect(screen.getByRole('link', { name: /Re-import careers and knowledge base/ })).toHaveAttribute('href', '/admin/careers')
  })

  it('says nothing needs attention when everything is comfortable', () => {
    const quiet = {
      ...OVERVIEW,
      accounts: { ...OVERVIEW.accounts, pendingDeletion: 0, waitingForPassword: 0 },
      tokens: { ...OVERVIEW.tokens, usedToday: 100_000 },
      emails: { ...OVERVIEW.emails, sentLastDay: 3 },
    }
    expect(attention(quiet)).toEqual([])
    expect(attention({ ...quiet, signUp: { open: false, setHere: true } }).map((item) => item.key)).toEqual(['signup'])
    expect(attention(OVERVIEW).map((item) => item.key)).toEqual(['tokens', 'waiting', 'deletions'])
  })

  it('names the limits in words: used up, nearly, over half, plenty', () => {
    expect(fullness(80, 80).word).toBe('Used up')
    expect(fullness(70, 80).word).toBe('Nearly used up')
    expect(fullness(45, 80).word).toBe('Over half used')
    expect(fullness(10, 80).word).toBe('Plenty left')
    expect(tokens(1_700_000)).toBe('1.7M')
    expect(tokens(42_000)).toBe('42k')
    expect(tokens(380)).toBe('380')
  })

  it('offers a retry when today cannot be read', async () => {
    stubApi({ 'GET /api/admin/overview': [reply(500, { status: 500, detail: 'Something went wrong.' }), reply(200, OVERVIEW)] })
    open('/admin')
    expect(await screen.findByText('Something went wrong.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { name: 'Today' })).toBeInTheDocument()
  })
})

describe('what students need (Decision 154)', () => {
  const GAPS = {
    days: 7,
    totals: { NOT_COVERED: 7, DIRECTION: 5 },
    rows: [
      { kind: 'NOT_COVERED', topic: 'fees', total: 7, daysSeen: 2, lastSeen: '2026-11-16' },
      { kind: 'DIRECTION', topic: 'data engineer', total: 5, daysSeen: 1, lastSeen: '2026-11-17' },
    ],
  }

  it('lists the gaps by kind with what to do about each, for the period chosen, and holds no student text', async () => {
    const api = stubApi({
      'GET /api/admin/gaps?days=7': reply(200, GAPS),
      'GET /api/admin/gaps?days=30': reply(200, { days: 30, totals: {}, rows: [] }),
    })
    open('/admin/gaps')

    expect(await screen.findByRole('heading', { name: 'What students need' })).toBeInTheDocument()
    const missed = await screen.findByRole('region', { name: 'A question the knowledge base did not cover' })
    expect(within(missed).getByText('fees')).toBeInTheDocument()
    expect(within(missed).getByText('Write a knowledge-base document for it.')).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'A career outside the catalogue that a student acted on' })).toBeInTheDocument()
    expect(screen.getByText('A question the knowledge base did not cover', { selector: 'dt' }).nextSibling).toHaveTextContent('7')

    await userEvent.click(screen.getByRole('radio', { name: '30 days' }))
    expect(await screen.findByText(/Nothing was recorded in this period/)).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('is one half of Content: the other half is one press away, and Content is the current area', async () => {
    stubApi({ 'GET /api/admin/gaps?days=7': reply(200, GAPS) })
    open('/admin/gaps')
    await screen.findByRole('heading', { name: 'What students need' })
    const content = screen.getByRole('navigation', { name: 'Content' })
    expect(within(content).getByRole('link', { name: 'What students need' })).toHaveAttribute('aria-current', 'page')
    expect(within(content).getByRole('link', { name: 'Careers and knowledge base' })).toHaveAttribute('href', '/admin/careers')
    expect(within(screen.getByRole('navigation', { name: 'Administrator' })).getByRole('link', { name: 'Content' })).toHaveAttribute('aria-current', 'page')
  })
})

describe('activity (Decision 154)', () => {
  const now = new Date().toISOString()
  const earlier = new Date(Date.now() - 3 * 86_400_000).toISOString()
  const PAGE = {
    actions: [
      { id: 3, at: now, adminId: 1, action: 'DEACTIVATE', targetId: 9, count: null, reason: 'ABUSE', outcome: null },
      { id: 2, at: now, adminId: 1, action: 'IMPORT_DATASETS', targetId: null, count: null, reason: null, outcome: 'NO_CHANGE' },
      { id: 1, at: earlier, adminId: 1, action: 'ADMIN_SIGN_IN_FAILED', targetId: null, count: null, reason: null, outcome: null },
    ],
    matching: 3,
    page: 0,
    pageSize: 50,
  }

  it('reads the record in words grouped by day, with the reason and the outcome, and names accounts only by number', async () => {
    const api = stubApi({ 'GET /api/admin/actions?page=0': reply(200, PAGE) })
    open('/admin/actions')

    expect(await screen.findByRole('heading', { name: 'Activity' })).toBeInTheDocument()
    const today = await screen.findByRole('region', { name: 'Today' })
    expect(within(today).getByText('Deactivated a student')).toBeInTheDocument()
    expect(within(today).getByText('Abuse of the platform · Account 9')).toBeInTheDocument()
    expect(within(today).getByText('Re-imported careers and the knowledge base')).toBeInTheDocument()
    expect(within(today).getByText('Nothing to change')).toBeInTheDocument()
    // once in the filter's list of kinds and once as the row itself, in the day it happened
    expect(screen.getAllByText('Failed sign-in to an administrator account')).toHaveLength(2)
    expect(screen.queryByText(/@/)).not.toBeInTheDocument()
    expect(screen.getByText('Showing 1 to 3 of 3')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('narrows to one kind of action', async () => {
    const api = stubApi({
      'GET /api/admin/actions?page=0': reply(200, PAGE),
      'GET /api/admin/actions?action=DEACTIVATE&page=0': reply(200, { ...PAGE, actions: [PAGE.actions[0]], matching: 1 }),
    })
    open('/admin/actions')
    await screen.findByRole('region', { name: 'Today' })
    await userEvent.selectOptions(screen.getByLabelText('Show'), 'DEACTIVATE')
    expect(await screen.findByText('Showing 1 to 1 of 1')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('says what will appear when nothing has been recorded', async () => {
    stubApi({ 'GET /api/admin/actions?page=0': reply(200, { actions: [], matching: 0, page: 0, pageSize: 50 }) })
    open('/admin/actions')
    expect(await screen.findByText(/Nothing has been recorded yet/)).toBeInTheDocument()
  })
})

describe('usage by account (Decision 154)', () => {
  const USAGE = {
    rows: [
      { userId: 3, email: 'heavy@strathmore.edu', active: true, isNew: true, today: 210_000, inRange: 380_000, calls: 41, byUse: { chat: 300_000, interest: 80_000 } },
      { userId: 4, email: 'quiet@strathmore.edu', active: false, isNew: false, today: 0, inRange: 0, calls: 0, byUse: {} },
    ],
    matching: 2, page: 0, pageSize: 50, days: 7, platformToday: 1_700_000, perStudentBudget: 400_000, withoutAnAccount: 12_000,
  }
  const FIRST = 'GET /api/admin/usage?days=7&filter=all&sort=today&dir=desc&page=0'

  it('shows every account with how much of the allowance it used today, its tokens, calls and what they were for, and the calls that have no account', async () => {
    stubApi({ [FIRST]: reply(200, USAGE) })
    open('/admin/usage')

    const list = await screen.findByRole('list', { name: 'Usage by account' })
    const [heavy, quiet] = within(list).getAllByRole('listitem')
    expect(heavy).toHaveTextContent('heavy@strathmore.edu')
    expect(within(heavy).getByText('New')).toBeInTheDocument()
    expect(within(heavy).getByText('Assistant chat 300k · Interest check 80k')).toBeInTheDocument()
    expect(within(heavy).getByText(/380k in 7 days · 41 calls/)).toBeInTheDocument()
    expect(within(heavy).getByRole('meter', { name: 'Tokens used today by heavy@strathmore.edu' })).toHaveAttribute('aria-valuenow', '210000')
    expect(within(quiet).getByText('Deactivated')).toBeInTheDocument()
    expect(within(quiet).getByText('No calls in this period')).toBeInTheDocument()
    const totals = within(screen.getByRole('region', { name: 'Totals' }))
    expect(totals.getByText('1.7M')).toBeInTheDocument()
    expect(totals.getByText('400k')).toBeInTheDocument()
    expect(totals.getByText('12k')).toBeInTheDocument()
  })

  it('answers as a control changes, with no button to press, and says what is chosen in one line', async () => {
    const api = stubApi({
      [FIRST]: reply(200, USAGE),
      'GET /api/admin/usage?days=7&filter=half&sort=today&dir=desc&page=0': reply(200, { ...USAGE, rows: [USAGE.rows[0]], matching: 1 }),
      'GET /api/admin/usage?days=30&filter=half&sort=today&dir=desc&page=0': reply(200, { ...USAGE, rows: [USAGE.rows[0]], matching: 1, days: 30 }),
    })
    open('/admin/usage')
    await screen.findByRole('list', { name: 'Usage by account' })
    expect(screen.queryByRole('button', { name: 'Show usage' })).not.toBeInTheDocument()
    expect(screen.getByText("Every account · all kinds · by today's tokens, highest first")).toBeInTheDocument()

    await userEvent.selectOptions(screen.getByLabelText('Show'), 'half')
    expect(await screen.findByText('Showing 1 to 1 of 1')).toBeInTheDocument()
    expect(screen.getByText("Past half of today's allowance · all kinds · by today's tokens, highest first")).toBeInTheDocument()

    await userEvent.click(screen.getByRole('radio', { name: '30 days' }))
    expect(await screen.findByText(/380k in 30 days/)).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('says so when no account matches', async () => {
    stubApi({ [FIRST]: reply(200, { ...USAGE, rows: [], matching: 0 }) })
    open('/admin/usage')
    expect(await screen.findByText(/No account matches/)).toBeInTheDocument()
  })
})
