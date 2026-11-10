import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import * as api from '../api.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { platformAnswered, platformFailed } from '../platformStatus.js'
import { reply, stubApi } from '../test/helpers.js'
import { ErrorBoundary, PAGE_FAILED, SCREEN_FAILED } from './ErrorBoundary.jsx'
import { PLATFORM_DOWN, PlatformBanner } from './PlatformBanner.jsx'
import { EmptyAction, EmptyState, LoadFailed, Loading, SLOW, SLOW_AFTER_MS, SkeletonRows } from './states.jsx'

// The system states (T-15, T-26, T-32; design-system.md §20): a skeleton and its words, a failed load with "Try again", an empty place with
// its button, one banner when nothing answers, and a screen that fails to draw leaving the shell working.

describe('a place that is loading (T-15)', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it('says what it loads to assistive technology, politely, and keeps the skeleton out of its way', () => {
    render(
      <Loading what="Loading your profile…">
        <SkeletonRows rows={2} />
      </Loading>,
    )
    const status = screen.getByRole('status')
    expect(status).toHaveAttribute('aria-busy', 'true')
    expect(screen.getByText('Loading your profile…')).toHaveClass('sr-only')
    expect(status.querySelectorAll('[aria-hidden="true"]').length).toBeGreaterThan(0)
  })

  it('shows its words, with a sentence that the wait is long, only when the wait is', () => {
    render(<Loading what="Loading your profile…" />)
    expect(screen.queryByText(SLOW, { exact: false })).not.toBeInTheDocument()
    act(() => {
      vi.advanceTimersByTime(SLOW_AFTER_MS)
    })
    const words = screen.getByText(`Loading your profile… ${SLOW}`)
    expect(words).not.toHaveClass('sr-only')
  })
})

