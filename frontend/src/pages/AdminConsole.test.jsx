import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { fullness, tokens } from '../adminText.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 30 * 60 * 1000).toISOString()

function open(path) {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const OVERVIEW = {
  accounts: { total: 41, students: 40, newToday: 9, newLast7Days: 22, pendingDeletion: 2, deactivated: 1, waitingForPassword: 3 },
  tokens: { usedToday: 1_700_000, dailyBudget: 3_000_000, perStudentBudget: 400_000, callsToday: 380 },
  emails: { sentLastDay: 14, limit: 80 },
  signUp: { open: true, setHere: false },
  versions: { knowledgeBase: '0.48.0', careers: '1.4.0', consent: 11 },
}

describe('the administrator home (Decision 154)', () => {
  it('shows today in counts, with how full each limit is in words as well as a bar', async () => {
    const api = stubApi({ 'GET /api/admin/overview': reply(200, OVERVIEW) })
    open('/admin')

    expect(await screen.findByRole('heading', { name: 'Today' })).toBeInTheDocument()
    expect(await screen.findByText('Tokens used today')).toBeInTheDocument()
    expect(screen.getByText(/1\.7M/)).toBeInTheDocument()
    expect(screen.getByText('Over half used')).toBeInTheDocument()
    expect(screen.getByText('Plenty left')).toBeInTheDocument()
    expect(screen.getByText('New accounts today').nextSibling).toHaveTextContent('9')
    expect(screen.getByText('Deletions waiting').nextSibling).toHaveTextContent('2')
    expect(screen.getByText(/Knowledge base 0\.48\.0 · careers 1\.4\.0 · consent version 11/)).toBeInTheDocument()
    for (const title of ['Accounts', 'Usage', 'What students need', 'Admin actions', 'Personal data']) {
      expect(screen.getByRole('link', { name: title })).toBeInTheDocument()
    }
    expect(api.unexpected).toEqual([])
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
})

describe('what students need (Decision 154)', () => {
  it('lists the gaps by kind and topic for the period chosen, and holds no student text', async () => {
    const api = stubApi({
      'GET /api/admin/gaps?days=7': reply(200, {
        days: 7,
        totals: { NOT_COVERED: 7, DIRECTION: 5 },
        rows: [
          { kind: 'NOT_COVERED', topic: 'fees', total: 7, daysSeen: 2, lastSeen: '2026-11-16' },
          { kind: 'DIRECTION', topic: 'data engineer', total: 5, daysSeen: 1, lastSeen: '2026-11-17' },
        ],
      }),
      'GET /api/admin/gaps?days=30': reply(200, { days: 30, totals: {}, rows: [] }),
    })
    open('/admin/gaps')

    expect(await screen.findByRole('heading', { name: 'What students need' })).toBeInTheDocument()
    const table = await screen.findByRole('table')
    expect(within(table).getByText('fees')).toBeInTheDocument()
    expect(within(table).getByText('data engineer')).toBeInTheDocument()
    expect(screen.getByText('A question the knowledge base did not cover', { selector: 'dt' }).nextSibling).toHaveTextContent('7')

    await userEvent.selectOptions(screen.getByLabelText('Period'), '30')
    expect(await screen.findByText('Nothing was recorded in this period.')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })
})

describe('admin actions (Decision 154)', () => {
  const PAGE = {
    actions: [
      { id: 3, at: '2026-11-17T10:00:00Z', adminId: 1, action: 'DEACTIVATE', targetId: 9, count: null, reason: 'ABUSE', outcome: null },
      { id: 2, at: '2026-11-17T09:00:00Z', adminId: 1, action: 'IMPORT_DATASETS', targetId: null, count: null, reason: null, outcome: 'NO_CHANGE' },
      { id: 1, at: '2026-11-17T08:00:00Z', adminId: 1, action: 'ADMIN_SIGN_IN_FAILED', targetId: null, count: null, reason: null, outcome: null },
    ],
    matching: 3,
    page: 0,
    pageSize: 50,
  }

  it('reads the record in words, with the reason and the outcome, and names accounts only by number', async () => {
    const api = stubApi({ 'GET /api/admin/actions?page=0': reply(200, PAGE) })
    open('/admin/actions')

    const table = await screen.findByRole('table')
    const [deactivation, importing, failed] = within(table).getAllByRole('row').slice(1).map((row) => within(row).getAllByRole('cell').map((c) => c.textContent))
    expect(deactivation.slice(1)).toEqual(['Deactivated a student', 'Abuse of the platform', '9', '1'])
    expect(importing.slice(1, 3)).toEqual(['Re-imported careers and the knowledge base', 'Nothing to change'])
    expect(failed[1]).toBe('Failed sign-in to an administrator account')
    expect(screen.queryByText(/@/)).not.toBeInTheDocument()
    expect(api.unexpected).toEqual([])
  })

  it('narrows to one kind of action', async () => {
    const api = stubApi({
      'GET /api/admin/actions?page=0': reply(200, PAGE),
      'GET /api/admin/actions?action=DEACTIVATE&page=0': reply(200, { ...PAGE, actions: [PAGE.actions[0]], matching: 1 }),
    })
    open('/admin/actions')
    await screen.findByRole('table')
    await userEvent.selectOptions(screen.getByLabelText('Show'), 'DEACTIVATE')
    expect(await screen.findByText('Showing 1 to 1 of 1.')).toBeInTheDocument()
    expect(api.unexpected).toEqual([])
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

  it('shows every account with its tokens and what they were for, and the calls that have no account', async () => {
    stubApi({ 'GET /api/admin/usage?days=7&filter=all&sort=today&dir=desc&page=0': reply(200, USAGE) })
    open('/admin/usage')

    const table = await screen.findByRole('table')
    const [heavy, quiet] = within(table).getAllByRole('row').slice(1).map((row) => within(row).getAllByRole('cell').map((c) => c.textContent))
    expect(heavy[0]).toBe('heavy@strathmore.edu · New')
    expect(heavy.slice(1)).toEqual(['210k', '380k', '41', 'Assistant chat 300k · Interest check 80k'])
    expect(quiet[0]).toBe('quiet@strathmore.edu · Deactivated')
    expect(quiet.slice(1)).toEqual(['0', '0', '0', '—'])
    expect(screen.getByText(/Everyone today: 1\.7M tokens\. Each student may use 400k a day\./)).toBeInTheDocument()
    expect(screen.getByText(/Calls with no account .* 12k tokens/)).toBeInTheDocument()
  })
})
