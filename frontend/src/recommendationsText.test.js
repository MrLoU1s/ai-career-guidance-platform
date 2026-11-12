import { describe, expect, it } from 'vitest'

import * as text from './recommendationsText.js'

// FR-04 forbids showing a score, percentage or fit label, a save control or a history view. The screen's own words must not
// suggest one either: this reads every string the screen adds, so a new line of copy that does is caught here and not by a reader.
// Decision 94 option 6 superseded "no match explanation" in part: "Why this might suit you" is allowed, a score in it is not.
const FORBIDDEN = /score|similar|percent|%|match|\bfit\b|save|bookmark|previous|past recommendation|competitive|chance|likely/i

describe('the words the Recommendations screen adds (FR-04 Not output)', () => {
  const strings = Object.values(text).filter((value) => typeof value === 'string')

  it('finds its strings', () => {
    expect(strings.length).toBeGreaterThan(8)
  })

  it.each(strings)('names no score, label, explanation or save: %s', (value) => {
    expect(value).not.toMatch(FORBIDDEN)
  })

  it('writes the heading as Figure 4.12 draws it, and a subtitle that says what the list is ranked from (Decision 94)', () => {
    expect(text.heading(5)).toBe('Top five careers in rank order')
    // Figure 4.12's subtitle ("Ranked from your skills, interests and course history. Route preferences add notes, never reorder.")
    // stopped being true with Decision 94: a recorded deviation from the figure (Decision 57), not a change made toward it.
    // Decision 141: the list is scored from the work the student wants and from what they bring, which counts beside it.
    expect(text.SUBTITLE).toBe(
      'Ranked from the work you said you want (your interest check, your profile, what you kept and the careers you marked) and from ' +
        'what you already bring (your programme, courses and skills), which counts beside it. Careers you set aside are left out. The ways ' +
        'in you would take and the limits you kept add notes.',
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
    // Decision 57: a drawing is not a build source. The CV link was G-b's "Review my CV for this career"; the feature is CV
    // coaching since Decision 98, so it reads "Coach my CV for this career" (a recorded deviation from the figure).
    expect([text.PRACTISE_AN_INTERVIEW, text.REVIEW_MY_CV, text.ASK_IN_CHAT]).toEqual([
      'Practise an interview',
      'Coach my CV for this career',
      'Ask in chat',
    ])
  })
})
