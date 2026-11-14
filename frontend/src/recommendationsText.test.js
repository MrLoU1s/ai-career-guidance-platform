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

  it('writes one heading in every state, and a subtitle that says what the list is ranked from (Decisions 94 and 148)', () => {
    // Decision 148: one list at a time sits under the heading, so it no longer counts the first; Figure 4.12's "Top five careers in
    // rank order" is retired (Decision 57: a figure is not a build source).
    expect(text.PAGE_HEADING).toBe('Careers for you')
    // Decision 141: the list is scored from the work the student wants and from what they bring, which counts beside it.
    expect(text.SUBTITLE).toBe(
      'Ranked from the work you said you want (your interest check, your profile, what you kept and the careers you marked) and from ' +
        'what you already bring (your programme, courses and skills), which counts beside it. Careers you set aside are left out. The ways ' +
        'in you would take and the limits you kept add notes.',
    )
  })

  it('counts a tab in words, and the careers set aside', () => {
    expect(text.sourceCount('For you', 6)).toBe('For you, 6 careers')
    expect(text.sourceCount('By your note', 1)).toBe('By your note, 1 career')
    expect(text.setAsideLine(1)).toBe('1 career set aside')
    expect(text.setAsideLine(2)).toBe('2 careers set aside')
  })

  it('names the career in the question it offers, and sends nothing itself', () => {
    expect(text.chatQuestion('Advocate')).toBe(
      'Tell me about the Advocate career: what the work involves and how to enter it.',
    )
  })

  it('labels the three actions short enough for a tile (Decision 148), with one line each for the panel', () => {
    // Decision 57: a drawing is not a build source. The CV action is CV coaching since Decision 98, so it reads "Coach my CV".
    expect([text.PRACTISE_AN_INTERVIEW, text.COACH_MY_CV, text.ASK_IN_CHAT]).toEqual(['Practise an interview', 'Coach my CV', 'Ask in chat'])
    expect([text.PRACTISE_LINE, text.COACH_LINE, text.ASK_LINE].every((line) => line.length > 0)).toBe(true)
  })
})
