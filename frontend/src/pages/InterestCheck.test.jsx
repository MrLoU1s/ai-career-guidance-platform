import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { resetAppearance, setAppearance } from '../appearance.js'
import { saveSession } from '../auth/session.js'
import {
  ACTIVITY_LEAD,
  BUILT_ON,
  CLEAR_HINT,
  FINISH_EDIT_FIRST,
  NEEDS_ANSWER,
  FLAT,
  INTRO_PARAGRAPHS,
  KEEP_ALL,
  LEANING_HEADING,
  MODEL_TAG,
  NO_FACETS,
  NOTHING_KEPT,
  NOTHING_KEPT_REPLACES,
  TALK_IT_THROUGH,
  QUESTIONS_UNAVAILABLE,
  SAYBACK_LEAD,
} from '../interestText.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const SAVED = reply(200, { saved: true, result: { takenAt: '2026-11-04T08:00:00Z', check: 'adaptive', leaning: [], outOf: 0, scores: [] } })
const ANSWERS = ["I'd enjoy it", 'Not sure', "I'd rather not"]

// The questions as the server sends them (Decision 102, R-5; Decision 151): the opener, an activity, a situation the model wrote. Which question comes next is the
// server's rule, tested on the backend; this stands in for it, answering from how many questions the client says were answered.
const QUESTIONS = [
  {
    id: 'Q00',
    type: 'choice',
    number: 1,
    of: 16,
    text: "It's your first week in a new job. Which would you most like to spend your days doing?",
    choices: ['Talking with people', 'Fixing or growing things', 'Working out new ideas', 'Going through figures'],
    kinds: [],
  },
  { id: 'A060', type: 'activity', number: 2, of: 16, text: 'Look after dairy cows and check that they are healthy', choices: ANSWERS, kinds: [] },
  {
    id: 'M1',
    type: 'choice',
    number: 3,
    of: 36,
    text: 'Your team has a free afternoon. Which would you rather spend it on?',
    choices: ['Testing soil on a farm', 'Treating a sick calf'],
    kinds: [['science', 'nature'], ['caring']],
    strands: [['science.agriculture-and-food'], []],
    frame: 'From here the questions are written for you by the language model, from what you have told the platform and your answers so far.',
    model: true,
  },
]
const LINES = [
  { kind: 'nature', text: 'Would enjoy: Plants, animals and the land', label: 'Plants, animals and the land', direction: 'for', strength: 'strong', from: [1, 2] },
  { kind: 'records', text: 'Would rather avoid: Keeping records and paperwork', label: 'Keeping records and paperwork', direction: 'against', strength: 'mild', from: [2] },
  { kind: 'outdoors', text: 'Would enjoy: Working outdoors', label: 'Working outdoors', direction: 'for', strength: 'mild', from: [2] },
]
const LEANING = ['hands-on work with tools, machines, plants or animals (Realistic)']

const asker = ({ lines = LINES, leaning = LEANING, read = undefined } = {}) => (init) => {
  const sent = JSON.parse(init.body)
  if (sent.finish || sent.asked.length >= QUESTIONS.length) {
    return reply(200, { next: 'sayback', lines, leaning, read: read ?? {} })
  }
  return reply(200, { next: 'question', question: QUESTIONS[sent.asked.length], read: read ?? {} })
}

let api

function open(routes, state = undefined) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  // Where a finished check goes is the Recommendations screen, which asks for its lists when it opens: they are not what these tests
  // are about, so a student with no profile gets the server's own refusal.
  api = stubApi({
    'POST /api/recommendations': reply(409, { status: 409, detail: 'Recommendations need your programme and at least one skill.' }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[{ pathname: '/careers/interests', state }]}>
      <App />
      <Where />
    </MemoryRouter>,
  )
}

function Where() {
  return <span data-testid="where">{useLocation().pathname}</span>
}

afterEach(() => {
  expect(api.unexpected, 'the screen asked for nothing it should not').toEqual([])
})

