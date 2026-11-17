// The one module that talks to the backend (AGENTS.md section 8; Decision 53). Nothing else calls fetch.
//
// - Paths are relative (/api/...): Caddy, or the Vite dev server's proxy, routes them to the backend on the
//   same origin, so no backend address is ever compiled into the app and CORS cannot arise.
// - Every protected call carries the stored bearer token (FR-01 rule 4).
// - Errors arrive as RFC 9457 Problem Details and are turned into an ApiError carrying the server's own
//   detail and its per-field messages, which screens show as sent (the specification's rule R2).
// - A 401 on a protected call means the session is over: the token is cleared and the registered handler
//   returns the app to sign-in. A 401 from sign-in itself is a wrong password, not an ended session.

import { clearSession, loadSession } from './auth/session.js'
import { platformAnswered, platformFailed } from './platformStatus.js'

const DEFAULT_TIMEOUT_MS = 30_000
// The server abandons a chat answer after 60 s (Decision 90; app.llm.chat-timeout). A question queued behind a full set of
// the guard's places waits for one to finish, so the browser allows a queue wait of the same length and a 10 s margin.
export const ANSWER_TIMEOUT_MS = 130_000
// Starting CV coaching reads the CV and returns at once; the run is a background job read again by the screen (Decision 98, C6).
export const UPLOAD_TIMEOUT_MS = 60_000
// Ledger V-31 (Decision 97, S1): the leg from a Kenyan network through Cloudflare can stall a response for minutes after the
// server has finished. A stream sends a comment every 8 s, so 20 s with nothing at all is a stall, not a slow answer: the
// browser stops waiting and the caller reads the stored answer.
export const STREAM_SILENCE_MS = 20_000
// A read (a GET, or a POST that only ranks and may be repeated) tries twice, each try with half the read's limit, after a
// short pause. Only a lost connection, a try that ran out of time or the edge's own failures are tried again; the server's
// own refusals are not.
export const READ_RETRY_PAUSE_MS = 1_500
const RETRIED_STATUSES = new Set([502, 504, 520, 521, 522, 523, 524])
// What the edge answers when nothing behind it does (T-32): these, and a lost connection or a call that ran out of time, are "the platform
// is not answering"; any other answer, a refusal included, is the platform being there.
const UNANSWERED_STATUSES = new Set([...RETRIED_STATUSES, 503, 530])

export class ApiError extends Error {
  /**
   * @param {'http'|'network'|'timeout'|'stalled'} kind
   * @param {number|null} status
   * @param {string|null} detail the server's message, shown as sent
   * @param {Record<string,string>} fieldErrors field path -> message, e.g. {"declaredSkills[2]": "at most 30 characters"}
   */
  constructor(kind, status = null, detail = null, fieldErrors = {}) {
    super(detail ?? kind)
    this.kind = kind
    this.status = status
    this.detail = detail
    this.fieldErrors = fieldErrors
  }
}

let unauthorizedHandler = () => {}

/** Registered once by the auth provider: what to do when the session turns out to be over. */
export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

function sessionEnded() {
  clearSession()
  unauthorizedHandler()
}

// `body` is JSON. `file` is the one other kind: a File or Blob sent as the raw request body, unchanged, with no name and
// no field around it (the CV upload, Decision 58 R1). It is the one place this module sends bytes that are not JSON.
async function request(path, options = {}) {
  try {
    const result = await attempt(path, options)
    platformAnswered()
    return result
  } catch (error) {
    if (error instanceof ApiError && (error.kind !== 'http' || UNANSWERED_STATUSES.has(error.status))) {
      platformFailed()
    } else {
      platformAnswered()
    }
    throw error
  }
}

async function attempt(path, options) {
  const { method = 'GET', read = method === 'GET', timeoutMs = DEFAULT_TIMEOUT_MS } = options
  if (!read) {
    return once(path, options)
  }
  const perTry = Math.ceil(timeoutMs / 2)
  try {
    return await once(path, { ...options, timeoutMs: perTry })
  } catch (error) {
    if (!(error instanceof ApiError) || !(error.kind !== 'http' || RETRIED_STATUSES.has(error.status))) {
      throw error
    }
  }
  await new Promise((resolve) => setTimeout(resolve, READ_RETRY_PAUSE_MS))
  return once(path, { ...options, timeoutMs: perTry })
}

