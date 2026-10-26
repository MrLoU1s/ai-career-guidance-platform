import { act, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { ApiError } from '../api.js'
import { RESEND_WAIT_SECONDS, ResendButton } from './ResendButton.jsx'

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

async function seconds(n) {
  for (let i = 0; i < n; i += 1) {
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1000)
    })
  }
}

// v2 plan 6.4: the wait is counted in the browser from the send, so it says nothing about whether the address has an account.
describe('"Send again" after an emailed link (v2 plan 6.4)', () => {
  it('waits 60 seconds, counting down, before it can be pressed', async () => {
    render(<ResendButton onResend={vi.fn()} />)

    expect(RESEND_WAIT_SECONDS).toBe(60)
    expect(screen.getByRole('button', { name: 'Send again' })).toBeDisabled()
    expect(screen.getByRole('timer')).toHaveTextContent('You can send it again in 60 seconds.')

    await seconds(59)
    expect(screen.getByRole('button', { name: 'Send again' })).toBeDisabled()
    expect(screen.getByRole('timer')).toHaveTextContent('You can send it again in 1 second.')

    await seconds(1)
    expect(screen.getByRole('button', { name: 'Send again' })).toBeEnabled()
    expect(screen.queryByRole('timer')).not.toBeInTheDocument()
  })

  it('sends again once, then starts the wait over', async () => {
    const onResend = vi.fn().mockResolvedValue(undefined)
    render(<ResendButton onResend={onResend} waitSeconds={2} />)
    await seconds(2)

    await act(async () => {
      screen.getByRole('button', { name: 'Send again' }).click()
    })

    expect(onResend).toHaveBeenCalledTimes(1)
    expect(screen.getByRole('button', { name: 'Send again' })).toBeDisabled()
    expect(screen.getByRole('timer')).toHaveTextContent('2 seconds')
  })

  it("shows the server's own words when a resend is refused, and lets the student try again", async () => {
    const onResend = vi.fn().mockRejectedValue(new ApiError('http', 429, 'Too many requests.'))
    render(<ResendButton onResend={onResend} waitSeconds={1} />)
    await seconds(1)

    await act(async () => {
      screen.getByRole('button', { name: 'Send again' }).click()
    })

    expect(screen.getByText('Too many requests.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Send again' })).toBeEnabled()
  })
})
