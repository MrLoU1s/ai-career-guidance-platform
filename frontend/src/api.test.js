import { beforeEach, describe, expect, it, vi } from 'vitest'

import * as api from './api.js'
import { loadSession, saveSession } from './auth/session.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

function reply(status, body) {
  return Promise.resolve(
    new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' },
    }),
  )
}

let fetchMock
let unauthorized

beforeEach(() => {
  fetchMock = vi.fn()
  vi.stubGlobal('fetch', fetchMock)
  unauthorized = vi.fn()
  api.setUnauthorizedHandler(unauthorized)
})

describe('the api module (AGENTS.md section 8; the specification rule R1)', () => {
  it('calls relative /api paths only, with the bearer token on protected calls', async () => {
    saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false)
    fetchMock.mockReturnValue(reply(200, { declaredSkills: [] }))
    await api.getProfile()
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/profile')
    expect(init.headers.Authorization).toBe('Bearer abc')
  })

  it('sends no token on the public sign-in call', async () => {
    saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false)
    fetchMock.mockReturnValue(reply(200, { accessToken: 't', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' }))
    await api.signIn('a@strathmore.edu', 'password1', true)
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/login')
    expect(init.headers.Authorization).toBeUndefined()
    expect(JSON.parse(init.body)).toEqual({ email: 'a@strathmore.edu', password: 'password1', keepSignedIn: true })
  })

  it('ends the session on a 401 from a protected call: token cleared, handler called', async () => {
    saveSession({ accessToken: 'tampered', expiresAt: future, role: 'STUDENT' }, true)
    fetchMock.mockReturnValue(reply(401, { status: 401, detail: 'A valid sign-in is required.' }))
    await expect(api.getProfile()).rejects.toMatchObject({ status: 401 })
    expect(unauthorized).toHaveBeenCalledOnce()
    expect(loadSession()).toBeNull()
  })

  it('treats a 401 from sign-in as a failed sign-in, not an ended session, and keeps the server text', async () => {
    fetchMock.mockReturnValue(reply(401, { status: 401, detail: 'Email or password is incorrect.' }))
    const failure = await api.signIn('a@strathmore.edu', 'wrong-one', false).catch((error) => error)
    expect(failure).toBeInstanceOf(api.ApiError)
    expect(failure.detail).toBe('Email or password is incorrect.')
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('does not end the session on a 403: the role is wrong, the sign-in is not', async () => {
    saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false)
    fetchMock.mockReturnValue(reply(403, { status: 403, detail: 'You do not have access to this resource.' }))
    await expect(api.getProfile()).rejects.toMatchObject({ status: 403, detail: 'You do not have access to this resource.' })
    expect(unauthorized).not.toHaveBeenCalled()
    expect(loadSession()).not.toBeNull()
  })

  it('makes no request without a session, and ends it at once', async () => {
    await expect(api.getProfile()).rejects.toMatchObject({ status: 401 })
    expect(fetchMock).not.toHaveBeenCalled()
    expect(unauthorized).toHaveBeenCalledOnce()
  })

  it('maps Problem Details field errors by field, keeping the server text', async () => {
    saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false)
    fetchMock.mockReturnValue(
      reply(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [
          { field: 'declaredSkills[2]', message: 'at most 30 characters' },
          { field: 'courseHistory.programme', message: 'at most 80 characters' },
        ],
      }),
    )
    const failure = await api.saveProfile({}).catch((error) => error)
    expect(failure.fieldErrors).toEqual({
      'declaredSkills[2]': 'at most 30 characters',
      'courseHistory.programme': 'at most 80 characters',
    })
  })

  it('returns null for an empty 202 (registration and reset requests)', async () => {
    fetchMock.mockReturnValue(Promise.resolve(new Response(null, { status: 202 })))
    await expect(api.requestPasswordReset('a@strathmore.edu')).resolves.toBeNull()
  })

  it('reports a failed connection as a network error, not as a server message', async () => {
    fetchMock.mockReturnValue(Promise.reject(new TypeError('Failed to fetch')))
    await expect(api.requestPasswordReset('a@strathmore.edu')).rejects.toMatchObject({ kind: 'network', detail: null })
  })

  it('waits longer for an answer than the server does (200 s against its 180 s)', () => {
    expect(api.ANSWER_TIMEOUT_MS).toBeGreaterThan(180_000)
  })
})