async function once(path, { method = 'GET', body, file, auth = true, timeoutMs = DEFAULT_TIMEOUT_MS } = {}) {
  const headers = { Accept: 'application/json, application/problem+json' }
  if (auth) {
    const session = loadSession()
    if (session === null) {
      sessionEnded()
      throw new ApiError('http', 401, null)
    }
    headers.Authorization = `Bearer ${session.accessToken}`
  }
  if (file !== undefined) {
    headers['Content-Type'] = 'application/octet-stream'
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }

  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  let response
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers,
      body: file !== undefined ? file : body === undefined ? undefined : JSON.stringify(body),
      signal: controller.signal,
    })
  } catch (error) {
    throw new ApiError(error?.name === 'AbortError' ? 'timeout' : 'network')
  } finally {
    clearTimeout(timer)
  }

  const text = await response.text()
  const payload = text ? safeJson(text) : null
  if (response.ok) {
    return payload
  }
  if (response.status === 401 && auth) {
    sessionEnded()
  }
  throw problem(response.status, payload)
}

function safeJson(text) {
  try {
    return JSON.parse(text)
  } catch {
    return null
  }
}

function problem(status, payload) {
  const fieldErrors = {}
  for (const error of Array.isArray(payload?.errors) ? payload.errors : []) {
    if (typeof error?.field === 'string' && !(error.field in fieldErrors)) {
      fieldErrors[error.field] = String(error.message ?? '')
    }
  }
  const detail = typeof payload?.detail === 'string' ? payload.detail : null
  const error = new ApiError('http', status, detail, fieldErrors)
  // FR-14: the right password for an account whose own deletion is waiting names the date, so the screen can offer to restore it
  if (typeof payload?.code === 'string') {
    error.code = payload.code
  }
  if (typeof payload?.deletionDueAt === 'string') {
    error.deletionDueAt = payload.deletionDueAt
  }
  return error
}

// FR-01, FR-11, FR-12: the four public endpoints.
export const signIn = (email, password, keepSignedIn) =>
  request('/auth/login', { method: 'POST', body: { email, password, keepSignedIn }, auth: false })
// Decision 134: a name, an address at any domain and the consent; a six-digit code is then sent to the address (202, always).
export const register = (name, email, consentAccepted) =>
  request('/auth/register', { method: 'POST', body: { name, email, consentAccepted }, auth: false })
// The code typed back, for `register` or `reset`: { token } for the set-password step. The name and the consent are sent again for
// `register`, because the account is created only now.
export const verifyCode = (email, purpose, code, name = null, consentAccepted = false) =>
  request('/auth/code/verify', { method: 'POST', body: { email, purpose, code, name, consentAccepted }, auth: false })
// Which other ways of signing in are offered: { google: true|false }
export const getSignInProviders = () => request('/auth/providers', { auth: false })
// "Create my account" after a first Google sign-in: the account is made now, with the consent; answers as sign-in does.
export const completeGoogleSignUp = (pending, consentAccepted) =>
  request('/auth/google/complete', { method: 'POST', body: { pending, consentAccepted }, auth: false })
export const requestPasswordReset = (email) =>
  request('/auth/password-reset', { method: 'POST', body: { email }, auth: false })
export const setPassword = (token, newPassword) =>
  request('/auth/password', { method: 'POST', body: { token, newPassword }, auth: false })
// Decision 100(b): ends every sign-in of this account, this one too (204).
export const signOutEverywhere = () => request('/account/sign-out-everywhere', { method: 'POST' })

// Decision 154: "Download my data", the student's own copy of everything held about them, as one JSON file (a Blob). It needs a sign-in
// from the last 15 minutes (403 otherwise) and is limited to one an hour (429); both come with the words to show.
export async function downloadMyData() {
  const session = loadSession()
  if (session === null) {
    sessionEnded()
    throw new ApiError('http', 401, null)
  }
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), DEFAULT_TIMEOUT_MS)
  let response
  try {
    response = await fetch('/api/account/data-export', {
      headers: { Accept: 'application/json, application/problem+json', Authorization: `Bearer ${session.accessToken}` },
      signal: controller.signal,
    })
  } catch (error) {
    throw new ApiError(error?.name === 'AbortError' ? 'timeout' : 'network')
  } finally {
    clearTimeout(timer)
  }
  if (!response.ok) {
    if (response.status === 401) {
      sessionEnded()
    }
    const text = await response.text()
    throw problem(response.status, text ? safeJson(text) : null)
  }
  return response.blob()
}

// FR-14 (Decision 112(a)): a student's own deletion of their account. {deletionDueAt}: the date a press now would delete it on, and
// after the press the date it will be deleted on. The press ends every sign-in, this one too.
export const getDeletionDate = () => request('/account/deletion')
export const scheduleDeletion = () => request('/account/deletion', { method: 'POST' })
// FR-14 rule 4: "Restore my account" on the sign-in screen; answers as sign-in does.
export const restoreAccount = (email, password, keepSignedIn) =>
  request('/auth/restore', { method: 'POST', body: { email, password, keepSignedIn }, auth: false })