const choose = (label) => userEvent.click(screen.getByRole('radio', { name: label }))
const press = (name) => userEvent.click(screen.getByRole('button', { name }))
const sentCount = () => api.fetchMock.mock.calls.filter(([url]) => url === '/api/interests/next').length
const sentTo = (n) => JSON.parse(api.fetchMock.mock.calls.filter(([url]) => url === '/api/interests/next')[n][1].body)

/** From Start, answers the opener, the activity and the model's situation by the given choices, and reaches the say-back. */
async function toTheSayBack() {
  await press('Start')
  await screen.findByText(QUESTIONS[0].text)
  await choose('Fixing or growing things')
  await press('Next')
  await screen.findByText(QUESTIONS[1].text)
  await choose("I'd enjoy it")
  await press('Next')
  await screen.findByText(QUESTIONS[2].text)
  await choose('Treating a sick calf')
  await press('Next')
  await screen.findByText(SAYBACK_LEAD)
}

describe('the interest check screen: the questions (Decision 102, R-5)', () => {
  it('shows the introduction word for word with Start and Not now, and asks for nothing until Start', async () => {
    open({})

    for (const paragraph of INTRO_PARAGRAPHS) {
      expect(await screen.findByText(paragraph)).toBeInTheDocument()
    }
    expect(INTRO_PARAGRAPHS[0]).toContain('the language model writes ten to sixteen more questions just for you')
    expect(INTRO_PARAGRAPHS[1]).toContain('None of them is a test of ability or a published or tested instrument, and they decide nothing for you')
    // Decision 151 (consent version 11): what the model is sent to write its questions, and that the name is not
    expect(INTRO_PARAGRAPHS[2]).toContain('your answers to the check so far, and the careers your answers point to. Your name is never sent')
    expect(INTRO_PARAGRAPHS[2]).toContain('only the lines you choose to keep, not your answer to any question')
    expect(api.count('POST /api/interests/next')).toBe(0)
    // the Mini-IP's licence attribution is gone with its items (R-6)
    expect(screen.queryByText(/CC BY-ND/)).toBeNull()
  })

  it('opens with the four kinds of work and Not sure, waits for an answer, and clears a chosen one on a second tap', async () => {
    open({ 'POST /api/interests/next': asker() })
    await press('Start')

    // Decision 151: the length depends on the answers, so the count stands alone
    expect(await screen.findByText('Question 1')).toBeInTheDocument()
    expect(screen.queryByText(/of up to/)).toBeNull()
    const radios = screen.getAllByRole('radio')
    expect(radios.map((radio) => radio.closest('label').textContent)).toEqual([...QUESTIONS[0].choices, 'Not sure'])
    expect(screen.getByText(CLEAR_HINT)).toBeInTheDocument()
    // T-03: Next stays enabled; pressed with no answer it says so under the answers, moves focus to the first, and sends nothing
    expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled()
    await press('Next')
    expect(screen.getByText(NEEDS_ANSWER)).toBeInTheDocument()
    expect(screen.getAllByRole('radio')[0]).toHaveFocus()
    expect(api.count('POST /api/interests/next')).toBe(1)
    await choose('Going through figures')
    expect(screen.queryByText(NEEDS_ANSWER)).toBeNull()
    await choose('Going through figures')
    expect(screen.getByRole('radio', { name: 'Going through figures' })).not.toBeChecked()
    expect(sentTo(0)).toEqual({ asked: [], finish: false })
  })

  it('sends each answer as the server needs it: a choice by position, an activity by its answer, a model situation with its tagged choices', async () => {
    open({ 'POST /api/interests/next': asker() })
    await toTheSayBack()

    expect(sentTo(1).asked).toEqual([{ id: 'Q00', choice: 1 }])
    expect(sentTo(2).asked).toEqual([{ id: 'Q00', choice: 1 }, { id: 'A060', answer: 'enjoy' }])
    expect(sentTo(3).asked[2]).toEqual({
      id: 'M1',
      choice: 1,
      question: QUESTIONS[2].text,
      choices: [
        { text: 'Testing soil on a farm', kinds: ['science', 'nature'], strands: ['science.agriculture-and-food'] },
        { text: 'Treating a sick calf', kinds: ['caring'], strands: [] },
      ],
    })
  })

  it('marks a question the model wrote, sends a model activity back with its words and tags, and a bank stand-in marked (Decision 151)', async () => {
    const written = {
      id: 'M1',
      type: 'activity',
      number: 2,
      of: 36,
      text: 'Spend a week helping a county clinic move its patient records onto tablets',
      choices: ANSWERS,
      kinds: [['computers', 'caring']],
      strands: [['computing.software']],
      frame: 'From here the questions are written for you by the language model, from what you have told the platform and your answers so far.',
      model: true,
    }
    const stand = {
      id: 'A002',
      type: 'activity',
      number: 3,
      of: 36,
      text: 'Spend the day checking water points in villages',
      choices: ANSWERS,
      kinds: [],
      frame: 'The language model could not write this question, so it comes from our own list.',
      fallback: true,
    }
    const steps = [QUESTIONS[0], written, stand]
    open({
      'POST /api/interests/next': (init) => {
        const sent = JSON.parse(init.body)
        if (sent.asked.length >= steps.length) {
          return reply(200, { next: 'sayback', lines: LINES, leaning: LEANING, read: {} })
        }
        return reply(200, { next: 'question', question: steps[sent.asked.length], read: {} })
      },
    })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    expect(screen.queryByText(MODEL_TAG)).toBeNull()
    await choose('Going through figures')
    await press('Next')

    expect(await screen.findByText(written.text)).toBeInTheDocument()
    expect(screen.getByText(written.frame)).toBeInTheDocument()
    expect(screen.getByText(MODEL_TAG)).toBeInTheDocument()
    await choose("I'd enjoy it")
    await press('Next')
    expect(await screen.findByText(stand.text)).toBeInTheDocument()
    expect(screen.getByText(stand.frame)).toBeInTheDocument()
    expect(screen.queryByText(MODEL_TAG)).toBeNull()
    await choose("I'd rather not")
    await press('Next')
    await screen.findByText(SAYBACK_LEAD)

    expect(sentTo(2).asked[1]).toEqual({
      id: 'M1',
      answer: 'enjoy',
      question: written.text,
      kinds: ['computers', 'caring'],
      strands: ['computing.software'],
    })
    expect(sentTo(3).asked[2]).toEqual({ id: 'A002', answer: 'avoid', fallback: true })
  })

  it('shows an activity under "Would you enjoy this?" with its three answers, and sends Not sure as such', async () => {
    open({ 'POST /api/interests/next': asker() })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await choose('Not sure')
    await press('Next')

    expect(await screen.findByText(ACTIVITY_LEAD)).toBeInTheDocument()
    expect(screen.getAllByRole('radio').map((radio) => radio.closest('label').textContent)).toEqual(ANSWERS)
    expect(sentTo(1).asked).toEqual([{ id: 'Q00', answer: 'unsure' }])
  })

  it('sends an answer in the student\'s own words and keeps what the server read it as, so it is sent back rather than read again', async () => {
    const read = [{ kind: 'nature', direction: 'for', strength: 'strong' }]
    open({ 'POST /api/interests/next': [asker()({ body: '{"asked": [], "finish": false}' }), reply(200, { next: 'question', question: QUESTIONS[1], read: { 1: read } }), asker()] })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await userEvent.type(screen.getByRole('textbox', { name: 'Or say it in your own words (optional)' }), 'I love animals')
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    await choose("I'd rather not")
    await press('Next')

    expect(sentTo(1).asked).toEqual([{ id: 'Q00', ownWords: 'I love animals' }])
    expect(sentTo(2).asked).toEqual([{ id: 'Q00', ownWords: 'I love animals', read }, { id: 'A060', answer: 'avoid' }])
  })

  it('goes back to the question before with its answer as it was', async () => {
    open({ 'POST /api/interests/next': asker() })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await choose('Working out new ideas')
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    await press('Back')

    expect(await screen.findByText(QUESTIONS[0].text)).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Working out new ideas' })).toBeChecked()
  })

  it('offers Try again when the next question cannot be had', async () => {
    open({ 'POST /api/interests/next': [asker()({ body: '{"asked": [], "finish": false}' }), reply(503, { status: 503, detail: 'x' }), asker()] })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await choose('Talking with people')
    await press('Next')

    expect(await screen.findByText(QUESTIONS_UNAVAILABLE)).toBeInTheDocument()
    await press('Try again')
    expect(await screen.findByText(QUESTIONS[1].text)).toBeInTheDocument()
  })
})

