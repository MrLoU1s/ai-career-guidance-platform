import { describe, expect, it } from 'vitest'

import {
  CONSENT_CHECKBOX_LABEL,
  CONSENT_INTRO,
  CONSENT_OPEN_POINTS,
  CONSENT_SECTIONS,
} from './consent.js'

const fullText = [CONSENT_INTRO, ...CONSENT_SECTIONS.map((section) => `${section.heading} ${section.text}`)].join('\n')

describe('the consent statement (DR-06; Decision 53, D9)', () => {
  it('covers each point the specification lists, in its order', () => {
    expect(CONSENT_SECTIONS.map((section) => section.heading)).toEqual([
      'What we store.',
      'Where it is kept.',
      'Who can see it.',
      'How answers are produced.',
      'Email.',
      'How it is used.',
      'How long it is kept.',
      'Withdrawing.',
    ])
  })

  it('has one bracketed marker for each open point, so neither can be dropped alone', () => {
    const markers = fullText.match(/\[[^\]]+\]/g) ?? []
    expect(markers).toHaveLength(CONSENT_OPEN_POINTS.length)
  })

  it("tells the student their email goes to a mail relay, and does not promise it never reaches a third party (Decision 34(b))", () => {
    expect(fullText).toContain('Resend')
    expect(fullText).not.toMatch(/never sent to any third party/i)
  })

  it('states that inference is local and that nothing trains a model (NFR-06, DR-04)', () => {
    expect(fullText).toContain('running on that same server')
    expect(fullText).toContain('never used to train any model')
  })

  it("names the two readers DR-08 allows: the account owner and the administrator", () => {
    expect(fullText).toContain("You, and the platform's administrator.")
  })

  it('has the checkbox label the specification gives', () => {
    expect(CONSENT_CHECKBOX_LABEL).toBe(
      'I have read this statement and agree to my data being stored and used as described.',
    )
  })
})
