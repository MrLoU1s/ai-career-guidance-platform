import { describe, expect, it } from 'vitest'

import {
  CONSENT_CHECKBOX_LABEL,
  CONSENT_INTRO,
  CONSENT_OPEN_POINTS,
  CONSENT_SECTIONS,
  CONSENT_SUMMARY_NOTE,
  CONSENT_SUMMARY_POINTS,
} from './consent.js'

const fullText = [CONSENT_INTRO, ...CONSENT_SECTIONS.map((section) => `${section.heading} ${section.text}`)].join('\n')

// Decision 131: the summary above the statement is not the statement. Each of its points restates what the statement says, and a number it
// gives is a number the statement gives, so the two cannot drift apart without this saying so.
describe('the summary above the consent statement (Decision 131)', () => {
  const summary = CONSENT_SUMMARY_POINTS.map((point) => point.text).join(' ')

  it('says it is a summary and not the statement', () => {
    expect(CONSENT_SUMMARY_NOTE).toMatch(/summary/)
    expect(CONSENT_SUMMARY_NOTE).toMatch(/full statement/)
  })

  it('restates the statement: where it is kept, who is sent it, that it trains nothing, and the 14 and 30 days', () => {
    expect(summary).toContain('Fireworks AI')
    expect(fullText).toContain('Fireworks AI')
    expect(summary).toMatch(/never used to train any model/)
    expect(fullText).toContain('It is never used to train any model')
    expect(summary).toContain('14 days')
    expect(fullText).toContain('14 days')
    expect(summary).toContain('30 days')
    expect(fullText).toContain('30 days')
    expect(summary).toContain('Settings')
    expect(fullText).toContain('deleting your account in Settings')
  })

  it('gives no number the statement does not give', () => {
    for (const number of summary.match(/\d+/g) ?? []) {
      expect(fullText, `the statement says ${number}`).toContain(number)
    }
  })
})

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
    // Decision 154 (version 12): and says what the administrator's pages show, and do not
    expect(fullText).toContain("You, and the platform's administrator, who is the researcher running it.")
    expect(fullText).toContain('how many tokens its calls used each day and for what kind of work')
    expect(fullText).toContain('they do not show what you wrote or what the assistant answered')
    expect(fullText).toContain('You can download a copy of your own data in Settings.')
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
    expect(fullText).toContain('what it remembers about you, your interest check result')
    expect(fullText).toContain('switching it off deletes it')
    expect(fullText).toContain('the summary is kept with that conversation')
    expect(fullText).toContain('You do not need to withdraw to delete what the assistant remembers, a conversation or anything else you saved')
    // the store forgets all but the last five careers looked at, so the statement says so (S1)
    expect(fullText).toContain('of the careers you looked at, only the last five are kept.')
    // nothing is described that is not stored: the system keeps no goal in the student's own words
    expect(fullText).not.toMatch(/goal you gave/i)
  })

  // Decision 102(m), consent version 5 (item 6C.6): the adaptive check keeps the date, what the answers leaned towards and only the
  // lines the student keeps; the picture of the work they want is stored; own words in the check are sent to the model and not kept.
  it('says what the interest check and the picture store, what the model is sent and what they are used for (Decision 102(m))', () => {
    const stores = CONSENT_SECTIONS.find((section) => section.heading === 'What we store.').text
    const produced = CONSENT_SECTIONS.find((section) => section.heading === 'How answers are produced.').text
    const uses = CONSENT_SECTIONS.find((section) => section.heading === 'How it is used.').text
    expect(stores).toContain(
      'If you take the interest check, the date you took it, the kinds of interest it leaned towards, and the lines you choose to ' +
        'keep about the work you would enjoy or would rather avoid, not your answer to any question.',
    )
    expect(stores).toContain('A picture of the work you want and would rather avoid')
    expect(stores).not.toMatch(/30 activities|six interest scores/)
    // Decision 151 (version 11): the model is sent the answers to the check's questions, own words included, to write its later
    // questions for the student; the answers are not kept
    expect(produced).toContain("your answers to the interest check's questions, including any you write in your own words")
    expect(produced).toContain('write the later questions of the interest check for you')
    expect(produced).toContain('Your answers to the interest check are not kept.')
    expect(uses).toContain('is used to choose the next question of the interest check and, with your answers to it, is read by the language model')
    expect(uses).toContain('it is also used to list careers for you')
    expect(uses).toContain('An answer in your own words that suggests you might be in danger is not sent to it.')
    expect(uses).not.toContain('they are not given to the language model')
    expect(CONSENT_SECTIONS).toHaveLength(9)
  })
})

// Sprint 8E.5 (second-redesign-plan.md): the statement's layout. Parts under small labels, and not one sentence changed.
describe('the statement laid out in parts (Sprint 8E.5)', () => {
  it('reads, joined, as every section\'s text exactly, so no sentence has changed', async () => {
    const { CONSENT_SECTIONS, partsOf } = await import('./consent.js')
    for (const section of CONSENT_SECTIONS) {
      expect(partsOf(section).map((part) => part.text).join(' ')).toBe(section.text)
    }
  })

  it('breaks the long sections at their joins under labels, and leaves a short one whole', async () => {
    const { CONSENT_PARTS, CONSENT_SECTIONS, partsOf } = await import('./consent.js')
    expect(Object.keys(CONSENT_PARTS).every((heading) => CONSENT_SECTIONS.some((section) => section.heading === heading))).toBe(true)
    const store = partsOf(CONSENT_SECTIONS.find((section) => section.heading === 'What we store.'))
    expect(store.map((part) => part.label)).toEqual([
      'Your account',
      'Your name and photo',
      'Your password and profile',
      'Conversations',
      'What the assistant remembers',
      'The interest check',
      'Your picture of the work you want',
      'Your record and CVs',
    ])
    expect(partsOf(CONSENT_SECTIONS.find((section) => section.heading === 'Who can see it.'))).toHaveLength(1)
    expect(partsOf(CONSENT_SECTIONS.find((section) => section.heading === 'Who can see it.'))[0].label).toBeNull()
  })

  it('refuses a join that is not in the text exactly once', async () => {
    const { CONSENT_PARTS, partsOf } = await import('./consent.js')
    CONSENT_PARTS['A made-up section.'] = { first: 'One', joins: [{ at: 'Nowhere in it', label: 'Two' }] }
    try {
      expect(() => partsOf({ heading: 'A made-up section.', text: 'It says one thing. It says another.' })).toThrow(/exactly once/)
      CONSENT_PARTS['A made-up section.'] = { first: 'One', joins: [{ at: 'It says', label: 'Two' }] }
      expect(() => partsOf({ heading: 'A made-up section.', text: 'Start. It says one thing. It says another.' })).toThrow(/exactly once/)
    } finally {
      delete CONSENT_PARTS['A made-up section.']
    }
  })
})
