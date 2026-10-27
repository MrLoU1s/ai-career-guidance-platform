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
      'What is sent outside Kenya.',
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

  it('names the hosted model, what is masked before sending, and that nothing trains a model (Decision 90; DR-04)', () => {
    expect(fullText).toContain('hosted by Fireworks AI')
    expect(fullText).toContain('email addresses, phone numbers, identity numbers and the contact lines of a CV are replaced')
    expect(fullText).toContain('your name is never sent')
    expect(fullText).toContain('never used to train any model')
    // the claim is the provider's own terms, with the date they were read, and nothing beyond them
    expect(fullText).toContain('On 26 October 2026 Fireworks')
    expect(fullText).toContain('claims nothing beyond what they say')
    expect(fullText).not.toContain('running on that same server')
    expect(fullText).not.toContain('not sent to any outside AI service')
  })

  it('names the transfer outside Kenya, Cloudflare, and asks for consent to it under section 49 (Data Protection Act, 2019)', () => {
    const sent = CONSENT_SECTIONS.find((section) => section.heading === 'What is sent outside Kenya.').text
    expect(sent).toContain('Fireworks AI')
    expect(sent).toContain('Cloudflare')
    expect(sent).toContain('Both are outside Kenya')
    expect(sent).toContain('section 49')
    expect(sent).toContain('section 48')
  })

  it("names the two readers DR-08 allows: the account owner and the administrator", () => {
    expect(fullText).toContain("You, and the platform's administrator.")
    expect(fullText).toContain('The services named below see only the text they are sent.')
  })

  it('has the checkbox label the specification gives', () => {
    expect(CONSENT_CHECKBOX_LABEL).toBe(
      'I have read this statement and agree to my data being stored and used as described.',
    )
  })

  it('describes the memory the assistant keeps, where it is seen, and that switching it off deletes it (Decisions 80(a), 93(h))', () => {
    expect(fullText).toContain('What the assistant remembers about you, so it can pick up where you left off')
    // memory version 2: suggestions are kept only on a press, and what is remembered is sent to the model with the questions
    expect(fullText).toContain('A suggestion is kept only if you press Keep, and is not used until then.')
    expect(fullText).toContain('what it remembers about you, and your interest check result')
    expect(fullText).toContain('switching it off deletes it')
    expect(fullText).toContain('the summary is kept with that conversation')
    expect(fullText).toContain('You do not need to withdraw to delete what the assistant remembers.')
    // the store forgets all but the last five careers looked at, so the statement says so (S1)
    expect(fullText).toContain('of the careers you looked at, only the last five are kept.')
    // nothing is described that is not stored: the system keeps no goal in the student's own words
    expect(fullText).not.toMatch(/goal you gave/i)
  })

  // Decision 95(g), consent version 4: the check keeps the scores, the date and only the lines the student keeps; the answers to the
  // model's questions are sent to it and not kept; the lines order the list and are read by the model.
  it('says what the interest check stores, what the model is sent and what the kept lines are used for (Decision 95(g))', () => {
    const stores = CONSENT_SECTIONS.find((section) => section.heading === 'What we store.').text
    const produced = CONSENT_SECTIONS.find((section) => section.heading === 'How answers are produced.').text
    const uses = CONSENT_SECTIONS.find((section) => section.heading === 'How it is used.').text
    expect(stores).toContain(
      'If you take the interest check, your six interest scores, the date you took it, and the lines you choose to keep about ' +
        'the work you enjoy, not your answer to any of the 30 activities or to the questions after them.',
    )
    expect(stores).not.toMatch(/answers to the tasks/)
    expect(produced).toContain('your interest check result with your answers to the questions it asks after the 30 activities')
    expect(uses).toContain(
      'Your interest scores and the lines you keep are used to list careers linked to your interests and to say why each one ' +
        "is listed, and are read by the language model when it asks the interest check's questions and when it answers you.",
    )
    expect(uses).not.toContain('they are not given to the language model')
    expect(CONSENT_SECTIONS).toHaveLength(9)
  })
})
