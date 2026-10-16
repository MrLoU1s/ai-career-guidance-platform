import { describe, expect, it } from 'vitest'

import { PROGRESS, SLOW } from '../cvReviewText.js'
import { REVIEW_TIMEOUT_MS } from '../api.js'
import { REVIEW_SLOW_AFTER_MS } from './timing.js'

// Decision 61(f): the wait is stated to the student, and the figures come from the measurement (20 local reviews under
// Decision 61's limits: median 142 s, 90th percentile 220 s, slowest 342 s; the server gives up at 600 s).
describe('the stated wait of the CV review (Decision 61(f))', () => {
  it('admits slowness after five minutes: past the slowest review measured (342 s), well before the server gives up', () => {
    expect(REVIEW_SLOW_AFTER_MS).toBe(300_000)
    expect(REVIEW_SLOW_AFTER_MS).toBeGreaterThan(342_000 - 60_000)
    expect(REVIEW_SLOW_AFTER_MS).toBeLessThan(600_000)
  })

  it('says two to four minutes at first, then up to ten, which is the server\'s own limit', () => {
    expect(PROGRESS).toContain('two to four minutes')
    expect(SLOW).toContain('up to ten minutes')
  })

  it('leaves the browser waiting longer than the stated worst case: a review ahead and then its own', () => {
    expect(REVIEW_TIMEOUT_MS).toBeGreaterThan(2 * 600_000)
  })
})
