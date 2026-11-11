import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { MemoryRouter, Link, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from './App.jsx'
import { AUTOSAVE_MS } from './drafts.js'
import { ASPIRATION_AUTOSAVE } from './aspiration.js'
import { notifyAttention, pollAfter, resetAttention, useAttention } from './attention.js'
import { returnPath, saveSession } from './auth/session.js'
import { HISTORY_BUTTON, keyboardStops, moveInOrder } from './chat/keyboardOrder.js'
import { Disclosure } from './components/Disclosure.jsx'
import { focusables } from './components/modal.js'
import { Sheet } from './components/Sheet.jsx'
import { claimDrafts, clearAllDrafts, clearDraft, readDraft, useDraft, writeDraft } from './drafts.js'
import { openModalEntry, recalledOpen, rememberOpen } from './historyState.js'
import { useScrollRestoration } from './scroll.js'
import { reply, stubApi } from './test/helpers.js'

// Sprint 8C.4, layer 7 (behaviour): work that is not lost (T-21), Back and scroll (T-22), work done while the student is elsewhere (T-23)
// and the keyboard (T-24); design-system.md §21.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

function signedIn() {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
}

let api

function open(path, routes = {}) {
  signedIn()
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  resetAttention()
  if (api) {
    expect(api.unexpected).toEqual([])
    api = undefined
  }
})

describe('drafts kept on the device (T-21)', () => {
  it('keeps what was typed until it is cleared, and a blank draft leaves nothing behind', () => {
    writeDraft('chat.3', 'half a question')
    expect(readDraft('chat.3')).toBe('half a question')
    clearDraft('chat.3')
    expect(readDraft('chat.3')).toBeNull()
  })

  it('goes with the student: signing out, or another student signing in, clears every draft', () => {
    claimDrafts('Wanjiru@Strathmore.edu')
    writeDraft('profile', { programme: 'BBIT' })
    claimDrafts('wanjiru@strathmore.edu ')
    expect(readDraft('profile')).toEqual({ programme: 'BBIT' })
    claimDrafts('someone.else@strathmore.edu')
    expect(readDraft('profile')).toBeNull()
    writeDraft('chat.new', 'x')
    clearAllDrafts()
    expect(readDraft('chat.new')).toBeNull()
  })

  function Box({ keyName, seed = null, carry = null }) {
    const [text, setText] = useDraft(keyName, { seed, carry })
    return <input aria-label="box" value={text} onChange={(event) => setText(event.target.value)} />
  }

  it('puts a draft back when the screen is opened again, one for each key', async () => {
    const first = render(<Box keyName="chat.1" />)
    await userEvent.type(screen.getByLabelText('box'), 'hello')
    first.unmount()
    render(<Box keyName="chat.1" />)
    expect(screen.getByLabelText('box')).toHaveValue('hello')
    render(<Box keyName="chat.2" />)
    expect(screen.getAllByLabelText('box')[1]).toHaveValue('')
  })

  it('does not keep what arrived with the screen until the student changes it ("Ask in chat")', async () => {
    const first = render(<Box keyName="chat.new" seed="What jobs suit a statistician?" />)
    expect(screen.getByLabelText('box')).toHaveValue('What jobs suit a statistician?')
    expect(readDraft('chat.new')).toBeNull()
    await userEvent.type(screen.getByLabelText('box'), '!')
    expect(readDraft('chat.new')).toBe('What jobs suit a statistician?!')
    first.unmount()
  })

  it('moves what is being typed to the conversation a question has just made, when asked to', async () => {
    function Swap() {
      const [key, setKey] = useState('chat.new')
      return (
        <>
          <button onClick={() => setKey('chat.7')}>move</button>
          <Box keyName={key} carry={(from, to) => from === 'chat.new' && to === 'chat.7'} />
        </>
      )
    }
    render(<Swap />)
    await userEvent.type(screen.getByLabelText('box'), 'And a follow-up')
    await userEvent.click(screen.getByRole('button', { name: 'move' }))
    expect(screen.getByLabelText('box')).toHaveValue('And a follow-up')
    await waitFor(() => expect(readDraft('chat.7')).toBe('And a follow-up'))
    expect(readDraft('chat.new')).toBeNull()
  })

  it('brings the chat box back for the conversation it was typed in', async () => {
    const routes = {}
    const first = open('/assistant', routes)
    await userEvent.type(await screen.findByLabelText('Your question'), 'What goes in a CV?')
    first.unmount()
    render(
      <MemoryRouter initialEntries={['/assistant']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByLabelText('Your question')).toHaveValue('What goes in a CV?')
  })
})

describe('the address a student returns to after signing in again (T-21, IX-10)', () => {
  it('is the one they were on, for their own area only', () => {
    expect(returnPath('STUDENT', '/cv/record?x=1#top')).toBe('/cv/record?x=1#top')
    expect(returnPath('STUDENT', '/admin/accounts')).toBe('/assistant')
    expect(returnPath('ADMINISTRATOR', '/admin/accounts')).toBe('/admin/accounts')
    expect(returnPath('ADMINISTRATOR', '/profile')).toBe('/admin')
    expect(returnPath('STUDENT', '/sign-in')).toBe('/assistant')
    expect(returnPath('STUDENT', '//evil.example/x')).toBe('/assistant')
    expect(returnPath('STUDENT', 'https://evil.example')).toBe('/assistant')
    expect(returnPath('STUDENT', null)).toBe('/assistant')
    expect(returnPath('STUDENT', '/_preview/turn')).toBe('/assistant')
  })

  it('takes a student who was turned away from /you/record back there after they sign in', async () => {
    const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
    api = stubApi({
      'POST /api/auth/login': reply(200, { accessToken: 't', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' }),
      'GET /api/record': reply(200, { entries: [], stories: [] }),
      'GET /api/cv-versions': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
    })
    render(
      <MemoryRouter initialEntries={['/you/record']}>
        <App />
      </MemoryRouter>,
    )
    await userEvent.type(await screen.findByLabelText('Email'), 'a.student@strathmore.edu')
    await userEvent.type(screen.getByLabelText('Password'), 'correct horse')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'My record' })).toBeInTheDocument()
  })
})