describe('a failed load (T-32) and an empty place (T-15)', () => {
  it('gives the reason and its own "Try again", which reads again', async () => {
    const retry = vi.fn()
    render(<LoadFailed onRetry={retry}>The platform could not be reached.</LoadFailed>)
    expect(screen.getByRole('alert')).toHaveTextContent('The platform could not be reached.')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(retry).toHaveBeenCalledTimes(1)
  })

  it('does not repeat in red what the shell has said once: while nothing answers it says only that it has not loaded', () => {
    platformFailed()
    platformFailed()
    render(
      <LoadFailed what="Your past coaching" onRetry={() => {}}>
        The platform could not be reached.
      </LoadFailed>,
    )
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByText('Your past coaching has not loaded.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })

  it('ends an empty place in the link it names', () => {
    render(
      <MemoryRouter>
        <EmptyState action={<EmptyAction to="/cv">Coach a CV</EmptyAction>}>No past coaching yet.</EmptyState>
      </MemoryRouter>,
    )
    expect(screen.getByText('No past coaching yet.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Coach a CV' })).toHaveAttribute('href', '/cv')
  })
})

describe('whether the platform is answering (T-32)', () => {
  it('speaks once two calls have failed with no answer between them, and stops at the first answer', () => {
    render(<PlatformBanner />)
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    act(() => platformFailed())
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    act(() => platformFailed())
    expect(screen.getByRole('status')).toHaveTextContent(PLATFORM_DOWN)
    act(() => platformAnswered())
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  describe('as the api module reports it', () => {
    function stubStatuses(...statuses) {
      const queue = [...statuses]
      vi.stubGlobal(
        'fetch',
        vi.fn(() => {
          const next = queue.length > 1 ? queue.shift() : queue[0]
          return next === 'lost' ? Promise.reject(new TypeError('lost')) : Promise.resolve(new Response(next === 200 ? '{}' : null, { status: next }))
        }),
      )
    }
    const calls = async (count) => {
      for (let i = 0; i < count; i += 1) {
        await api.getConsent().catch(() => {})
      }
    }

    beforeEach(() => {
      saveSession({ accessToken: 't', expiresAt: new Date(Date.now() + 3_600_000).toISOString(), role: 'STUDENT' }, false)
      // the read's second try waits 1.5 s; the test does not
      vi.spyOn(globalThis, 'setTimeout').mockImplementation((fn) => {
        fn()
        return 0
      })
    })

    it('counts a lost connection and the edge\'s own failures as nothing answering', async () => {
      stubStatuses('lost')
      await calls(1)
      render(<PlatformBanner />)
      expect(screen.queryByRole('status')).not.toBeInTheDocument()
      await act(() => calls(1))
      expect(screen.getByRole('status')).toBeInTheDocument()
    })

    it("counts the platform's own refusals as it being there, and one answer clears the banner", async () => {
      stubStatuses(530)
      await calls(2)
      render(<PlatformBanner />)
      expect(screen.getByRole('status')).toBeInTheDocument()
      stubStatuses(409)
      await act(() => calls(1))
      expect(screen.queryByRole('status')).not.toBeInTheDocument()
      stubStatuses(500)
      await act(() => calls(3))
      expect(screen.queryByRole('status')).not.toBeInTheDocument()
    })
  })
})

describe('a screen that fails to draw (T-26)', () => {
  function Broken() {
    throw new Error('a render error, with a name the student must never see')
  }

  beforeEach(() => vi.spyOn(console, 'error').mockImplementation(() => {}))

  it('says what happened to the screen, never why, and tries it again when asked', async () => {
    let broken = true
    function Sometimes() {
      if (broken) {
        return <Broken />
      }
      return <p>The screen, drawn.</p>
    }
    render(
      <ErrorBoundary scope="screen">
        <Sometimes />
      </ErrorBoundary>,
    )
    const heading = screen.getByRole('heading', { level: 1, name: SCREEN_FAILED })
    expect(heading).toHaveFocus()
    expect(screen.queryByText(/render error/)).not.toBeInTheDocument()
    broken = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(screen.getByText('The screen, drawn.')).toBeInTheDocument()
  })

  it('lets the next address try again by itself, so a failed screen is left behind', () => {
    const tree = (path) => (
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="*" element={<ErrorBoundary scope="screen" resetKey={path}>{path === '/a' ? <Broken /> : <p>Another screen.</p>}</ErrorBoundary>} />
        </Routes>
      </MemoryRouter>
    )
    const { rerender } = render(tree('/a'))
    expect(screen.getByRole('heading', { name: SCREEN_FAILED })).toBeInTheDocument()
    rerender(
      <MemoryRouter initialEntries={['/a']}>
        <Routes>
          <Route path="*" element={<ErrorBoundary scope="screen" resetKey="/b"><p>Another screen.</p></ErrorBoundary>} />
        </Routes>
      </MemoryRouter>,
    )
    expect(screen.getByText('Another screen.')).toBeInTheDocument()
  })

  it('offers the whole page a way to start again from the assistant', () => {
    render(
      <ErrorBoundary scope="page">
        <Broken />
      </ErrorBoundary>,
    )
    expect(screen.getByRole('heading', { level: 1, name: PAGE_FAILED })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Start again' })).toHaveAttribute('href', '/assistant')
  })
})

describe('in the student shell', () => {
  let stub
  afterEach(() => {
    expect(stub.unexpected).toEqual([])
  })

  function open(path, routes) {
    saveSession({ accessToken: 't', expiresAt: new Date(Date.now() + 3_600_000).toISOString(), role: 'STUDENT' }, false)
    stub = stubApi(routes)
    return render(
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>,
    )
  }

  it('shows one banner when two calls fail for want of an answer (503, which a read does not retry), and the lists say only that they have not loaded', async () => {
    // everything fails, the shell's own consent check too: a call the platform did answer between two that it did not would end the banner
    open('/cv', {
      'GET /api/account/consent': reply(503),
      'GET /api/account/me': reply(503),
      'GET /api/careers': reply(503),
      'GET /api/job-descriptions': reply(503),
      'GET /api/cv-coaching': reply(503),
    })
    expect(await screen.findByText(PLATFORM_DOWN)).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Try again' }).length).toBeGreaterThanOrEqual(1)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
