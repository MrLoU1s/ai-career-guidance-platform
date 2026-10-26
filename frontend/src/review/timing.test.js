import { describe, expect, it } from 'vitest'

import { PROGRESS, SLOW } from '../cvReviewText.js'
import { REVIEW_TIMEOUT_MS } from '../api.js'
import { REVIEW_SLOW_AFTER_MS } from './timing.js'

// Decision 61(f) stated the wait to the student; Decision 90 shortened it with the model (the server gives up at 180 s,
// app.llm.coaching-timeout).
describe('the stated wait of the CV review (Decision 61(f), Decision 90)', () => {
  it('admits slowness after 90 s: well before the server gives up at 180 s', () => {
    expect(REVIEW_SLOW_AFTER_MS).toBe(90_000)
    expect(REVIEW_SLOW_AFTER_MS).toBeLessThan(180_000)
  })

  it("says about a minute at first, then up to three, which is the server's own limit", () => {
    expect(PROGRESS).toContain('about a minute')
    expect(SLOW).toContain('up to three minutes')
  })

  it('leaves the browser waiting longer than the stated worst case: a wait for a place and then its own limit', () => {
    expect(REVIEW_TIMEOUT_MS).toBeGreaterThan(2 * 180_000)
  })
})