// Decision 90 (v2 plan 6.3): the consent statement is versioned. {version, agreed}: agreed is false for an account that agreed to an
// older statement, which is shown the new one before anything else.
export const getConsent = () => request('/account/consent')
export const acceptConsent = () => request('/account/consent', { method: 'POST', body: { accepted: true } })

// Decision 132: the student's name and how the app addresses them; shown inside the app, never sent to the model. {email, name, addressAs}
export const getMe = () => request('/account/me')
export const saveMe = (name, addressAs) => request('/account/me', { method: 'PUT', body: { name, addressAs } })

// FR-02.
export const getProfile = () => request('/profile')
export const saveProfile = (profile) => request('/profile', { method: 'PUT', body: profile })

// FR-03.
export const listConversations = () => request('/conversations')
// With a flow (items G1, G2, G4) the conversation begins in it: {flow: 'onboarding' | 'exploration' | 'cv-coaching', coachingRunId?}.
export const startConversation = (options) =>
  options === undefined ? request('/conversations', { method: 'POST' }) : request('/conversations', { method: 'POST', body: options })
export const getMessages = (conversationId) => request(`/conversations/${encodeURIComponent(conversationId)}/messages`)
// E3 (Decision 100(i)): the version arrows show the branch under the version chosen; the answer is the path then shown.
export const switchVersion = (conversationId, messageId) =>
  request(`/conversations/${encodeURIComponent(conversationId)}/head`, { method: 'PUT', body: { messageId } })
// Stop (E3 plan §6): the answer being written in this conversation stops; what it wrote is stored and arrives as the stream's end.
export const stopAnswer = (conversationId) => request(`/conversations/${encodeURIComponent(conversationId)}/stop`, { method: 'POST' })
// Decision 112(f): deleting a conversation (204), and naming it ({title}; an empty name gives back the title from its first question).
export const deleteConversation = (conversationId) =>
  request(`/conversations/${encodeURIComponent(conversationId)}`, { method: 'DELETE' })
export const renameConversation = (conversationId, title) =>
  request(`/conversations/${encodeURIComponent(conversationId)}/title`, { method: 'PUT', body: { title } })
// Item X3: "Helpful" (true), "Not helpful" (false) or the vote taken back (null) on one answer; 409 for a message that is not an answer.
export const rateAnswer = (conversationId, messageId, helpful) =>
  request(`/conversations/${encodeURIComponent(conversationId)}/messages/${encodeURIComponent(messageId)}/feedback`, {
    method: 'PUT',
    body: { helpful },
  })
export const ask = (conversationId, question) =>
  request(`/conversations/${encodeURIComponent(conversationId)}/messages`, {
    method: 'POST',
    body: { question },
    timeoutMs: ANSWER_TIMEOUT_MS,
  })
// Item B4 (Decision 64): the same question, answered as a stream of Server-Sent Events. `fetch` reads the stream, not
// EventSource, because EventSource cannot send the Authorization header the token needs. The events are `status` (a step:
// understanding, reading-profile, searching, queued, writing), `delta` (a piece of the answer), `done` (the stored message,
// which replaces what was streamed) and `error` (the status and words the plain endpoint would have sent). A server that
// answers with plain JSON instead (streaming switched off, or an older server) is read as a plain reply, so the caller
// need not know which it got. A stream that ends without `done` is a lost connection: the stored messages are the truth.
// The answer limit covers the whole stream, not only the wait for its first byte. Twenty seconds with nothing at all, not even the
// server's keep-alive, ends the wait as `stalled` (ledger V-31): the caller then reads the stored messages until the answer is there.
// `more` is the "Tell me more" button (item X2): the server stores and answers its own fixed words and makes no new search.
// `rewrite` is "Show me a stronger version" under the guidance of a practice interview answer (Decision 83(e)): likewise the server's own
// words, no new search, and the reply is a rewrite of the student's latest answer.
// `editOf` (Sprint 8B, E3; Decision 100(i)) is the id of the student's own message this question edits: the server answers it from that
// message's place and keeps the earlier version.
export async function askStreaming(
  conversationId,
  question,
  { onStatus, onDelta, onReset, more = false, rewrite = false, editOf = null } = {},
) {
  const body = more ? { question, more: true } : rewrite ? { question, rewrite: true } : editOf != null ? { question, editOf } : { question }
  return streamTurn(`/api/conversations/${encodeURIComponent(conversationId)}/messages`, body, { onStatus, onDelta, onReset })
}