describe('open parts kept in history state (T-22)', () => {
  it('opens a part again that was left open, and keeps one that was closed shut', async () => {
    rememberOpen('d:Requirements', true)
    expect(recalledOpen('d:Requirements')).toBe(true)
    const first = render(<Disclosure title="Requirements">words</Disclosure>)
    expect(first.container.querySelector('details')).toHaveAttribute('open')
    first.unmount()
    rememberOpen('d:Requirements', false)
    const second = render(<Disclosure title="Requirements" open>words</Disclosure>)
    expect(second.container.querySelector('details')).not.toHaveAttribute('open')
  })

  it('remembers what the student opens, on the history entry, keeping what the router put there', async () => {
    window.history.replaceState({ usr: { draft: 'x' }, key: 'k', idx: 3 }, '')
    render(<Disclosure title="Parts">words</Disclosure>)
    await userEvent.click(screen.getByText('Parts'))
    expect(recalledOpen('d:Parts')).toBe(true)
    expect(window.history.state).toMatchObject({ key: 'k', idx: 3, usr: { draft: 'x' } })
    window.history.replaceState(null, '')
  })
})

describe('Back closes a drawer or a sheet first (T-22)', () => {
  it('closes the sheet on Back and takes its own entry off again when it is closed on the page', async () => {
    const closed = vi.fn()
    function Over() {
      const [shown, setShown] = useState(false)
      return (
        <>
          <button onClick={() => setShown(true)}>open</button>
          {shown && (
            <Sheet
              title="Details"
              onClose={() => {
                closed()
                setShown(false)
              }}
            >
              inside
            </Sheet>
          )}
        </>
      )
    }
    const before = window.history.length
    render(<Over />)
    await userEvent.click(screen.getByRole('button', { name: 'open' }))
    expect(await screen.findByRole('dialog', { name: 'Details' })).toBeInTheDocument()
    expect(window.history.length).toBe(before + 1)

    // Back: the sheet goes, the screen stays
    act(() => window.history.back())
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(closed).toHaveBeenCalledTimes(1)

    // closed on the page (the Close button): its history entry comes off, so Back is not spent on it
    await userEvent.click(screen.getByRole('button', { name: 'open' }))
    await screen.findByRole('dialog', { name: 'Details' })
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    await waitFor(() => expect(window.history.state?.__modal ?? null).toBeNull())
  })

  it('closes only the sheet that is over another one', () => {
    const order = []
    const releaseDrawer = openModalEntry(() => order.push('drawer'))
    const releaseSheet = openModalEntry(() => order.push('sheet'))
    act(() => window.history.back())
    return waitFor(() => expect(order).toEqual(['sheet'])).then(() => {
      releaseSheet()
      releaseDrawer()
    })
  })
})