describe('the interest check screen: the say-back and Finish (item 6C.4)', () => {
  it('shows each line with the answers it came from and what the answers leaned towards', async () => {
    open({ 'POST /api/interests/next': asker() })
    await toTheSayBack()

    const items = screen.getAllByRole('listitem')
    const first = items.find((item) => item.textContent.startsWith('Would enjoy: Plants, animals and the land'))
    expect(within(first).getByText(/clearly/)).toBeInTheDocument()
    // the question in grey, and the answer under it, as two lines and not run together (T-20)
    const question = within(first).getByText(QUESTIONS[0].text, { exact: false })
    const answerGiven = within(first).getByText('Fixing or growing things')
    expect(question).not.toBe(answerGiven)
    expect(question).toHaveClass('text-text-secondary')
    expect(question.parentElement).toBe(answerGiven.parentElement)
    expect(within(first).getByText("I'd enjoy it")).toBeInTheDocument()
    expect(screen.getByText(LEANING_HEADING)).toBeInTheDocument()
    // the kinds of interest are named without their codes (T-20, W-06)
    expect(screen.getByText('hands-on work with tools, machines, plants or animals')).toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/\((?:Realistic|Investigative|Artistic|Social|Enterprising|Conventional)\)/)
    // no score anywhere
    expect(document.body.textContent).not.toMatch(/\d+%|score/)
  })

  it('keeps, flips, edits and drops lines, and sends only the kept ones: as offered or flipped by kind, edited in the words', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()

    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    // each line is a choice of Keep, Flip or Drop, with nothing chosen until the student chooses (nothing is kept unless they say so)
    expect(within(line('Would enjoy: Plants')).getAllByRole('radio').map((radio) => radio.getAttribute('aria-checked'))).toEqual(['false', 'false', 'false'])
    await userEvent.click(within(line('Would enjoy: Plants')).getByRole('radio', { name: 'Keep' }))
    expect(within(line('Would enjoy: Plants')).getByRole('radio', { name: 'Keep' })).toHaveAttribute('aria-checked', 'true')
    await userEvent.click(within(line('Would rather avoid: Keeping records')).getByRole('radio', { name: 'Flip' }))
    expect(line('Would enjoy: Keeping records and paperwork')).toBeTruthy()
    expect(within(line('Would enjoy: Keeping records and paperwork')).getByRole('radio', { name: 'Flip' })).toHaveAttribute('aria-checked', 'true')
    // Edit is a pencil, named for its line
    await userEvent.click(within(line('Would enjoy: Working outdoors')).getByRole('button', { name: /^Edit/ }))
    const box = screen.getByRole('textbox', { name: 'Your version of this line' })
    await userEvent.clear(box)
    await userEvent.type(box, 'Outdoors, but near town')
    await press('Keep this version')
    // an edited line is the student's own words: it can be kept or dropped, not flipped
    expect(within(line('Outdoors, but near town')).queryByRole('radio', { name: 'Flip' })).toBeNull()
    expect(within(line('Outdoors, but near town')).getByRole('radio', { name: 'Keep' })).toHaveAttribute('aria-checked', 'true')
    // one button saves: there is no second screen that only says to press Finish (T-20)
    expect(screen.queryByRole('button', { name: 'Continue' })).toBeNull()
    await press('Save and finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    const sent = api.bodyOf('PUT /api/interests')
    expect(sent.lines).toEqual([
      { kind: 'nature', direction: 'for', edited: false },
      { kind: 'records', direction: 'for', edited: false },
      { text: 'Outdoors, but near town', edited: true },
    ])
    expect(sent.asked.map((a) => a.id)).toEqual(['Q00', 'A060', 'M1'])
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/careers'))
  })

  it('shows a framed question with its sentence, sends the outside mark back, and keeps a strand line by its strand (Decision 146)', async () => {
    const framed = {
      id: 'S-computing-05',
      type: 'activity',
      number: 3,
      of: 22,
      text: 'Test a website for weak spots before attackers find them',
      choices: ANSWERS,
      kinds: [],
      frame: 'Your answers point towards computing. A few questions about which part of it suits you.',
      outside: false,
    }
    const outside = { ...framed, id: 'A002', number: 4, text: 'Spend the day checking water points in villages', frame: 'One from outside your area, so we are not assuming.', outside: true }
    const strandLine = { kind: null, strand: 'computing.security', text: 'Would enjoy: Security, within computing', label: 'Security, within computing', direction: 'for', strength: 'mild', from: [3] }
    const steps = [QUESTIONS[0], QUESTIONS[1], framed, outside]
    open({
      'POST /api/interests/next': (init) => {
        const sent = JSON.parse(init.body)
        if (sent.asked.length >= steps.length) {
          return reply(200, { next: 'sayback', lines: [...LINES, strandLine], leaning: LEANING, read: {} })
        }
        return reply(200, { next: 'question', question: steps[sent.asked.length], read: {} })
      },
      'PUT /api/interests': SAVED,
    })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await choose('Fixing or growing things')
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    await choose("I'd enjoy it")
    await press('Next')
    // the strand question comes under the sentence that names the field
    await screen.findByText(framed.text)
    expect(screen.getByText(framed.frame)).toBeInTheDocument()
    await choose("I'd enjoy it")
    await press('Next')
    await screen.findByText(outside.text)
    expect(screen.getByText(outside.frame)).toBeInTheDocument()
    await choose('Not sure')
    await press('Next')
    await screen.findByText(SAYBACK_LEAD)
    // the outside question went back marked, the strand question like any activity
    const asked = sentTo(4).asked
    expect(asked[2]).toEqual({ id: 'S-computing-05', answer: 'enjoy' })
    expect(asked[3]).toEqual({ id: 'A002', answer: 'unsure', outside: true })
    // the strand line is kept by its strand, and a flip rewrites it from its label
    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    await userEvent.click(within(line('Would enjoy: Security, within computing')).getByRole('radio', { name: 'Flip' }))
    expect(line('Would rather avoid: Security, within computing')).toBeTruthy()
    await press('Save and finish')
    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').lines).toEqual([{ strand: 'computing.security', direction: 'against', edited: false }])
  })

  it('a dropped line is not sent, and answers that gave nothing to keep say so and save nothing', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': reply(200, { saved: false, result: null }) })
    await toTheSayBack()
    for (const radio of screen.getAllByRole('radio', { name: 'Drop' })) {
      await userEvent.click(radio)
    }
    await press('Save and finish')

    expect(await screen.findByText(FLAT)).toBeInTheDocument()
    expect(api.bodyOf('PUT /api/interests').lines).toEqual([])
  })

  it('says there is not enough to say back when there is no line and no lean, with no Continue', async () => {
    open({ 'POST /api/interests/next': asker({ lines: [], leaning: [] }) })
    await toTheSayBack().catch(() => {})

    expect(await screen.findByText(NO_FACETS)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save and finish' })).toBeNull()
  })

  it('an empty result offers the assistant and a new check beside the way back (Decision 158, B2)', async () => {
    open({ 'POST /api/interests/next': asker({ lines: [], leaning: [] }), 'GET /api/conversations': reply(200, []) })
    await toTheSayBack().catch(() => {})
    expect(await screen.findByText(NO_FACETS)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Back' })).toBeInTheDocument()

    // Take it again starts a new check from the first question
    await press('Take it again')
    expect(await screen.findByText(QUESTIONS[0].text)).toBeInTheDocument()
    expect(sentTo(sentCount() - 1).asked).toEqual([])
    expect(screen.queryByRole('button', { name: TALK_IT_THROUGH })).toBeNull()
  })

  it('"Talk it through with the assistant" from a conversation tells it, as Not now does, and returns there (Decision 158, B2)', async () => {
    open(
      {
        'POST /api/interests/next': asker({ lines: [], leaning: [] }),
        'POST /api/conversations/7/interest-check': reply(200, {}),
        'GET /api/conversations/7/messages': reply(200, []),
        'GET /api/conversations/answer-status': reply(200, { state: 'IDLE' }),
      },
      { conversationId: 7 },
    )
    await toTheSayBack().catch(() => {})
    await screen.findByText(NO_FACETS)

    await press(TALK_IT_THROUGH)
    await waitFor(() => expect(api.count('POST /api/conversations/7/interest-check')).toBe(1))
    expect(api.bodyOf('POST /api/conversations/7/interest-check')).toEqual({ outcome: 'declined' })
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent(/^\/assistant\/7$/))
    expect(api.count('PUT /api/interests')).toBe(0)
  })

  it('an empty result goes to the assistant from "Talk it through with the assistant", and saves nothing (Decision 158, B2)', async () => {
    open({ 'POST /api/interests/next': asker({ lines: [], leaning: [] }), 'GET /api/conversations': reply(200, []) })
    await toTheSayBack().catch(() => {})
    await screen.findByText(NO_FACETS)

    await press(TALK_IT_THROUGH)
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent(/^\/assistant$/))
    expect(api.count('PUT /api/interests')).toBe(0)
  })

  it('Keep all keeps every offered line, and the student can still change one afterwards (Decision 158, B5)', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()
    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    // nothing is kept until the student presses it
    expect(screen.getByText(/0 kept · 0 dropped · 3 not chosen/)).toBeInTheDocument()

    await press(KEEP_ALL)
    expect(screen.getByText(/3 kept · 0 dropped · 0 not chosen/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: KEEP_ALL })).toBeDisabled()
    await userEvent.click(within(line('Would enjoy: Working outdoors')).getByRole('radio', { name: 'Drop' }))
    expect(screen.getByRole('button', { name: KEEP_ALL })).toBeEnabled()
    await press(KEEP_ALL)
    await press('Save and finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').lines).toEqual([
      { kind: 'nature', direction: 'for', edited: false },
      { kind: 'records', direction: 'against', edited: false },
      { kind: 'outdoors', direction: 'for', edited: false },
    ])
  })

  it('says by Save and finish that nothing is kept, until a line is, and never when one is (Decision 158, B5)', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()
    expect(await screen.findByText(NOTHING_KEPT)).toBeInTheDocument()

    await userEvent.click(within(screen.getAllByRole('listitem').find((item) => item.textContent.startsWith('Would enjoy: Working outdoors'))).getByRole('radio', { name: 'Keep' }))
    expect(screen.queryByText(NOTHING_KEPT)).toBeNull()

    await userEvent.click(within(screen.getAllByRole('listitem').find((item) => item.textContent.startsWith('Would enjoy: Working outdoors'))).getByRole('radio', { name: 'Drop' }))
    expect(screen.getByText(NOTHING_KEPT)).toBeInTheDocument()
  })

  it('does not say recommendations will not change when saving would remove the lines kept in an earlier check (Decision 158, B5)', async () => {
    open({
      'POST /api/interests/next': asker(),
      'GET /api/interests/facets': reply(200, [{ id: 4, content: 'Would enjoy: Working outdoors', source: 'check' }]),
    })
    await toTheSayBack()

    expect(await screen.findByText(NOTHING_KEPT_REPLACES)).toBeInTheDocument()
    expect(screen.queryByText(NOTHING_KEPT)).toBeNull()
  })

  it('Keep all leaves a line the student flipped as they flipped it (Decision 158, B5)', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()
    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    await userEvent.click(within(line('Would rather avoid: Keeping records')).getByRole('radio', { name: 'Flip' }))
    await press(KEEP_ALL)
    await press('Save and finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').lines).toEqual([
      { kind: 'nature', direction: 'for', edited: false },
      { kind: 'records', direction: 'for', edited: false },
      { kind: 'outdoors', direction: 'for', edited: false },
    ])
  })

  it('can change a choice freely: Flip and then Keep puts the line back as offered, and the control is reachable by keyboard before any choice', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()
    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    const group = within(line('Would rather avoid: Keeping records')).getByRole('radiogroup')
    // nothing chosen: the first segment is the one stop
    expect(within(group).getByRole('radio', { name: 'Keep' })).toHaveAttribute('tabindex', '0')
    expect(within(group).getByRole('radio', { name: 'Flip' })).toHaveAttribute('tabindex', '-1')
    await userEvent.click(within(group).getByRole('radio', { name: 'Flip' }))
    expect(line('Would enjoy: Keeping records and paperwork')).toBeTruthy()
    await userEvent.click(within(line('Would enjoy: Keeping records and paperwork')).getByRole('radio', { name: 'Keep' }))
    expect(line('Would rather avoid: Keeping records and paperwork')).toBeTruthy()
    await press('Save and finish')
    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').lines).toEqual([{ kind: 'records', direction: 'against', edited: false }])
  })

  it('Save and finish says what it needs while a line is being changed, and sends nothing (T-03)', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()
    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    await userEvent.click(within(line('Would enjoy: Working outdoors')).getByRole('button', { name: /^Edit/ }))
    await press('Save and finish')
    expect(screen.getByText(FINISH_EDIT_FIRST)).toBeInTheDocument()
    expect(api.count('PUT /api/interests')).toBe(0)
  })

  it('Finish now asks for the say-back of what has been answered', async () => {
    open({ 'POST /api/interests/next': asker() })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await choose('Talking with people')
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    await press('Finish now')

    expect(await screen.findByText(SAYBACK_LEAD)).toBeInTheDocument()
    expect(sentTo(2)).toEqual({ asked: [{ id: 'Q00', choice: 0 }], finish: true })
  })
})