// "Regenerate" under an answer (E3): the same question answered again, streamed exactly as a question is.
export async function regenerateStreaming(conversationId, messageId, { onStatus, onDelta, onReset } = {}) {
  return streamTurn(
    `/api/conversations/${encodeURIComponent(conversationId)}/messages/${encodeURIComponent(messageId)}/regenerate`,
    null,
    { onStatus, onDelta, onReset },
  )
}

async function streamTurn(path, requestBody, { onStatus, onDelta, onReset }) {
  const session = loadSession()
  if (session === null) {
    sessionEnded()
    throw new ApiError('http', 401, null)
  }
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), ANSWER_TIMEOUT_MS)
  // Restarted by the response's arrival and by every piece of the stream; when it fires the wait is a stall (ledger V-31).
  let stalled = false
  let silence
  let reader = null
  const heard = () => {
    clearTimeout(silence)
    silence = setTimeout(() => {
      stalled = true
      controller.abort()
      // a stream's pending read does not always end with the abort; cancelling the reader ends it
      reader?.cancel().catch(() => {})
    }, STREAM_SILENCE_MS)
  }
  heard()
  try {
    let response
    try {
      response = await fetch(path, {
        method: 'POST',
        headers: {
          Accept: 'text/event-stream, application/json, application/problem+json',
          'Content-Type': 'application/json',
          Authorization: `Bearer ${session.accessToken}`,
        },
        body: requestBody === null ? undefined : JSON.stringify(requestBody),
        signal: controller.signal,
      })
    } catch (error) {
      throw new ApiError(stalled ? 'stalled' : error?.name === 'AbortError' ? 'timeout' : 'network')
    }
    heard()
    const type = response.headers.get('Content-Type') ?? ''
    if (!response.ok || !type.startsWith('text/event-stream') || response.body === null) {
      const text = await response.text()
      const payload = text ? safeJson(text) : null
      if (response.ok) {
        return payload
      }
      if (response.status === 401) {
        sessionEnded()
      }
      throw problem(response.status, payload)
    }
    return await readEvents(response.body, { onStatus, onDelta, onReset, heard, opened: (r) => (reader = r) })
  } catch (error) {
    if (stalled) {
      throw new ApiError('stalled')
    }
    throw error instanceof ApiError ? error : new ApiError(error?.name === 'AbortError' ? 'timeout' : 'network')
  } finally {
    clearTimeout(timer)
    clearTimeout(silence)
  }
}

/** Reads server-sent events until the stream ends; returns the `done` message, or throws the `error` event's problem. */
async function readEvents(body, { onStatus, onDelta, onReset, heard, opened }) {
  const reader = body.getReader()
  opened?.(reader)
  const decoder = new TextDecoder()
  let buffer = ''
  let done = null
  const handle = (frame) => {
    let event = 'message'
    const data = []
    for (const line of frame.split('\n')) {
      if (line.startsWith('event:')) {
        event = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        data.push(line.slice(5).replace(/^ /, ''))
      }
    }
    if (data.length === 0) {
      return // a comment (the server's keep-alive) or an empty frame
    }
    const payload = safeJson(data.join('\n'))
    if (payload === null) {
      return
    }
    if (event === 'status') {
      onStatus?.(payload.step)
    } else if (event === 'delta') {
      onDelta?.(payload.text ?? '')
    } else if (event === 'reset') {
      // the text so far was not the answer: the assistant went on to use a tool (Decision 92)
      onReset?.()
    } else if (event === 'done') {
      done = payload
    } else if (event === 'error') {
      throw problem(payload.status ?? 500, { detail: payload.message })
    }
  }
  for (;;) {
    const { value, done: finished } = await reader.read()
    heard?.()
    buffer += decoder.decode(value, { stream: !finished }).replace(/\r\n/g, '\n')
    let end
    while ((end = buffer.indexOf('\n\n')) >= 0) {
      handle(buffer.slice(0, end))
      buffer = buffer.slice(end + 2)
    }
    if (finished) {
      break
    }
  }
  if (buffer.trim() !== '') {
    handle(buffer)
  }
  if (done === null) {
    throw new ApiError('network')
  }
  return done
}

// FR-06 (UC-06), version 2 (Decision 99). A practice session is its own record, no longer a conversation. Starting one takes an
// active career and, if the student chooses, one of their kept job descriptions; the server answers at once and prepares the
// questions in the background, so the screen reads the session until it is READY. Each answer, skip, move-on or end names how many
// turns the screen had shown (`seen`), so the same answer sent twice over a stalling connection is stored once; it is not one of the
// reads that try twice. Everything is the caller's own; another student's session is a 404 with the server's own words.
export const TURN_TIMEOUT_MS = 90_000
export const startInterview = ({ careerId, jobDescriptionId = null, exampleKind = '', includeProjects = false }) =>
  request('/interviews', {
    method: 'POST',
    body: {
      careerId,
      ...(jobDescriptionId ? { jobDescriptionId } : {}),
      ...(exampleKind ? { exampleKind } : {}),
      ...(includeProjects ? { includeProjects: true } : {}),
    },
  })
