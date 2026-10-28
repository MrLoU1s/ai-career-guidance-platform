import { beforeEach, describe, expect, it, vi } from 'vitest'

import * as api from './api.js'
import { clearSession, loadSession, saveSession } from './auth/session.js'
import { eventStream, frame } from './test/helpers.js'

const clearSessionForTest = () => clearSession()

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

  it('waits for a chat answer as long as the worst case on the server: a queue wait and its own limit (130 s)', () => {
    // The server's chat limit is 60 s (Decision 90); a queued question waits for a place of the same length, and a 10 s margin.
    expect(api.ANSWER_TIMEOUT_MS).toBe(130_000)
    expect(api.ANSWER_TIMEOUT_MS).toBeGreaterThan(2 * 60_000)
  })

  it('waits only for the upload when coaching starts, because the run is a background job (Decision 98, C6)', () => {
    expect(api.UPLOAD_TIMEOUT_MS).toBe(60_000)
  })
})

describe('the raw-body upload path (Decision 58, R1 and R5)', () => {
  const cv = new File([new Uint8Array([37, 80, 68, 70, 45])], 'my-private-cv.pdf', { type: 'application/pdf' })

  beforeEach(() => {
    saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false)
    fetchMock.mockImplementation(() => reply(202, { coachingRunId: 1 }))
  })

  it('sends the file itself as the body: no JSON, no form, no field around it', async () => {
    await api.startCoaching(cv, { careerId: 'C001' })
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/cv-coaching?careerId=C001')
    expect(init.method).toBe('POST')
    expect(init.body).toBe(cv)
    expect(init.body).not.toBeInstanceOf(FormData)
    expect(init.headers['Content-Type']).toBe('application/octet-stream')
    expect(init.headers.Authorization).toBe('Bearer abc')
  })

  it('never puts the file name in the request: not in the address, not in a header', async () => {
    await api.startCoaching(cv, { careerId: 'C001' })
    const [url, init] = fetchMock.mock.calls[0]
    expect(`${url} ${JSON.stringify(init.headers)}`).not.toMatch(/my-private-cv|\.pdf/i)
  })

  it('names the career and the job description, when there are any, as query parameters and nothing else', async () => {
    await api.startCoaching(cv, { careerId: 'C001', jobDescriptionId: 7 })
    await api.startCoaching(cv, { jobDescriptionId: 7 })
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      '/api/cv-coaching?careerId=C001&jobDescriptionId=7',
      '/api/cv-coaching?jobDescriptionId=7',
    ])
  })

  it('leaves the JSON calls as they were: a JSON body and a JSON content type', async () => {
    fetchMock.mockReturnValue(reply(200, {}))
    await api.saveProfile({ declaredSkills: [] })
    const [, init] = fetchMock.mock.calls[0]
    expect(init.headers['Content-Type']).toBe('application/json')
    expect(JSON.parse(init.body)).toEqual({ declaredSkills: [] })
  })

  it('gives the upload its own wait of 60 s', async () => {
    const timers = vi.spyOn(globalThis, 'setTimeout')
    await api.startCoaching(cv, { careerId: 'C001' })
    expect(timers.mock.calls.map((call) => call[1])).toContain(60_000)
  })

  it('gives a chat question the 130 s wait', async () => {
    const timers = vi.spyOn(globalThis, 'setTimeout')
    fetchMock.mockReturnValue(reply(201, {}))
    await api.ask(3, 'What does an accountant do?')
    expect(timers.mock.calls.map((call) => call[1])).toContain(130_000)
  })

  it('lists past coaching and opens one with plain GETs: no body, so nothing is stored by looking', async () => {
    fetchMock.mockImplementation(() => reply(200, []))
    await api.listCoachingRuns()
    await api.getCoachingRun(7)
    await api.getCoachingRun('../conversations')

    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      '/api/cv-coaching',
      '/api/cv-coaching/7',
      // An identifier is encoded, so it can never reach a different route.
      '/api/cv-coaching/..%2Fconversations',
    ])
    for (const [, init] of fetchMock.mock.calls) {
      expect(init.method ?? 'GET').toBe('GET')
      expect(init.body).toBeUndefined()
    }
  })

  it('reads the careers list from /api/careers', async () => {
    fetchMock.mockReturnValue(reply(200, [{ careerId: 'C001', title: 'Software Engineer' }]))
    await expect(api.listCareers()).resolves.toEqual([{ careerId: 'C001', title: 'Software Engineer' }])
    expect(fetchMock.mock.calls[0][0]).toBe('/api/careers')
  })

  it('shows the server text of a refused upload as sent, with the status', async () => {
    fetchMock.mockReturnValue(reply(413, { status: 413, detail: 'This file is larger than 5 MB, so it cannot be read.' }))
    await expect(api.startCoaching(cv, { careerId: 'C001' })).rejects.toMatchObject({
      status: 413,
      detail: 'This file is larger than 5 MB, so it cannot be read.',
    })
  })
})

