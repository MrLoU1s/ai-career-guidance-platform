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

  it('describes the memory the assistant keeps, where it is seen, and that switching it off deletes it (Decision 80(a))', () => {
    expect(fullText).toContain('Short notes the assistant keeps so it can pick up where you left off')
    expect(fullText).toContain('switching them off deletes them')
    expect(fullText).toContain('the summary is kept with that conversation')
    expect(fullText).toContain('You do not need to withdraw to delete your notes.')
    // the store forgets all but the last five careers looked at, so the statement says so (S1)
    expect(fullText).toContain('of the careers you looked at, only the last five are kept.')
    // nothing is described that is not stored: the system keeps no goal in the student's own words
    expect(fullText).not.toMatch(/goal you gave/i)
  })

  // Decision 83(g)(6) as Decision 89(e)(8) words it: two sentences, word for word, for the accounts created from now on; the
  // check's introduction says the same at the moment of use for every account.
  it('says what the interest check stores and what its scores and task answers are used for, word for word (Decision 89(e)(8))', () => {
    const stores = CONSENT_SECTIONS.find((section) => section.heading === 'What we store.').text
    const uses = CONSENT_SECTIONS.find((section) => section.heading === 'How it is used.').text
    expect(stores).toContain(
      'If you take the interest check, your six interest scores, your answers to the tasks shown after it, and the date you ' +
        'took it, not your answer to each of the 30 activities. You can see or delete them on your Profile screen; taking the ' +
        'check again replaces them.',
    )
    expect(uses).toContain(
      'Your interest scores and task answers are used only to list careers linked to your interests and to say why each one is ' +
        'listed; they are not given to the language model.',
    )
    // the statement keeps its eight headings, so the two sentences join sections that were already there
    expect(CONSENT_SECTIONS).toHaveLength(8)
  })
})