export const listInterviews = () => request('/interviews')
export const getInterviewProgress = () => request('/interviews/progress')
export const getInterview = (sessionId) => request(`/interviews/${encodeURIComponent(sessionId)}`)
export const actInInterview = (sessionId, { seen, action, text }) =>
  request(`/interviews/${encodeURIComponent(sessionId)}/turns`, {
    method: 'POST',
    body: { seen, action, ...(text ? { text } : {}) },
    timeoutMs: TURN_TIMEOUT_MS,
  })
export const strengthenAnswer = (sessionId, n) =>
  request(`/interviews/${encodeURIComponent(sessionId)}/turns/${encodeURIComponent(n)}/stronger`, {
    method: 'POST',
    timeoutMs: TURN_TIMEOUT_MS,
  })

// Item P3: three questions for an empty conversation, from the caller's own profile and latest recommendations.
export const getStarters = () => request('/conversations/starters')

// The assistant's memory (v2 plan 6.9; Decision 93): always the caller's own items. An item in the student's words is kept only by
// their press of Remember, a suggestion only by their press of Keep; switching memory off deletes everything.
export const getMemory = () => request('/memory')
export const rememberNote = (content, kind, rulings = {}) =>
  request('/memory', {
    method: 'POST',
    body: {
      content,
      ...(kind ? { kind } : {}),
      ...(rulings.rulesOut?.length ? { rulesOut: rulings.rulesOut } : {}),
      ...(rulings.rulesIn?.length ? { rulesIn: rulings.rulesIn } : {}),
    },
  })
export const editNote = (id, content) => request(`/memory/${encodeURIComponent(id)}`, { method: 'PUT', body: { content } })
// The memory screen's "No longer current": one of the student's own kept items stays listed and is never used again.
export const retireNote = (id) => request(`/memory/${encodeURIComponent(id)}/retire`, { method: 'POST' })
export const keepNote = (id) => request(`/memory/${encodeURIComponent(id)}/keep`, { method: 'POST' })
export const deleteNote = (id) => request(`/memory/${encodeURIComponent(id)}`, { method: 'DELETE' })
export const clearNotes = () => request('/memory', { method: 'DELETE' })
export const setMemorySwitch = (enabled) => request('/memory/switch', { method: 'PUT', body: { enabled } })
// Item J2: the empty assistant's one suggestion, {step: {kind, target, label, career_id?}} or {step: null}.
// Decision 102(c), R-3: the student's picture, "The work I want" on the Profile screen; each entry changeable or removable.
export const getPicture = () => request('/picture')
export const changePictureEntry = (id, direction, strength) =>
  request(`/picture/${encodeURIComponent(id)}`, { method: 'PUT', body: { direction, strength } })
export const removePictureEntry = (id) => request(`/picture/${encodeURIComponent(id)}`, { method: 'DELETE' })
// Sprint 8E.3: adds a kind of work from the platform's list (never typed), wanted ('for') or to avoid ('against'), as the student's own entry
export const addPictureEntry = (kind, direction) => request('/picture', { method: 'POST', body: { kind, direction } })

export const getNextStep = () => request('/assistant/next-step')
// Decision 53, D5: the caller's own request, NONE, WAITING or ANSWERING. Polled only while a question is
// in flight (a review runs inside the same one-at-a-time guard, so the status describes it too: Decision 58, R2).
// A poll asks again by itself, so it is not one of the reads that try twice.
export const getAnswerStatus = () => request('/conversations/answer-status', { read: false })
export const getCredits = () => request('/knowledge-base/credits')

// The active careers coaching and interview practice choose from: identifiers and titles only (Decision 58, R6).
export const listCareers = () => request('/careers')
// CV coaching (v2 plan 6.11; Decision 98). The CV travels as the raw request body: no multipart, no file name, nothing but the bytes
// (Decision 58, R1, R5). The server reads it in memory, keeps only its text, starts the run as a background job and answers at once
// with {coachingRunId}; the run is then read again until its status is no longer RUNNING. Another student's run is a 404.
export const startCoaching = (file, { careerId = null, jobDescriptionId = null } = {}) => {
  const query = new URLSearchParams()
  if (careerId) {
    query.set('careerId', careerId)
  }
  if (jobDescriptionId) {
    query.set('jobDescriptionId', jobDescriptionId)
  }
  const suffix = query.toString() ? `?${query}` : ''
  return request(`/cv-coaching${suffix}`, { method: 'POST', file, timeoutMs: UPLOAD_TIMEOUT_MS })
}
export const listCoachingRuns = () => request('/cv-coaching')
export const getCoachingRun = (coachingRunId) => request(`/cv-coaching/${encodeURIComponent(coachingRunId)}`)
// The job descriptions the student keeps: pasted ({title?, text}) or uploaded (a PDF, Word or text file as the raw body), listed,
// opened and deleted. Always the caller's own.
export const keepJobDescription = (title, text) => request('/job-descriptions', { method: 'POST', body: { title, text } })
export const uploadJobDescription = (file, title) =>
  request(`/job-descriptions/upload${title ? `?title=${encodeURIComponent(title)}` : ''}`, {
    method: 'POST',
    file,
    timeoutMs: UPLOAD_TIMEOUT_MS,
  })
