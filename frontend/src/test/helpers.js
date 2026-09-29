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
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

/** The JSON body of the nth fetch call. */
export function bodyOf(fetchMock, call = 0) {
  return JSON.parse(fetchMock.mock.calls[call][1].body)
}