describe('the answer as a stream of events (item B4)', () => {
  const message = { messageId: 2, sender: 'ASSISTANT', content: 'Start with your contact details.', retrievedFrom: [] }

  const streamOf = (...chunks) => {
    const sse = eventStream()
    chunks.forEach((chunk) => sse.send(chunk))
    sse.close()
    return Promise.resolve(new Response(sse.stream, { status: 200, headers: { 'Content-Type': 'text/event-stream;charset=UTF-8' } }))
  }

  beforeEach(() => {
    saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false)
  })

  it('asks for an event stream with the token, and hands back the steps, the pieces and the stored message in order', async () => {
    const seen = []
    fetchMock.mockReturnValue(
      streamOf(
        frame('status', { step: 'searching' }),
        frame('status', { step: 'writing' }),
        frame('delta', { text: 'Start with ' }),
        frame('delta', { text: 'your contact details.' }),
        frame('done', message),
      ),
    )

    const result = await api.askStreaming(3, 'What goes in a CV?', {
      onStatus: (step) => seen.push(['status', step]),
      onDelta: (text) => seen.push(['delta', text]),
    })

    expect(result).toEqual(message)
    expect(seen).toEqual([
      ['status', 'searching'],
      ['status', 'writing'],
      ['delta', 'Start with '],
      ['delta', 'your contact details.'],
    ])
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/conversations/3/messages')
    expect(init.headers.Accept).toContain('text/event-stream')
    expect(init.headers.Authorization).toBe('Bearer abc')
    expect(JSON.parse(init.body)).toEqual({ question: 'What goes in a CV?' })
  })

  it('reads events that arrive split across chunks, and ignores the keep-alive comments', async () => {
    const whole = frame('delta', { text: 'Hello' }) + ': keepalive\n\n' + frame('done', message)
    fetchMock.mockReturnValue(streamOf(whole.slice(0, 17), whole.slice(17, 60), whole.slice(60)))
    const pieces = []

    const result = await api.askStreaming(3, 'Q', { onDelta: (text) => pieces.push(text) })

    expect(pieces).toEqual(['Hello'])
    expect(result).toEqual(message)
  })

  it("turns an error event into the server's own status and words", async () => {
    fetchMock.mockReturnValue(
      streamOf(frame('status', { step: 'writing' }), frame('error', { status: 503, message: 'An answer could not be produced right now. Please try again.' })),
    )

    await expect(api.askStreaming(3, 'Q')).rejects.toMatchObject({
      kind: 'http',
      status: 503,
      detail: 'An answer could not be produced right now. Please try again.',
    })
  })

  it('treats a stream that ends without its last event as a lost connection', async () => {
    fetchMock.mockReturnValue(streamOf(frame('delta', { text: 'Start' })))

    await expect(api.askStreaming(3, 'Q')).rejects.toMatchObject({ kind: 'network' })
  })

  it('ends a stream that goes silent for 20 seconds as stalled, but not one that keeps beating (ledger V-31)', async () => {
    vi.useFakeTimers()
    try {
      const beating = eventStream()
      fetchMock.mockReturnValueOnce(
        Promise.resolve(new Response(beating.stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })),
      )
      const answered = api.askStreaming(3, 'Q')
      for (let i = 0; i < 5; i++) {
        await vi.advanceTimersByTimeAsync(8_000)
        beating.send(': keepalive\n\n')
      }
      beating.send(frame('done', message))
      beating.close()
      expect(await answered).toEqual(message)

      const silent = eventStream()
      fetchMock.mockReturnValueOnce(
        Promise.resolve(new Response(silent.stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })),
      )
      const stalled = api.askStreaming(3, 'Q')
      const outcome = expect(stalled).rejects.toMatchObject({ kind: 'stalled' })
      silent.send(frame('status', { step: 'writing' }))
      await vi.advanceTimersByTimeAsync(20_000)
      await outcome
    } finally {
      vi.useRealTimers()
    }
  })

  it('reads a plain JSON reply as the answer, so a server that does not stream still works', async () => {
    fetchMock.mockReturnValue(reply(200, message))

    expect(await api.askStreaming(3, 'Q')).toEqual(message)
  })

  it('reads a refusal before the stream opens as the server sent it, and ends the session on a 401', async () => {
    fetchMock.mockReturnValueOnce(reply(404, { detail: 'Conversation not found.' }))
    await expect(api.askStreaming(3, 'Q')).rejects.toMatchObject({ status: 404, detail: 'Conversation not found.' })

    fetchMock.mockReturnValueOnce(reply(401, { detail: 'Unauthorized' }))
    await expect(api.askStreaming(3, 'Q')).rejects.toMatchObject({ status: 401 })
    expect(unauthorized).toHaveBeenCalled()
  })

  it('has no token and no stream to read once the session is gone', async () => {
    clearSessionForTest()

    await expect(api.askStreaming(3, 'Q')).rejects.toMatchObject({ status: 401 })
    expect(fetchMock).not.toHaveBeenCalled()
  })
})