export const listJobDescriptions = () => request('/job-descriptions')
export const deleteJobDescription = (id) => request(`/job-descriptions/${encodeURIComponent(id)}`, { method: 'DELETE' })

// FR-04 (UC-04). Opening the Recommendations screen is the request: the server ranks the caller's stored profile and
// stores the result (recommender-sprint-specification.md, Part 4). It takes no body, so nothing the client sends can
// add a score or a route preference to it. The wait is longer than the default because the first request after the
// recommender has restarted also has it encode the careers again.
export const RECOMMEND_TIMEOUT_MS = 60_000
export const recommend = () => request('/recommendations', { method: 'POST', read: true, timeoutMs: RECOMMEND_TIMEOUT_MS })
// Decision 94 option 5: "Interested" or "Not for me" on one career, or null to clear it. The click is the keep: a decision item in the
// student's own memory, which the next list reads. 409 with the server's words when memory is off.
export const markCareer = (careerId, mark) =>
  request(`/recommendations/${encodeURIComponent(careerId)}/mark`, { method: 'PUT', body: { mark } })
// Decision 148: one active career as its detail view shows it (the record, the student's route notes and mark, and whether they can mark
// it), for a career's own address opened directly and a direction's nearest careers. A read: nothing is ranked or stored. 404 when it is not active.
export const readCareer = (careerId) => request(`/recommendations/careers/${encodeURIComponent(careerId)}`)
// Decision 94 option 6: "Why this might suit you" and "What it would take" for one career, written by the model from what the student
// confirmed, on a tap. Kept by the server for the data it was written from, so a second tap is quick.
export const explainCareer = (careerId) =>
  request(`/recommendations/${encodeURIComponent(careerId)}/explanation`, { method: 'POST', timeoutMs: ANSWER_TIMEOUT_MS })
// Decision 142: "Directions beyond the catalogue", written by the model from everything the student confirmed and their list, kept by the
// server for the data they were written from. 409 when nothing is known about the student yet.
export const recommendDirections = () =>
  request('/recommendations/directions', { method: 'POST', timeoutMs: ANSWER_TIMEOUT_MS })
// Decision 149: the directions kept for the caller, for the career picker's "Your directions": a read, nothing written, no model called;
// an empty list when none were written yet.
export const readDirections = () => request('/recommendations/directions')
// Decision 150: a mark on a direction beyond the catalogue, by its title: 'interested', 'not-for-me', or null to clear. Kept in the student's
// own memory; a 'not-for-me' direction is never shown or written for them again. 204; 409 with the reason (memory off, not their direction).
export const markDirection = (title, mark) => request('/recommendations/directions/marks', { method: 'PUT', body: { title, mark } })
// Decision 149: the profile of a career outside the catalogue, by its title (one of "Your directions", or "Something else" typed by the
// student): read from the shared cache, or written once by the model. {id, target: 'direction:12', title, ..., notice}. 422 with the one
// sentence to show when the title is not a career, is in the catalogue, or no profile could be written.
export const directionProfile = (title) =>
  request('/directions/profiles', { method: 'POST', body: { title }, timeoutMs: ANSWER_TIMEOUT_MS })
// The careers closest to the note the student kept about what they enjoy (Decision 73): the same view, or 409 if they kept none.
export const recommendCloseToNote = () =>
  request('/recommendations/aspiration', { method: 'POST', read: true, timeoutMs: RECOMMEND_TIMEOUT_MS })