describe('scroll follows the history (T-22)', () => {
  function Screens({ enabled = true }) {
    useScrollRestoration(enabled)
    const { pathname } = useLocation()
    return (
      <>
        <p>on {pathname}</p>
        <Link to="/next">next</Link>
      </>
    )
  }

  const harness = (enabled) =>
    render(
      <MemoryRouter initialEntries={['/first']}>
        <Routes>
          <Route path="*" element={<Screens enabled={enabled} />} />
        </Routes>
      </MemoryRouter>,
    )

  beforeEach(() => {
    window.scrollTo.mockClear()
  })

  it('opens a new screen at its top', async () => {
    harness(true)
    window.scrollTo.mockClear()
    await userEvent.click(screen.getByRole('link', { name: 'next' }))
    expect(window.scrollTo).toHaveBeenCalledWith(0, 0)
  })

  it('leaves a screen that places its own view alone (the assistant)', async () => {
    harness(false)
    window.scrollTo.mockClear()
    await userEvent.click(screen.getByRole('link', { name: 'next' }))
    expect(window.scrollTo).not.toHaveBeenCalled()
  })
})

describe('background work (T-23)', () => {
  it("marks a hidden tab's title until the student is back, and only a hidden tab", () => {
    function Count() {
      return <p data-testid="count">{useAttention()}</p>
    }
    render(<Count />)
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(false)
    act(() => notifyAttention())
    expect(screen.getByTestId('count')).toHaveTextContent('0')
    hidden.mockReturnValue(true)
    act(() => notifyAttention())
    expect(screen.getByTestId('count')).toHaveTextContent('1')
    hidden.mockReturnValue(false)
    act(() => document.dispatchEvent(new Event('visibilitychange')))
    expect(screen.getByTestId('count')).toHaveTextContent('0')
  })

  it('reads a waiting thing again after the wait, but not while the tab is hidden, and at once when it is shown', () => {
    vi.useFakeTimers()
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true)
    const read = vi.fn()
    pollAfter(2500, read)
    vi.advanceTimersByTime(10000)
    expect(read).not.toHaveBeenCalled()
    hidden.mockReturnValue(false)
    document.dispatchEvent(new Event('visibilitychange'))
    expect(read).toHaveBeenCalledTimes(1)
    const stop = pollAfter(2500, read)
    stop()
    vi.advanceTimersByTime(5000)
    expect(read).toHaveBeenCalledTimes(1)
    vi.useRealTimers()
  })

  it('says "Your coaching is ready." on whichever screen the student is on when a run they started finishes, with a link to it', async () => {
    window.sessionStorage.setItem('careerguidance.draft.watching', JSON.stringify([{ kind: 'coaching', id: '12' }]))
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      open('/you', {
        'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }),
        'GET /api/cv-coaching': reply(200, [{ coachingRunId: 12, createdAt: '2026-11-05T09:00:00Z', status: 'DONE', career: null, jobTitle: 'Analyst' }]),
      })
      await screen.findByRole('heading', { level: 1, name: 'You' })
      await act(() => vi.advanceTimersByTimeAsync(6500))
      const notice = await screen.findByText('Your coaching is ready.')
      expect(within(notice.parentElement).getByRole('link', { name: 'View' })).toHaveAttribute('href', '/cv/12')
      // told once: what was watched is no longer
      expect(window.sessionStorage.getItem('careerguidance.draft.watching')).toBeNull()
    } finally {
      vi.useRealTimers()
    }
  })

  it('says each run\'s status beside it in the list of past coaching', async () => {
    open('/cv', {
      'GET /api/careers': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'GET /api/cv-coaching': reply(200, [
        { coachingRunId: 3, createdAt: '2026-11-05T09:00:00Z', status: 'DONE', career: null, jobTitle: 'Analyst' },
        { coachingRunId: 2, createdAt: '2026-11-04T09:00:00Z', status: 'FAILED', career: null, jobTitle: 'Surveyor' },
      ]),
    })
    // the past coaching is the tab's history (Sprint 8E.2): the drawer opens from the bar, a row is its title and a quiet line, its status
    await userEvent.click(await screen.findByRole('button', { name: 'Open your past coaching' }))
    const list = within(await screen.findByRole('dialog', { name: 'Past coaching' }))
    const links = await list.findAllByRole('link')
    expect(links).toHaveLength(2)
    expect(links[0]).toHaveTextContent(/Analyst\s*Ready$/)
    expect(links[1]).toHaveTextContent(/Surveyor\s*Interrupted$/)
  })
})