describe('the interest check screen: distress (v2 plan M-K4)', () => {
  it("shows the server's fixed message, and going on leaves that answer out", async () => {
    const message = 'If you are thinking about harming yourself, please contact the counselling service.'
    open({
      'POST /api/interests/next': [
        asker()({ body: '{"asked": [], "finish": false}' }),
        asker()({ body: '{"asked": [{}], "finish": false}' }),
        reply(200, { next: 'distress', message }),
        asker(),
      ],
    })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    await choose('Talking with people')
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    await userEvent.type(screen.getByRole('textbox', { name: 'Or say it in your own words (optional)' }), 'something heavy')
    await press('Next')

    expect(await screen.findByRole('alert')).toHaveTextContent(message)
    await press('Go on without that answer')
    expect(await screen.findByText(SAYBACK_LEAD)).toBeInTheDocument()
    expect(sentTo(3)).toEqual({ asked: [{ id: 'Q00', choice: 0 }], finish: true })
  })
})

describe("the interest check screen: the model's questions say what they are built on, and the buttons stay in view (Decision 152)", () => {
  afterEach(() => resetAppearance())

  const written = {
    id: 'M1',
    type: 'activity',
    number: 2,
    of: 36,
    text: 'Spend a week helping a conservancy keep its sighting records safe from tampering',
    choices: ANSWERS,
    kinds: [['computers', 'nature']],
    strands: [['computing.security']],
    because: ['Cryptography and security design', 'Biology, especially wildlife'],
    model: true,
  }

  it("shows the student's own words a model question is built on, and sends them back with the answer so the next builds on something else", async () => {
    const steps = [QUESTIONS[0], written]
    open({
      'POST /api/interests/next': (init) => {
        const sent = JSON.parse(init.body)
        if (sent.asked.length >= steps.length) {
          return reply(200, { next: 'sayback', lines: LINES, leaning: LEANING, read: {} })
        }
        return reply(200, { next: 'question', question: steps[sent.asked.length], read: {} })
      },
    })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)
    expect(screen.queryByText(new RegExp(BUILT_ON))).toBeNull()
    await choose('Going through figures')
    await press('Next')

    expect(await screen.findByText(`${BUILT_ON} Cryptography and security design; Biology, especially wildlife`)).toBeInTheDocument()
    await choose("I'd enjoy it")
    await press('Next')
    await screen.findByText(SAYBACK_LEAD)
    expect(sentTo(2).asked[1]).toEqual({
      id: 'M1',
      answer: 'enjoy',
      question: written.text,
      kinds: ['computers', 'nature'],
      strands: ['computing.security'],
      basedOn: ['Cryptography and security design', 'Biology, especially wildlife'],
    })
  })

  it('keeps Back and Next in a pinned row above the tab bar, with "Finish now" a link under the answers, while "Keep Back and Next in view" is on', async () => {
    open({ 'POST /api/interests/next': asker() })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)

    const next = screen.getByRole('button', { name: 'Next' })
    const bar = next.closest('.scroll-edge')
    expect(bar).not.toBeNull()
    expect(bar).toHaveClass('sticky', 'bottom-0')
    expect(bar).toContainElement(screen.getByRole('button', { name: 'Back' }))
    // Finish now is outside the bar: the bar holds two buttons
    const finish = screen.getByRole('button', { name: 'Finish now' })
    expect(bar).not.toContainElement(finish)
    expect(bar.querySelectorAll('button')).toHaveLength(2)
  })

  it('puts the buttons at the end of the page as before when "Keep Back and Next in view" is off', async () => {
    setAppearance({ pinned: 'off' })
    open({ 'POST /api/interests/next': asker() })
    await press('Start')
    await screen.findByText(QUESTIONS[0].text)

    const next = screen.getByRole('button', { name: 'Next' })
    expect(next.closest('.scroll-edge')).toBeNull()
    // Back, Finish now and Next in one row, as they were
    expect(next.parentElement).toContainElement(screen.getByRole('button', { name: 'Back' }))
    expect(next.parentElement).toContainElement(screen.getByRole('button', { name: 'Finish now' }))
  })

  it('counts the lines kept, dropped and not chosen beside Save and finish, and says the ones not chosen are not saved', async () => {
    open({ 'POST /api/interests/next': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()

    const line = (start) => screen.getAllByRole('listitem').find((item) => item.textContent.startsWith(start))
    const counts = () => screen.getByText(/not chosen/)
    expect(counts()).toHaveTextContent('0 kept · 0 dropped · 3 not chosen, not saved')
    expect(screen.getByRole('button', { name: 'Save and finish' }).closest('.scroll-edge')).not.toBeNull()
    await userEvent.click(within(line('Would enjoy: Plants')).getByRole('radio', { name: 'Keep' }))
    await userEvent.click(within(line('Would rather avoid: Keeping records')).getByRole('radio', { name: 'Drop' }))
    expect(counts()).toHaveTextContent('1 kept · 1 dropped · 1 not chosen, not saved')
    await userEvent.click(within(line('Would enjoy: Working outdoors')).getByRole('radio', { name: 'Flip' }))
    // every line decided: nothing is left out, so nothing is said to be unsaved
    expect(counts()).toHaveTextContent('2 kept · 1 dropped · 0 not chosen')
    expect(counts()).not.toHaveTextContent('not saved')
  })
})
