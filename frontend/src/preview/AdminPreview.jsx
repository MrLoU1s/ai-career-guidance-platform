import { useEffect, useState } from 'react'
import { Navigate, useSearchParams } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { setAppearance } from '../appearance.js'

// A development-only preview of the administrator's console (App.jsx, behind import.meta.env.DEV; never in a production build): the real
// screens, signed in as an administrator, answered from sample data below so they can be looked at in any look and at any width without a
// backend. `?to=/admin/accounts` names the screen; `?look=plain&mode=dark` sets the appearance. No sample holds a real address.

const day = (back) => {
  const date = new Date()
  date.setDate(date.getDate() - back)
  return date.toISOString().slice(0, 10)
}
const ago = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString()

const OVERVIEW = {
  accounts: { total: 128, students: 127, newToday: 6, newLast7Days: 31, pendingDeletion: 2, deactivated: 3, waitingForPassword: 5 },
  tokens: { usedToday: 1_740_000, dailyBudget: 3_000_000, perStudentBudget: 400_000, callsToday: 412 },
  emails: { sentLastDay: 47, limit: 80 },
  signUp: { open: true, setHere: false },
  versions: { knowledgeBase: '0.49.0', careers: '0.16.0', consent: 12 },
  trend: [420_000, 910_000, 1_320_000, 680_000, 1_950_000, 2_300_000, 1_740_000].map((tokens, index) => ({
    day: day(6 - index),
    tokens,
    newAccounts: [3, 5, 8, 2, 4, 3, 6][index],
  })),
}

const person = (id, email, extra = {}) => ({
  id, email, role: 'STUDENT', active: true, passwordSet: true, consentedAt: ago(500), consentVersion: 12, consentCurrent: true, createdAt: ago(id * 20), ...extra,
})
const ACCOUNTS = [
  person(128, 'wanjiru.kamau@strathmore.edu'),
  person(127, 'brian.otieno@students.uonbi.ac.ke', { passwordSet: false }),
  person(126, 'a.mwangi@kenyatta.ac.ke', { consentVersion: 11, consentCurrent: false }),
  person(125, 'faith.chebet@gmail.com', { active: false }),
  person(124, 'kevin.mutua@strathmore.edu'),
  person(123, 'zainab.omar@mku.ac.ke', { passwordSet: false }),
  person(1, 'admin@stream.sarl', { role: 'ADMINISTRATOR', consentVersion: 0, consentCurrent: false, createdAt: ago(900) }),
]

const USAGE_ROWS = [
  { userId: 128, email: 'wanjiru.kamau@strathmore.edu', active: true, isNew: true, today: 352_000, inRange: 610_000, calls: 61, byUse: { chat: 310_000, interest: 220_000, coaching: 80_000 } },
  { userId: 124, email: 'kevin.mutua@strathmore.edu', active: true, isNew: false, today: 188_000, inRange: 402_000, calls: 33, byUse: { chat: 250_000, interview: 152_000 } },
  { userId: 126, email: 'a.mwangi@kenyatta.ac.ke', active: true, isNew: false, today: 41_000, inRange: 96_000, calls: 12, byUse: { chat: 96_000 } },
  { userId: 125, email: 'faith.chebet@gmail.com', active: false, isNew: false, today: 0, inRange: 12_000, calls: 2, byUse: { chat: 12_000 } },
  { userId: 123, email: 'zainab.omar@mku.ac.ke', active: true, isNew: true, today: 0, inRange: 0, calls: 0, byUse: {} },
]

const GAPS = {
  days: 7,
  totals: { NOT_COVERED: 23, UNHELPFUL: 9, WEB: 14, DIRECTION: 17 },
  rows: [
    { kind: 'NOT_COVERED', topic: 'internship letters', total: 8, daysSeen: 4, lastSeen: day(0) },
    { kind: 'NOT_COVERED', topic: 'nssf and nhif for new graduates', total: 6, daysSeen: 3, lastSeen: day(1) },
    { kind: 'NOT_COVERED', topic: 'working abroad', total: 4, daysSeen: 2, lastSeen: day(2) },
    { kind: 'UNHELPFUL', topic: 'cv', total: 5, daysSeen: 3, lastSeen: day(0) },
    { kind: 'UNHELPFUL', topic: 'interview', total: 4, daysSeen: 2, lastSeen: day(3) },
    { kind: 'WEB', topic: 'graduate trainee salaries', total: 9, daysSeen: 5, lastSeen: day(0) },
    { kind: 'WEB', topic: 'kcb graduate programme', total: 5, daysSeen: 2, lastSeen: day(1) },
    { kind: 'DIRECTION', topic: 'data engineer', total: 7, daysSeen: 4, lastSeen: day(0) },
    { kind: 'DIRECTION', topic: 'ux researcher', total: 6, daysSeen: 3, lastSeen: day(1) },
    { kind: 'DIRECTION', topic: 'actuarial analyst', total: 4, daysSeen: 2, lastSeen: day(4) },
  ],
}