describe('the keyboard (T-24)', () => {
  it('has "Skip to content" as the first stop, and it moves focus to the screen without a new history entry', async () => {
    open('/you', { 'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }) })
    await screen.findByRole('heading', { level: 1, name: 'You' })
    const user = userEvent.setup()
    document.body.focus()
    await user.tab()
    const skip = screen.getByRole('link', { name: 'Skip to content' })
    expect(skip).toHaveFocus()
    const before = window.history.length
    await user.keyboard('{Enter}')
    expect(document.getElementById('main')).toHaveFocus()
    expect(window.history.length).toBe(before)
  })

  function Page({ withAnswer = true }) {
    return (
      <div>
        <button id={HISTORY_BUTTON}>history</button>
        <ul>
          <li data-turn="answer">
            <button>older copy</button>
          </li>
          {withAnswer && (
            <li data-turn="answer">
              <button>copy</button>
              <button>regenerate</button>
            </li>
          )}
        </ul>
        <div id="bar">
          <textarea aria-label="Your question" />
          <button>send</button>
        </div>
      </div>
    )
  }

  it('goes from the box to the last answer\'s actions, then to the history, and back the same way', async () => {
    const user = userEvent.setup()
    render(<Page />)
    const bar = document.getElementById('bar')
    const onKeyDown = (event) => moveInOrder(event, keyboardStops({ composer: bar }))
    document.addEventListener('keydown', onKeyDown)
    try {
      screen.getByRole('button', { name: 'send' }).focus()
      await user.tab()
      expect(screen.getByRole('button', { name: 'copy' })).toHaveFocus()
      await user.tab()
      expect(screen.getByRole('button', { name: 'regenerate' })).toHaveFocus()
      await user.tab()
      // the history is reached by the button that opens it (a drawer at every width, design-system.md §23)
      expect(screen.getByRole('button', { name: 'history' })).toHaveFocus()
      await user.tab({ shift: true })
      expect(screen.getByRole('button', { name: 'regenerate' })).toHaveFocus()
      await user.tab({ shift: true })
      await user.tab({ shift: true })
      expect(screen.getByRole('button', { name: 'send' })).toHaveFocus()
    } finally {
      document.removeEventListener('keydown', onKeyDown)
    }
  })

  it('leaves out a stop with nothing to reach', () => {
    render(<Page withAnswer={false} />)
    document.querySelectorAll('[data-turn="answer"]').forEach((turn) => turn.remove())
    const stops = keyboardStops({ composer: document.getElementById('bar') })
    expect(stops).toHaveLength(2)
  })
})

describe('the profile keeps what was typed and saves the lists as they change (T-21)', () => {
  const EMPTY = { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }

  it('puts back what was typed and not saved, and saves a list a moment after it stops changing', async () => {
    writeDraft('profile', { declaredSkills: ['SQL'], interests: [], programme: '', courses: [], personalConstraints: [], aspiration: '' })
    open('/you/about', {
      'GET /api/profile': reply(200, EMPTY),
      'PUT /api/profile': (init) => reply(200, { ...EMPTY, declaredSkills: JSON.parse(init.body).declaredSkills }),
    })
    const skills = await screen.findByRole('region', { name: 'Skills' })
    expect(within(skills).getByText('SQL')).toBeInTheDocument()
    await waitFor(() => expect(api.count('PUT /api/profile')).toBe(1), { timeout: AUTOSAVE_MS + 3000 })
    expect(api.bodyOf('PUT /api/profile').declaredSkills).toEqual(['SQL'])
    await waitFor(() => expect(screen.getByText('Saved')).toBeInTheDocument())
    // saved, so nothing is left waiting on the device
    await waitFor(() => expect(readDraft('profile')).toBeNull())
  }, 15000)

  it('saves the note about what the student enjoys by itself too, and says so beside its consent line', async () => {
    open('/you/work', {
      'GET /api/profile': reply(200, EMPTY),
      'PUT /api/profile': (init) => reply(200, { ...EMPTY, aspiration: JSON.parse(init.body).aspiration }),
    })
    await userEvent.type(await screen.findByLabelText('What you enjoy, in your own words'), 'Making sense of data')
    expect(screen.getByText(ASPIRATION_AUTOSAVE)).toBeInTheDocument()
    await waitFor(() => expect(api.count('PUT /api/profile')).toBe(1), { timeout: AUTOSAVE_MS + 3000 })
    expect(api.bodyOf('PUT /api/profile').aspiration).toBe('Making sense of data')
    await waitFor(() => expect(readDraft('profile')).toBeNull())
  }, 15000)
})


describe('a CV version, the record and an interview answer keep what was typed (T-21)', () => {
  const at = '2026-11-05T09:00:00Z'
  const EDUCATION = { id: 3, kind: 'education', title: 'BSc Statistics', organisation: 'Strathmore', start: '2022', end: '2025', lines: [], link: '', status: null }
  const version = (over = {}) => ({
    version: { id: 5, name: 'CV for Treasury trainee', jobDescriptionId: null, jobTitle: null, profile: null, entries: [3], wording: {}, createdAt: at, updatedAt: at, ...over },
    entries: [EDUCATION],
    notBuilt: [],
  })
  const routes = (over = {}) => ({
    'GET /api/cv-versions/5': reply(200, version()),
    'GET /api/record': reply(200, { entries: [EDUCATION], stories: [] }),
    'GET /api/job-descriptions': reply(200, []),
    'PUT /api/cv-versions/5': reply(200, version()),
    ...over,
  })

  it('saves a CV a moment after the student stops changing it, saying "Saved." and without reading it again over their typing', async () => {
    open('/cv/versions/5', routes())
    const name = await screen.findByRole('textbox', { name: 'Name of this CV' })
    await userEvent.type(name, ' 2')
    await waitFor(() => expect(api.count('PUT /api/cv-versions/5')).toBe(1), { timeout: AUTOSAVE_MS + 3000 })
    expect(api.bodyOf('PUT /api/cv-versions/5').name).toBe('CV for Treasury trainee 2')
    expect(await screen.findByText('Saved.')).toBeInTheDocument()
    // the typed name is still what is shown, and the version was read once
    expect(screen.getByRole('textbox', { name: 'Name of this CV' })).toHaveValue('CV for Treasury trainee 2')
    expect(api.count('GET /api/cv-versions/5')).toBe(1)
    await waitFor(() => expect(readDraft('cv.5')).toBeNull())
  }, 15000)

  it('has no Save button, and sends what has not been sent yet before the CV is coached', async () => {
    const order = []
    open('/cv/versions/5', routes({
      'GET /api/cv-versions/5': reply(200, version({ jobDescriptionId: 7, jobTitle: 'Analyst' })),
      'PUT /api/cv-versions/5': () => {
        order.push('save')
        return reply(200, version())
      },
      'POST /api/cv-versions/5/coach': () => {
        order.push('coach')
        return reply(202, { coachingRunId: 41 })
      },
      'GET /api/cv-coaching/41': reply(200, { coachingRunId: 41, createdAt: at, status: 'RUNNING', career: null, jobTitle: null, parts: {} }),
      'GET /api/careers': reply(200, []),
    }))
    const name = await screen.findByRole('textbox', { name: 'Name of this CV' })
    expect(screen.queryByRole('button', { name: /^Save/ })).not.toBeInTheDocument()
    await userEvent.type(name, ' 2')
    // not yet saved by itself: the coaching asks for it first
    await userEvent.click(screen.getByRole('button', { name: 'Coach this CV' }))
    await waitFor(() => expect(order).toEqual(['save', 'coach']))
  })

  it('puts back what was typed and not saved when the CV is opened again', async () => {
    writeDraft('cv.5', { name: 'Treasury, second try', jobId: '', profile: 'A statistician', chosen: [3], wording: {} })
    open('/cv/versions/5', routes())
    expect(await screen.findByRole('textbox', { name: 'Name of this CV' })).toHaveValue('Treasury, second try')
    await userEvent.click(screen.getByRole('button', { name: /^Profile statement/ }))
    expect(screen.getByRole('textbox', { name: /Profile statement/ })).toHaveValue('A statistician')
  })

  it('does not send a CV with no name', async () => {
    open('/cv/versions/5', routes())
    await userEvent.clear(await screen.findByRole('textbox', { name: 'Name of this CV' }))
    await act(() => new Promise((done) => setTimeout(done, AUTOSAVE_MS + 500)))
    expect(api.count('PUT /api/cv-versions/5')).toBe(0)
    expect(readDraft('cv.5')).toMatchObject({ name: '' })
  }, 15000)

  it("brings the record's form back as it was", async () => {
    const record = { 'GET /api/record': reply(200, { entries: [], stories: [] }), 'GET /api/cv-versions': reply(200, []), 'GET /api/job-descriptions': reply(200, []), 'POST /api/record/entries': reply(201, {}) }
    const first = open('/you/record', record)
    // a section opens in place and its Add opens the sheet, with that section's own labels
    await userEvent.click(await screen.findByRole('button', { name: /^Work and attachments/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Add work or an attachment' }))
    await userEvent.type(await screen.findByLabelText('Role'), 'Treasury attachment')
    expect(readDraft('record.new')).toMatchObject({ title: 'Treasury attachment' })
    first.unmount()
    render(
      <MemoryRouter initialEntries={['/you/record']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByLabelText('Role')).toHaveValue('Treasury attachment')
  })

  it('keeps an answer being written for the practice session it is for', async () => {
    const session = {
      interviewSessionId: 9,
      createdAt: at,
      status: 'READY',
      career: { careerId: 'C001', title: 'Software Engineer' },
      jobTitle: null,
      maxAnswerChars: 6000,
      field: { code: '25', name: 'ICT' },
      from: 'career',
      questions: [{ id: 'Q1', number: 1, text: 'Tell me about a team.', type: 'behavioural', formatName: 'Competency', formatSources: [], requirement: 'Teamwork', requirementQuote: '', drawOn: [] }],
      planned: 3,
      turns: [],
      sources: [],
      current: { question: 'Q1' },
    }
    const first = open('/interview/9', { 'GET /api/interviews/9': reply(200, session) })
    await userEvent.type(await screen.findByLabelText('Your answer'), 'In my second year')
    expect(readDraft('interview.9')).toBe('In my second year')
    first.unmount()
    render(
      <MemoryRouter initialEntries={['/interview/9']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByLabelText('Your answer')).toHaveValue('In my second year')
  })
})

describe('in the assistant, from the box to the last answer\'s actions and then the history (T-24)', () => {
  it('moves focus in that order and back', async () => {
    const at = '2026-11-05T09:00:00Z'
    const ask = { messageId: 1, sender: 'STUDENT', content: 'What goes in a CV?', createdAt: at, retrievedFrom: [] }
    const answer = { messageId: 2, sender: 'ASSISTANT', content: 'Start with your contact details.', createdAt: at, retrievedFrom: [] }
    open('/assistant/2', {
      'GET /api/conversations': reply(200, [{ conversationId: 2, startedAt: at, title: 'What goes in a CV?' }]),
      'GET /api/conversations/2/messages': reply(200, [ask, answer]),
    })
    const user = userEvent.setup()
    await screen.findByText('Start with your contact details.')
    const last = () => [...document.querySelectorAll('[data-turn="answer"]')].at(-1)
    screen.getByRole('button', { name: 'Send' }).focus()
    await user.tab()
    expect(document.activeElement).toBe(focusables(last())[0])
    // out the far side of the answer's controls, the next stop is the history: on this narrow screen, the button that opens it
    for (let step = 0; step < 12 && document.activeElement.id !== 'history-open'; step += 1) {
      await user.tab()
    }
    expect(document.activeElement).toHaveAttribute('id', 'history-open')
    await user.tab({ shift: true })
    expect(document.activeElement).toBe(focusables(last()).at(-1))
    for (let step = 0; step < 12 && document.activeElement !== focusables(last())[0]; step += 1) {
      await user.tab({ shift: true })
    }
    await user.tab({ shift: true })
    expect(screen.getByRole('button', { name: 'Send' })).toHaveFocus()
  })
})

describe('after a session ends on its own (T-21, IX-10)', () => {
  it('signs the student back in to the screen they were on, with what they typed still there', async () => {
    const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
    let first = true
    api = stubApi({
      'GET /api/record': () => {
        if (first) {
          first = false
          return reply(401, { status: 401, detail: 'Unauthorised' })
        }
        return reply(200, { entries: [], stories: [] })
      },
      'GET /api/cv-versions': reply(200, []),
      'GET /api/job-descriptions': reply(200, []),
      'POST /api/auth/login': reply(200, { accessToken: 't2', tokenType: 'Bearer', expiresAt: future, role: 'STUDENT' }),
    })
    signedIn()
    writeDraft('record.new', { kind: 'education', title: 'Half typed', organisation: '', start: '', end: '', lines: '', link: '', status: 'suggested' })
    render(
      <MemoryRouter initialEntries={['/you/record']}>
        <App />
      </MemoryRouter>,
    )
    expect(await screen.findByText('Your session has ended. Sign in again.')).toBeInTheDocument()
    expect(readDraft('record.new')).toMatchObject({ title: 'Half typed' })
    await userEvent.type(screen.getByLabelText('Email'), 'a.student@strathmore.edu')
    await userEvent.type(screen.getByLabelText('Password'), 'correct horse')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'My record' })).toBeInTheDocument()
    expect(await screen.findByLabelText('Qualification')).toHaveValue('Half typed')
  })
})
