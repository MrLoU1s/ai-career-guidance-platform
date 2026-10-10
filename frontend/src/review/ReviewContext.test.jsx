import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { AuthProvider } from '../auth/AuthContext.jsx'
import { saveSession } from '../auth/session.js'
import { deferred, reply, stubApi } from '../test/helpers.js'
import { ReviewProvider, useReview } from './ReviewContext.jsx'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

/** The provider's own contract, without the screen: a student has one review in flight (NFR-11; Decision 58, R2). */
function Harness() {
  const { pending, result, failure, submit } = useReview()
  const file = new File(['%PDF-1.4 a made-up CV'], 'cv.pdf', { type: 'application/pdf' })
  return (
    <div>
      <button type="button" onClick={() => { submit(file, null); submit(file, null) }}>
        send twice at once
      </button>
      <p data-testid="state">{pending ? 'pending' : result ? `result ${result.cvReviewId}` : failure ? `failure ${failure}` : 'idle'}</p>
    </div>
  )
}

describe('the review provider', () => {
  it('sends one request however many times submit is called while one is in flight', async () => {
    saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
    const gate = deferred()
    const api = stubApi({ 'POST /api/cv-reviews': () => gate.promise })
    render(
      <MemoryRouter>
        <AuthProvider>
          <ReviewProvider>
            <Harness />
          </ReviewProvider>
        </AuthProvider>
      </MemoryRouter>,
    )

    await userEvent.click(screen.getByRole('button', { name: 'send twice at once' }))
    expect(screen.getByTestId('state')).toHaveTextContent('pending')
    expect(api.count('POST /api/cv-reviews')).toBe(1)

    await act(async () => {
      gate.resolve(reply(201, { cvReviewId: 5 }))
    })
    expect(await screen.findByText('result 5')).toBeInTheDocument()
    expect(api.count('POST /api/cv-reviews')).toBe(1)
  })

  it('refuses to be used outside its provider', () => {
    const quiet = () => {}
    const original = console.error
    console.error = quiet
    try {
      expect(() => render(<Harness />)).toThrow('useReview must be used inside <ReviewProvider>')
    } finally {
      console.error = original
    }
  })
})
