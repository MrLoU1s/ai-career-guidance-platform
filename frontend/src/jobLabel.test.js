import { describe, expect, it } from 'vitest'

import { jobLabel } from './jobLabel.js'

describe('jobLabel', () => {
  it('shows a short title whole', () => {
    expect(jobLabel('Graduate Data Analyst')).toBe('Graduate Data Analyst')
  })

  it('takes the first sentence of a long one', () => {
    expect(
      jobLabel('Graduate Data Analyst, Nairobi. You will clean and analyse data in SQL and Python, build dashboards in Power BI, and pre'),
    ).toBe('Graduate Data Analyst, Nairobi')
  })

  it('cuts at a word with an ellipsis, never inside one', () => {
    const label = jobLabel('We are looking for a motivated graduate to join our growing analytics team and work across several departments')
    expect(label.endsWith('…')).toBe(true)
    expect(label.length).toBeLessThanOrEqual(61)
    expect(label).not.toMatch(/\s…$/)
  })

  it('copes with nothing', () => {
    expect(jobLabel(null)).toBe('')
  })
})