describe('the interest check and the stronger version (Decision 83)', () => {
  beforeEach(() => saveSession({ accessToken: 'abc', expiresAt: future, role: 'STUDENT' }, false))

  it('reads the check, the result and the list through relative paths with the token, and sends only what the student gave (the answers, the questions, the kept lines and the pilot box)', async () => {
    fetchMock.mockImplementation(() => reply(200, {}))
    const asked = [{ question: 'Which Tuesday?', choices: ['Fix', 'Plan'], choice: 0, ownWords: null }]

    await api.getInterestCheck()
    await api.getInterestResult()
    await api.saveInterestResult({ answers: [0, 1, 2] })
    await api.saveInterestResult({ answers: [0, 1, 2], facets: [{ text: 'Likes fixing things', edited: false }], pilot: true })
    await api.nextInterestQuestion({ answers: [0, 1, 2], asked, finish: true })
    await api.getInterestFacets()
    await api.keepInterestFacets(['Wants outdoor work'])
    await api.deleteInterestFacet(4)
    await api.deleteInterestResult()
    await api.recommendLinkedToInterests()
    await api.continueAfterInterestCheck(12, 'done')

    const calls = fetchMock.mock.calls.map(([url, init]) => `${init.method ?? 'GET'} ${url}`)
    expect(calls).toEqual([
      'GET /api/interests/check',
      'GET /api/interests',
      'PUT /api/interests',
      'PUT /api/interests',
      'POST /api/interests/questions',
      'GET /api/interests/facets',
      'POST /api/interests/facets',
      'DELETE /api/interests/facets/4',
      'DELETE /api/interests',
      'POST /api/recommendations/interests',
      'POST /api/conversations/12/interest-check',
    ])
    // no say-back sends no facets at all, so the lines the student had stay as they were (Decision 95(c))
    expect(JSON.parse(fetchMock.mock.calls[2][1].body)).toEqual({ answers: [0, 1, 2], pilot: false })
    expect(JSON.parse(fetchMock.mock.calls[3][1].body)).toEqual({
      answers: [0, 1, 2],
      facets: [{ text: 'Likes fixing things', edited: false }],
      pilot: true,
    })
    expect(JSON.parse(fetchMock.mock.calls[4][1].body)).toEqual({ answers: [0, 1, 2], asked, finish: true })
    expect(JSON.parse(fetchMock.mock.calls[6][1].body)).toEqual({ facets: ['Wants outdoor work'] })
    expect(JSON.parse(fetchMock.mock.calls[10][1].body)).toEqual({ outcome: 'done' })
    expect(fetchMock.mock.calls.every(([, init]) => init.headers.Authorization === 'Bearer abc')).toBe(true)
  })

  it('asks for a stronger version with its own flag and the usual stream', async () => {
    fetchMock.mockReturnValue(reply(200, { messageId: 9 }))

    await api.askStreaming(7, 'Show me a stronger version', { rewrite: true })

    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ question: 'Show me a stronger version', rewrite: true })
    expect(fetchMock.mock.calls[0][0]).toBe('/api/conversations/7/messages')
  })
})

describe('reads that try again (ledger V-31; Decision 97, S1)', () => {
  beforeEach(() => {
    saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  })

  it('tries a read once more after a lost connection or an edge failure, and not after a refusal', async () => {
    fetchMock.mockReturnValueOnce(Promise.reject(new TypeError('Failed to fetch')))
    fetchMock.mockReturnValueOnce(reply(200, []))
    expect(await api.listCoachingRuns()).toEqual([])
    expect(fetchMock).toHaveBeenCalledTimes(2)

    fetchMock.mockReset()
    fetchMock.mockReturnValueOnce(reply(524, null))
    fetchMock.mockReturnValueOnce(reply(200, { results: [] }))
    expect(await api.recommend()).toEqual({ results: [] })
    expect(fetchMock).toHaveBeenCalledTimes(2)

    fetchMock.mockReset()
    fetchMock.mockReturnValue(reply(409, { detail: 'Take the interest check first.' }))
    await expect(api.recommendLinkedToInterests()).rejects.toMatchObject({ status: 409 })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('gives up after the second try, and never repeats a write', async () => {
    fetchMock.mockReturnValue(Promise.reject(new TypeError('Failed to fetch')))
    await expect(api.getMemory()).rejects.toMatchObject({ kind: 'network' })
    expect(fetchMock).toHaveBeenCalledTimes(2)

    fetchMock.mockClear()
    await expect(api.markCareer('C001', 'interested')).rejects.toMatchObject({ kind: 'network' })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})