const ACTIONS = {
  matching: 7,
  page: 0,
  pageSize: 50,
  actions: [
    { id: 7, at: ago(0.2), adminId: 10, action: 'ADMIN_SIGN_IN', targetId: null, count: null, reason: null, outcome: null },
    { id: 6, at: ago(3), adminId: 10, action: 'SIGN_UP_RESUMED', targetId: null, count: null, reason: null, outcome: null },
    { id: 5, at: ago(3.2), adminId: 10, action: 'SIGN_UP_PAUSED', targetId: null, count: null, reason: null, outcome: null },
    { id: 4, at: ago(5), adminId: 10, action: 'DEACTIVATE', targetId: 125, count: null, reason: 'ABUSE', outcome: null },
    { id: 3, at: ago(30), adminId: 10, action: 'IMPORT_DATASETS', targetId: null, count: null, reason: null, outcome: 'APPLIED' },
    { id: 2, at: ago(31), adminId: 10, action: 'ADMIN_SIGN_IN_FAILED', targetId: null, count: null, reason: null, outcome: null },
    { id: 1, at: ago(52), adminId: 10, action: 'LOOK_UP', targetId: 98, count: null, reason: null, outcome: null },
  ],
}

const DATASETS = {
  careers: { loadedVersion: '0.16.0', active: 235, retired: 4, repositoryVersion: '0.16.0' },
  knowledgeBase: { loadedVersion: '0.48.0', documents: 303, passages: 2303, repositoryVersion: '0.49.0' },
}

const SIGNED = { id: 98, email: 'amina.hassan@strathmore.edu', role: 'STUDENT', active: true, passwordSet: true, deletionDueAt: null, consentCurrent: true }

function answer(url, init) {
  const [path] = url.split('?')
  const page = (rows, extra = {}) => ({ accounts: rows, total: 128, students: 127, matching: rows.length, shown: rows.length, page: 0, pageSize: 50, pendingDeletion: 2, purgeEnabled: false, ...extra })
  if (path === '/api/admin/overview') return OVERVIEW
  if (path === '/api/admin/accounts') return page(ACCOUNTS)
  if (path === '/api/admin/usage') return { rows: USAGE_ROWS, matching: 5, page: 0, pageSize: 50, days: 7, platformToday: 1_740_000, perStudentBudget: 400_000, withoutAnAccount: 38_000 }
  if (path === '/api/admin/gaps') return GAPS
  if (path === '/api/admin/actions') return ACTIONS
  if (path === '/api/admin/datasets') return DATASETS
  if (path === '/api/admin/personal-data/lookup') return SIGNED
  if (path === '/api/admin/settings/sign-up') return { open: JSON.parse(init?.body ?? '{"open":true}').open, setHere: true }
  return {}
}

export default function AdminPreview() {
  const [params] = useSearchParams()
  const { adopt } = useAuth()
  const [ready, setReady] = useState(false)
  useEffect(() => {
    const look = params.get('look')
    const mode = params.get('mode')
    if (look || mode) {
      setAppearance({ ...(look ? { palette: look } : {}), ...(mode ? { mode } : {}) })
    }
    globalThis.fetch = (url, init) =>
      Promise.resolve(new Response(JSON.stringify(answer(String(url), init)), { status: 200, headers: { 'Content-Type': 'application/json' } }))
    adopt({ accessToken: 'preview', expiresAt: new Date(Date.now() + 3_600_000).toISOString(), role: 'ADMINISTRATOR' })
    setReady(true)
  }, [adopt, params])
  return ready ? <Navigate to={params.get('to') ?? '/admin'} replace /> : null
}
