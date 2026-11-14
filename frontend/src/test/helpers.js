import { screen, within } from '@testing-library/react'
import { vi } from 'vitest'

/** A Response like the backend's: JSON, or problem+json for an error, or empty when no body is given. */
export function respond(status, body) {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: body === undefined ? {} : { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' },
  })
}

/** Stubs fetch with one response per call, in order; a call beyond the list fails the test loudly. */
export function stubFetch(...responses) {
  const queue = [...responses]
  const fetchMock = vi.fn(() => {
    if (queue.length === 0) {
      return Promise.reject(new Error('fetch called more times than the test expected'))
    }
    return Promise.resolve(queue.shift())
  })
  // The Profile screen's memory panel (item M3) loads its own notes. It is answered here, outside the queue and the mock's
  // record, so a test that is not about memory keeps its responses and call numbers as they were.
  // The Profile screen's interest check panel (Decision 83) is answered the same way: a student who has not taken the check and has
  // kept no line about the work they enjoy (Decision 95(c)).
  // The student shell asks whether the consent statement is current (Decision 90); a test that is not about it gets an agreed student.
  // The Profile screen's "The work I want" (Decision 102(c)) loads the student's picture; a test that is not about it gets an empty one.
  // Its "Stories you kept" (T-04) reads the record's stories, answered the same way.
  // The sign-in and create-account pages ask which other ways of signing in are offered (Decision 134); a test that is not about
  // Google gets none.
  vi.stubGlobal('fetch', (url, init = {}) =>
    (url === '/api/auth/providers' || url === '/api/memory' || url === '/api/interests' || url === '/api/interests/facets' || url === '/api/account/consent' ||
      url === '/api/picture' || url === '/api/record' || url === '/api/stories' || url === '/api/account/me') &&
    (init.method ?? 'GET') === 'GET'
      ? Promise.resolve(
          url === '/api/auth/providers'
            ? respond(200, { google: false })
            : url === '/api/memory'
            ? respond(200, NO_NOTES)
            : url === '/api/picture'
              ? respond(200, NO_PICTURE)
            : url === '/api/account/me'
              ? respond(200, NO_NAME)
            : url === '/api/record'
              ? respond(200, { entries: [], stories: [] })
            : url === '/api/stories'
              ? respond(200, { toFile: [], all: [] })
            : url === '/api/interests'
              ? respond(204)
              : url === '/api/interests/facets'
                ? respond(200, [])
                : respond(200, AGREED),
        )
      : fetchMock(url, init),
  )
  return fetchMock
}

/** What the student's name is asked for when a test is not about it: no name yet, addressed by the first. */
export const NO_NAME = { email: 'student@test.local', name: null, addressAs: 'FIRST_NAME' }

/** What "The work I want" is told when a test is not about it: nothing known yet, nothing being read. */
export const NO_PICTURE = { wanted: [], avoided: [], brings: [], reading: false }

/** What the consent check is told when a test is not about consent: the student has agreed to the current statement. */
export const AGREED = { version: 2, agreed: true }

/** What the memory panel is told when a test is not about memory: memory on, no notes. */
export const NO_NOTES = { available: true, enabled: true, notes: [] }

/** The server's own words for a student who has not taken the interest check (Decision 83). */
export const NO_INTEREST_CHECK = 'You have not taken the interest check yet. Take it to see careers linked to your interests.'

/** The JSON body of the nth fetch call. */
export function bodyOf(fetchMock, call = 0) {
  return JSON.parse(fetchMock.mock.calls[call][1].body)
}

/** A response to hand to {@link stubApi}: a fresh Response is made from it each time it is used. */
export function reply(status, body) {
  return { status, body }
}

/** One server-sent event, as the backend writes it. */
export const frame = (event, data) => `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`

/**
 * A stream of server-sent events the test feeds by hand: `send` writes text to the browser as it would arrive,
 * `close` ends it. Use `stream` as a route's reply: `{ status: 200, stream }`, or as a Response body.
 */
export function eventStream() {
  const encoder = new TextEncoder()
  let controller
  const stream = new ReadableStream({
    start(c) {
      controller = c
    },
  })
  return { stream, send: (text) => controller.enqueue(encoder.encode(text)), close: () => controller.close() }
}

/** A response that is held back until the test lets it go: the wait for an answer, made deterministic. */
export function deferred() {
  let resolve
  const promise = new Promise((done) => {
    resolve = done
  })
  return { promise, resolve }
}

/**
 * Stubs fetch by route, "METHOD /api/path". A route may be a reply, a function returning a reply (or a promise of
 * one, or a rejection), or a list of replies used in turn with the last one repeating. A request no route covers
 * is recorded in `unexpected`, which a test asserts is empty, so a screen that calls something it should not cannot
 * pass unnoticed.
 * The returned object counts the calls made to each route.
 */
