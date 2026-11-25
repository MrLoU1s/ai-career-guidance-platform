import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { ErrorBoundary } from './components/ErrorBoundary.jsx'
import { loadWithRetry, lazyScreen } from './lazyScreen.jsx'

// A screen's file that cannot be fetched (found 2026-11-25 on the administrator's Content screen): asked for again, then one reload, and
// "Try again" really fetches again.

const FAST = { attempts: 3, delayMs: 0 }
const failure = () => new TypeError('Failed to fetch dynamically imported module')

afterEach(() => {
  vi.restoreAllMocks()
})

describe('loadWithRetry', () => {
  it('asks again after a dropped connection and returns the file that arrives', async () => {
    const load = vi.fn().mockRejectedValueOnce(failure()).mockRejectedValueOnce(failure()).mockResolvedValue({ ok: true })
    const reload = vi.fn()
    await expect(loadWithRetry(load, { ...FAST, reload })).resolves.toEqual({ ok: true })
    expect(load).toHaveBeenCalledTimes(3)
    expect(reload).not.toHaveBeenCalled()
  })

  it('reloads the page once when every try fails, and remembers it did', async () => {
    const load = vi.fn().mockRejectedValue(failure())
    const reload = vi.fn()
    const outcome = loadWithRetry(load, { ...FAST, reload })
    await vi.waitFor(() => expect(reload).toHaveBeenCalledTimes(1))
    expect(load).toHaveBeenCalledTimes(3)
    expect(window.sessionStorage.getItem('chunk-reload-at')).not.toBeNull()
    // the screen stays on its skeleton while the page reloads: neither an answer nor an error
    const settled = await Promise.race([outcome.then(() => 'answered', () => 'failed'), new Promise((resolve) => setTimeout(() => resolve('waiting'), 50))])
    expect(settled).toBe('waiting')
  })

  it('does not reload again within thirty seconds: it fails, so a missing file cannot loop', async () => {
    window.sessionStorage.setItem('chunk-reload-at', String(Date.now() - 5000))
    const reload = vi.fn()
    await expect(loadWithRetry(vi.fn().mockRejectedValue(failure()), { ...FAST, reload })).rejects.toThrow('Failed to fetch')
    expect(reload).not.toHaveBeenCalled()
  })

  it('reloads again for a failure long after the last one', async () => {
    window.sessionStorage.setItem('chunk-reload-at', String(Date.now() - 120_000))
    const reload = vi.fn()
    loadWithRetry(vi.fn().mockRejectedValue(failure()), { ...FAST, reload })
    await vi.waitFor(() => expect(reload).toHaveBeenCalledTimes(1))
  })
})

describe('lazyScreen', () => {
  it('draws the screen after a first try that dropped', async () => {
    const load = vi.fn().mockRejectedValueOnce(failure()).mockResolvedValue({ Hello: () => <p>Hello screen</p> })
    const Hello = lazyScreen(load, 'Hello', { ...FAST, reload: vi.fn() })
    render(<Hello />)
    expect(await screen.findByText('Hello screen')).toBeInTheDocument()
  })

  it('"Try again" fetches the file again instead of drawing the failure it kept', async () => {
    // a reload an instant ago, so the failure reaches the boundary
    window.sessionStorage.setItem('chunk-reload-at', String(Date.now()))
    vi.spyOn(console, 'error').mockImplementation(() => {})
    const load = vi.fn().mockRejectedValue(failure())
    const Hello = lazyScreen(load, 'Hello', { ...FAST, reload: vi.fn() })
    render(
      <ErrorBoundary scope="screen">
        <Hello />
      </ErrorBoundary>,
    )
    expect(await screen.findByText('Something went wrong on this screen')).toBeInTheDocument()
    const callsBefore = load.mock.calls.length

    load.mockReset()
    load.mockResolvedValue({ Hello: () => <p>Hello screen</p> })
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('Hello screen')).toBeInTheDocument()
    expect(load).toHaveBeenCalledTimes(1)
    expect(callsBefore).toBe(3)
  })
})
