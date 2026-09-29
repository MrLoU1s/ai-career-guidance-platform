import { describe, expect, it } from 'vitest'

import { clearSession, homeFor, loadSession, saveSession } from './session.js'

const KEY = 'careerguidance.session'
const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
const past = new Date(Date.now() - 1000).toISOString()
const student = { accessToken: 'token-a', expiresAt: future, role: 'STUDENT' }

describe('token storage (FR-01 rule 3; Decision 53, D6)', () => {
  it('keeps an unticked sign-in in sessionStorage only', () => {
    saveSession(student, false)
    expect(window.sessionStorage.getItem(KEY)).not.toBeNull()
    expect(window.localStorage.getItem(KEY)).toBeNull()
    expect(loadSession()).toEqual(student)
  })

  it('keeps a "Keep me signed in" sign-in in localStorage only', () => {
    saveSession(student, true)
    expect(window.localStorage.getItem(KEY)).not.toBeNull()
    expect(window.sessionStorage.getItem(KEY)).toBeNull()
    expect(loadSession()).toEqual(student)
  })

  it('clears the other store when signing in again, so a token never lingers', () => {
    saveSession(student, true)
    saveSession({ ...student, accessToken: 'token-b' }, false)
    expect(window.localStorage.getItem(KEY)).toBeNull()
    expect(loadSession().accessToken).toBe('token-b')
  })

  it('stores nothing but the token, its expiry and the role', () => {
    saveSession({ ...student, tokenType: 'Bearer', email: 'x@strathmore.edu' }, false)
    expect(Object.keys(JSON.parse(window.sessionStorage.getItem(KEY))).sort()).toEqual([
      'accessToken',
      'expiresAt',
      'role',
    ])
  })

  it('clears both stores on sign-out', () => {
    saveSession(student, true)
    window.sessionStorage.setItem(KEY, JSON.stringify(student))
    clearSession()
    expect(window.localStorage.getItem(KEY)).toBeNull()
    expect(window.sessionStorage.getItem(KEY)).toBeNull()
  })

  it('treats an expired token as absent and clears it', () => {
    saveSession({ ...student, expiresAt: past }, true)
    expect(loadSession()).toBeNull()
    expect(window.localStorage.getItem(KEY)).toBeNull()
  })

  it.each([
    ['not JSON', '{oops'],
    ['an unknown role', JSON.stringify({ ...student, role: 'ROOT' })],
    ['no token', JSON.stringify({ ...student, accessToken: '' })],
    ['no expiry', JSON.stringify({ accessToken: 't', role: 'STUDENT' })],
  ])('treats a stored value with %s as absent', (_case, raw) => {
    window.sessionStorage.setItem(KEY, raw)
    expect(loadSession()).toBeNull()
    expect(window.sessionStorage.getItem(KEY)).toBeNull()
  })

  it('sends each role to its own home', () => {
    expect(homeFor('STUDENT')).toBe('/dashboard')
    expect(homeFor('ADMINISTRATOR')).toBe('/admin')
  })
})