// The interest check (Decision 102, R-5; Sprint 6C): the platform's own adaptive check. A result is the caller's own: when it was
// taken, the kinds of interest it leaned towards ({check: 'adaptive', leaning}), or for a result saved from the Mini-IP before Sprint
// 6C its six scores too ({check: 'mini-ip', outOf, scores}); null when the student has none. The server keeps no answer.
export const getInterestResult = () => request('/interests')
// The next question after the answers so far: `asked` is [{id, answer?, choice?, question?, choices?, ownWords?, read?}] (an
// activity's answer is 'enjoy', 'unsure' or 'avoid'; the opener's and a scenario's choice is its position from 0, or answer 'unsure';
// a scenario is sent back with its words and its tagged choices; `read` is what the server read the student's own words as). The
// reply is {next: 'question', question: {id, type, number, of, text, choices, kinds}, read}, {next: 'sayback', lines, leaning, read},
// or {next: 'distress', message}. The server stores nothing. A scenario or own words is a model call, so the answer's wait.
export const nextInterestQuestion = ({ asked = [], finish = false }) =>
  request('/interests/next', { method: 'POST', body: { asked, finish }, timeoutMs: ANSWER_TIMEOUT_MS })
// Finish: every question answered and the lines kept ([{kind, direction, edited: false}] or [{text, edited: true}]). `{saved: false}`
// means the answers gave nothing to keep, and nothing was saved.
export const saveInterestResult = ({ asked, lines }) => request('/interests', { method: 'PUT', body: { asked, lines } })
// The facets a student keeps (Decision 95(c)): listed, added from a card in a conversation, and deleted one at a time.
export const getInterestFacets = () => request('/interests/facets')
export const keepInterestFacets = (facets) => request('/interests/facets', { method: 'POST', body: { facets } })
export const deleteInterestFacet = (id) => request(`/interests/facets/${encodeURIComponent(id)}`, { method: 'DELETE' })
export const deleteInterestResult = () => request('/interests', { method: 'DELETE' })
// "Careers linked to your interests" (Decision 83(b)): 409 when the student has not taken the check. Nothing is stored.
export const recommendLinkedToInterests = () =>
  request('/recommendations/interests', { method: 'POST', read: true, timeoutMs: RECOMMEND_TIMEOUT_MS })
// A check opened from a conversation tells it how it ended, so the flow goes on (Decision 83(d)): `done` or `declined`.
export const continueAfterInterestCheck = (conversationId, outcome) =>
  request(`/conversations/${encodeURIComponent(conversationId)}/interest-check`, { method: 'POST', body: { outcome } })

// FR-07 and FR-08 (UC-07, UC-08), for the administrator (Decision 54; specification AS4): what is loaded and what the
// repository copy holds, and one operation that loads the copy. There is no call to edit a record or a document, to
// upload a file or to choose a version: data changes only by importing the version-controlled files. An import embeds
// the whole knowledge base, which takes minutes on the server, so it has its own wait.
export const IMPORT_TIMEOUT_MS = 200_000
export const getDatasets = () => request('/admin/datasets')
export const importDatasets = () => request('/admin/datasets/import', { method: 'POST', timeoutMs: IMPORT_TIMEOUT_MS })

// FR-09 (UC-09) and FR-10 (UC-10), for the administrator (Decision 55). An address travels in a request body and
// a student is then named by id, never by an address in the path: the proxy's access log records URLs.
// Decision 154: there is no call that creates an account for someone; a student makes their own and agrees to the consent statement themselves.
// The list pages, searches by address and narrows by state: { q, state: 'all' | 'active' | 'waiting' | 'deactivated', page, size }.
const query = (params) => {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params ?? {})) {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, String(value))
    }
  }
  const text = search.toString()
  return text ? `?${text}` : ''
}
export const listAccounts = (params) => request(`/admin/accounts${query(params)}`)
// `reason` is one of the fixed four: ABUSE, REQUEST, TEST or OTHER; it is kept in the administrator's record.
export const deactivateAccount = (id, reason) =>
  request(`/admin/accounts/${encodeURIComponent(id)}/deactivate`, { method: 'POST', body: { reason } })
export const reactivateAccount = (id) =>
  request(`/admin/accounts/${encodeURIComponent(id)}/reactivate`, { method: 'POST' })
export const lookUpPerson = (email) => request('/admin/personal-data/lookup', { method: 'POST', body: { email } })
export const deleteStudent = (id) => request(`/admin/students/${encodeURIComponent(id)}`, { method: 'DELETE' })
export const purgeStudents = (expectedCount) =>
  request('/admin/students/purge', { method: 'POST', body: { expectedCount } })

// Decision 154, the administrator's console: the numbers for today and the sign-up switch, the record of what administrators did, what
// students needed that the platform lacked, and each account's token use. All of it is counts; none of it carries anything a student wrote.
export const getOverview = () => request('/admin/overview')
export const setSignUp = (open) => request('/admin/settings/sign-up', { method: 'PUT', body: { open } })
export const listAdminActions = (params) => request(`/admin/actions${query(params)}`)
export const getGaps = (days) => request(`/admin/gaps${query({ days })}`)
// { days, use, filter: 'all' | 'used' | 'half' | 'new' | 'deactivated', q, sort: 'today' | 'range' | 'calls' | 'email' | 'created', dir: 'asc' | 'desc', page }
export const getUsage = (params) => request(`/admin/usage${query(params)}`)

