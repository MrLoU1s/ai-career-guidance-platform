import { describe, expect, it } from 'vitest'

import * as text from './recommendationsText.js'

// FR-04 forbids showing a score, percentage, fit label or explanation, a save control or a history view. The screen's
// own words must not suggest one either: this reads every string the screen adds, so a new line of copy that does is
// caught here and not by a reader.
const FORBIDDEN = /score|similar|percent|%|match|\bfit\b|why|explain|save|bookmark|previous|past recommendation|competitive/i

describe('the words the Recommendations screen adds (FR-04 Not output)', () => {
  const strings = Object.values(text).filter((value) => typeof value === 'string')

  it('finds its strings', () => {
    expect(strings.length).toBeGreaterThan(8)
  })

  it.each(strings)('names no score, label, explanation or save: %s', (value) => {
    expect(value).not.toMatch(FORBIDDEN)
  })

  it('writes the heading and subtitle as Figure 4.12 draws them', () => {
    expect(text.heading(5)).toBe('Top five careers in rank order')
    expect(text.SUBTITLE).toBe(
      'Ranked from your skills, interests and course history. Route preferences add notes, never reorder.',
    )
  })

  it('writes the heading with a numeral when fewer than five careers are active', () => {
    expect(text.heading(3)).toBe('Top 3 careers in rank order')
    expect(text.heading(1)).toBe('Top 1 career in rank order')
  })

  it('names the career in the question it offers, and sends nothing itself', () => {
    expect(text.chatQuestion('Advocate')).toBe(
      'Tell me about the Advocate career: what the work involves and how to enter it.',
    )
  })

  it('labels the three links: the CV link as G-b words it, the other two as Figure 4.12 does', () => {
    // Decision 57: a drawing is not a build source, so the CV link is G-b's "Review my CV for this career", not the
    // figure's "Review my CV" (a recorded deviation, redrawn in task 5.9).
    expect([text.PRACTISE_AN_INTERVIEW, text.REVIEW_MY_CV, text.ASK_IN_CHAT]).toEqual([
      'Practise an interview',
      'Review my CV for this career',
      'Ask in chat',
    ])
  })
})