export function stubApi(given) {
  // Every empty conversation asks for its starter questions (item P3); a test that is not about them gets none.
  // The empty assistant asks for its one suggestion (item J2); a test that is not about it gets none.
  const routes = {
    'GET /api/conversations/starters': reply(200, { questions: [] }),
    // The assistant is where a student lands, and it lists their conversations; a test that is not about them has none.
    'GET /api/conversations': reply(200, []),
    'GET /api/assistant/next-step': reply(200, { step: null }),
    // The empty assistant's "Continue where you left off" (DB-1) reads the latest coaching and practice; a test that is not about it gets none.
    'GET /api/cv-coaching': reply(200, []),
    // Profile's "Stories you kept" (T-04) reads the record's stories; a test that is not about them gets none.
    'GET /api/record': reply(200, { entries: [], stories: [] }),
    // Sprint 8E.4: the stories and where each stands; a test that is not about them has none
    'GET /api/stories': reply(200, { toFile: [], all: [] }),
    'GET /api/interviews': reply(200, { sessions: [], earlier: [] }),
    // The Profile screen's memory panel (item M3) loads its notes; a test that is not about memory gets none.
    'GET /api/memory': reply(200, NO_NOTES),
    // The Profile screen's "The work I want" (Decision 102(c)); a test that is not about it gets an empty picture.
    'GET /api/picture': reply(200, NO_PICTURE),
    // The interest check (Decision 83): the Profile screen's panel and the Recommendations screen's third list. A test that is not
    // about them gets a student who has not taken the check.
    'GET /api/interests': reply(204),
    'GET /api/interests/facets': reply(200, []),
    // The student shell's consent check (Decision 90): a test that is not about consent gets a student who has agreed.
    'GET /api/account/consent': reply(200, AGREED),
    // The student shell reads the student's name once (Decision 132); a test that is not about it gets a student with none.
    'GET /api/account/me': reply(200, NO_NAME),
    // The sign-in and create-account pages ask which other ways of signing in are offered (Decision 134); none, unless a test says so
    'GET /api/auth/providers': reply(200, { google: false }),
    'POST /api/recommendations/interests': reply(409, { status: 409, detail: NO_INTEREST_CHECK }),
    // The career picker (T-14) puts the student's recommended careers first, asked for when it first opens; a test that is not about
    // them gets a profile too thin to rank, so the picker lists every career without them.
    'POST /api/recommendations': reply(422, { status: 422, detail: 'Add to your profile first.' }),
    // The career picker's "Your directions" (Decision 149) reads the student's kept directions when it first opens; a test that is not
    // about them gets a student with none, so the group is not drawn.
    'GET /api/recommendations/directions': reply(200, { directions: [], notice: '', writtenAt: null }),
    ...given,
  }
  const used = {}
  const calls = []
  const unexpected = []
  const fetchMock = vi.fn((url, init = {}) => {
    const key = `${(init.method ?? 'GET').toUpperCase()} ${url}`
    calls.push(key)
    const route = routes[key]
    if (route === undefined) {
      // Rejected like a lost connection, so a screen cannot tell it from one: the test checks `unexpected` is empty.
      unexpected.push(key)
      return Promise.reject(new Error(`unexpected request: ${key}`))
    }
    let chosen = route
    if (Array.isArray(route)) {
      chosen = route[Math.min(used[key] ?? 0, route.length - 1)]
      used[key] = (used[key] ?? 0) + 1
    }
    const result = typeof chosen === 'function' ? chosen(init) : chosen
    return Promise.resolve(result).then((description) =>
      description.stream === undefined
        ? respond(description.status, description.body)
        : new Response(description.stream, { status: description.status, headers: { 'Content-Type': 'text/event-stream' } }),
    )
  })
  vi.stubGlobal('fetch', fetchMock)
  return {
    fetchMock,
    calls,
    unexpected,
    count: (key) => calls.filter((call) => call === key).length,
    bodyOf: (key, n = 0) => {
      const index = calls.map((call, i) => (call === key ? i : -1)).filter((i) => i >= 0)[n]
      return JSON.parse(fetchMock.mock.calls[index][1].body)
    },
  }
}

/**
 * Chooses a career in the searchable career picker (T-14): opens it by its label, then presses the career's row in the sheet. The
 * user is userEvent's; the label is the words of the field's label.
 */
export async function chooseCareer(user, label, title) {
  await user.click(screen.getByLabelText(label))
  const sheet = await screen.findByRole('dialog')
  await user.click((await within(sheet).findAllByRole('button', { name: title }))[0])
}

/** The hidden file input behind the upload control (T-14) whose button has this id: `user.upload` sends a file through it. */
export const fileInputOf = (id) => document.getElementById(`${id}-input`)