// FR-13: the student's record and the CVs built from it. Every entry is saved only by the student's own press.
export const getRecord = () => request('/record')
// Sprint 8E.4: the stories the student kept and where each stands: { toFile: [...], all: [...] }, each { id, text, state, changedAt, origin }
export const getStories = () => request('/stories')
export const setStoryState = (id, state) => request(`/stories/${encodeURIComponent(id)}/state`, { method: 'PUT', body: { state } })
export const setAllStoriesState = (state) => request('/stories/state', { method: 'PUT', body: { from: 'to-file', state } })
export const deleteStory = (id) => request(`/stories/${encodeURIComponent(id)}`, { method: 'DELETE' })
// source: 'form' | 'conversation' | 'cv' | 'story'
export const saveRecordEntry = (entry, source = 'form') =>
  request('/record/entries', { method: 'POST', body: { ...entry, source } })
export const updateRecordEntry = (id, entry) =>
  request(`/record/entries/${encodeURIComponent(id)}`, { method: 'PUT', body: entry })
export const setProjectStatus = (id, status) =>
  request(`/record/entries/${encodeURIComponent(id)}/status`, { method: 'PUT', body: { status } })
export const deleteRecordEntry = (id) => request(`/record/entries/${encodeURIComponent(id)}`, { method: 'DELETE' })
// A CV divided into proposed entries; nothing is stored (FR-13 rule 5). The model reads it, so it may take a while.
export const splitCv = (file) => request('/record/split', { method: 'POST', file, timeoutMs: ANSWER_TIMEOUT_MS })
// "Add to my CV" on project `project` (its index) of a coaching run (FR-13 rule 7).
export const addCoachingProject = (coachingRunId, project) =>
  request('/record/from-coaching', { method: 'POST', body: { coachingRunId, project } })
export const listCvVersions = () => request('/cv-versions')
export const createCvVersion = (spec) => request('/cv-versions', { method: 'POST', body: spec })
// Sprint 8E.7: the words of the CV's job description that the Check lists: { jobTitle, words: [...] }. A list, never a score.
export const getAdvertWords = (id) => request(`/cv-versions/${encodeURIComponent(id)}/advert-words`)
export const getCvVersion = (id) => request(`/cv-versions/${encodeURIComponent(id)}`)
export const updateCvVersion = (id, spec) => request(`/cv-versions/${encodeURIComponent(id)}`, { method: 'PUT', body: spec })
export const deleteCvVersion = (id) => request(`/cv-versions/${encodeURIComponent(id)}`, { method: 'DELETE' })
// entryId null rewords the profile statement; `line` is the line's index in the entry.
export const rewriteCvLine = (id, entryId, line) =>
  request(`/cv-versions/${encodeURIComponent(id)}/rewrite`, { method: 'POST', body: { entryId, line }, timeoutMs: ANSWER_TIMEOUT_MS })
export const coachCvVersion = (id, careerId = null, jobDescriptionId = null) => {
  const query = new URLSearchParams()
  if (careerId) {
    query.set('careerId', careerId)
  }
  if (jobDescriptionId) {
    query.set('jobDescriptionId', jobDescriptionId)
  }
  const text = query.toString()
  return request(`/cv-versions/${encodeURIComponent(id)}/coach${text ? `?${text}` : ''}`, { method: 'POST' })
}

// The file (FR-13 rule 11): the name, contact details and referees go in this one request and nowhere else. Returns a Blob.
export async function downloadCv(id, format, details) {
  const session = loadSession()
  if (session === null) {
    sessionEnded()
    throw new ApiError('http', 401, null)
  }
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), DEFAULT_TIMEOUT_MS)
  let response
  try {
    response = await fetch(`/api/cv-versions/${encodeURIComponent(id)}/file?format=${format === 'docx' ? 'docx' : 'pdf'}`, {
      method: 'POST',
      headers: {
        Accept: 'application/pdf, application/vnd.openxmlformats-officedocument.wordprocessingml.document, application/problem+json',
        Authorization: `Bearer ${session.accessToken}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(details),
      signal: controller.signal,
    })
  } catch (error) {
    throw new ApiError(error?.name === 'AbortError' ? 'timeout' : 'network')
  } finally {
    clearTimeout(timer)
  }
  if (!response.ok) {
    if (response.status === 401) {
      sessionEnded()
    }
    const text = await response.text()
    throw problem(response.status, text ? safeJson(text) : null)
  }
  return response.blob()
}
