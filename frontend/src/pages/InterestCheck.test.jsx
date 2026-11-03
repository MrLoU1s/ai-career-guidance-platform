import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { CLEAR_HINT, FLAT, INTRO_PARAGRAPHS, NO_FACETS, PART2_LEAD, QUESTIONS_UNAVAILABLE, SAYBACK_LEAD } from '../interestText.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

// The server's own words (Decision 83(a)): the source register's attribution, and the licence it names.
const ATTRIBUTION =
  'This page includes information from the O*NET Career Exploration Tools by the U.S. Department of Labor, Employment and Training Administration (USDOL/ETA). Used under the CC BY-ND 4.0 license. O*NET® is a trademark of USDOL/ETA.'
const CHECK = {
  instrument: 'mini-ip',
  attribution: ATTRIBUTION,
  licenceUrl: 'https://licence.example.test/by-nd',
  pilotEnabled: false,
  items: Array.from({ length: 30 }, (_, i) => ({ position: i + 1, text: `Activity number ${i + 1}` })),
  answers: [
    { score: 0, label: 'Strongly dislike' },
    { score: 1, label: 'Dislike' },
    { score: 2, label: 'Unsure' },
    { score: 3, label: 'Like' },
    { score: 4, label: 'Strongly like' },
  ],
}
const SAVED = reply(200, { saved: true, result: { takenAt: '2026-10-22T08:00:00Z', outOf: 20, scores: [] } })

// Two questions and then the say-back, as the model might write them (Decision 95(a)); the model's writing and the server's checks are
// tested on the backend, so this stands in for them: it answers from how many questions the client says were answered.
const QUESTIONS = [
  { number: 1, of: 8, text: 'Which Tuesday would you rather have?', choices: ['Tracing why a network is slow', 'Planning a school event'] },
  { number: 2, of: 8, text: 'Where would you rather spend the day?', choices: ['Outdoors with animals', 'At a desk with data', 'In a workshop'] },
]
const FACETS = [
  { text: 'Prefers working out why systems fail to organising people', from: [1], direction: 'for', strength: 'strong' },
  { text: 'Likes quiet, focused work', from: [1, 2], direction: 'for', strength: 'mild' },
  { text: 'Would rather avoid outdoor work', from: [2], direction: 'against', strength: 'strong' },
]
const asker = ({ facets = FACETS } = {}) => (init) => {
  const sent = JSON.parse(init.body)
  if (sent.finish || sent.asked.length >= QUESTIONS.length) {
    return reply(200, { next: 'facets', facets })
  }
  return reply(200, { next: 'question', question: QUESTIONS[sent.asked.length] })
}

let api

function open(routes, state = undefined, check = CHECK) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  // Where a finished check goes is the Recommendations screen, which asks for its lists when it opens: they are not what these tests
  // are about, so a student with no profile gets the server's own refusal.
  api = stubApi({
    'GET /api/interests/check': reply(200, check),
    'POST /api/recommendations': reply(409, { status: 409, detail: 'Recommendations need your programme and at least one skill.' }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={[{ pathname: '/interests', state }]}>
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

/** Answers every activity "Like" (3) except those in `special`, by position (1-based), and presses Next on the last. */
async function answerActivities(special = {}) {
  for (let position = 1; position <= 30; position++) {
    await screen.findByText(`Activity number ${position}`)
    await choose({ 0: 'Strongly dislike', 1: 'Dislike', 2: 'Unsure', 3: 'Like', 4: 'Strongly like' }[special[position] ?? 3])
    await press('Next')
  }
}

/** Answers all thirty activities, then skips the questions with Finish now and presses Finish. */
async function answerAll(special = {}) {
  await answerActivities(special)
  await userEvent.click(await screen.findByRole('button', { name: 'Finish now' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Finish' }))
}

const toTheLead = async () => {
  await userEvent.click(await screen.findByRole('button', { name: 'Start' }))
  await answerActivities()
  await screen.findByText('Part 2: a few questions.')
}

/** From the lead, answers both questions by their first choice and reaches the say-back. */
const toTheSayBack = async () => {
  await toTheLead()
  await press('Continue')
  await screen.findByText(QUESTIONS[0].text)
  await choose(QUESTIONS[0].choices[0])
  await press('Next')
  await screen.findByText(QUESTIONS[1].text)
  await choose(QUESTIONS[1].choices[1])
  await press('Next')
  await screen.findByText(SAYBACK_LEAD)
}

describe('the interest check screen: part 1 (Decision 83(d), (g)(2); Decision 95(g))', () => {
  it("shows the introduction word for word with Start and Not now, and the licence's attribution at the foot", async () => {
    open({})

    expect(await screen.findByRole('heading', { level: 1, name: 'Interest check' })).toBeInTheDocument()
    for (const paragraph of INTRO_PARAGRAPHS) {
      expect(screen.getByText(paragraph)).toBeInTheDocument()
    }
    // Decision 95(g): the questions are the model's and not a test, their answers are sent to it and not kept, and only kept lines are
    expect(INTRO_PARAGRAPHS[0]).toContain('up to 8 short questions')
    expect(INTRO_PARAGRAPHS[1]).toContain('has not been tested with students in Kenya')
    expect(INTRO_PARAGRAPHS[1]).toContain('written for you by the language model: they help you say what you enjoy, and they are not a test')
    expect(INTRO_PARAGRAPHS[2]).toContain('sent to the language model as you go, with your profile and your six kinds of interest but never your name, and are not kept')
    expect(INTRO_PARAGRAPHS[2]).toContain('only the lines you choose to keep, not your answer to any activity or question')
    expect(screen.getByRole('button', { name: 'Start' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Not now' })).toBeInTheDocument()
    // the attribution is the server's text, whole, with only the licence's name made a link to the licence the server named
    const attribution = screen.getByText(/This page includes information from the O\*NET Career Exploration Tools/)
    expect(attribution.textContent).toBe(ATTRIBUTION)
    expect(screen.getByRole('link', { name: 'CC BY-ND 4.0' })).toHaveAttribute('href', 'https://licence.example.test/by-nd')
    // nothing is asked of the student before they press Start
    expect(screen.queryByText('Activity number 1')).not.toBeInTheDocument()
  })

  it('clears a chosen activity answer on a second tap, by touch or by the keyboard, and Next waits again', async () => {
    open({})
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))
    await screen.findByText('Activity number 1')

    await choose('Like')
    expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled()
    await choose('Like')
    expect(screen.getByRole('radio', { name: 'Like' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()

    // the keyboard: focus the choice and press Space to choose it, and Space again to clear it
    screen.getByRole('radio', { name: 'Dislike' }).focus()
    await userEvent.keyboard(' ')
    expect(screen.getByRole('radio', { name: 'Dislike' })).toBeChecked()
    await userEvent.keyboard(' ')
    expect(screen.getByRole('radio', { name: 'Dislike' })).not.toBeChecked()
    expect(screen.getByText(CLEAR_HINT)).toBeInTheDocument()
  })

  it('shows one activity at a time with its position out of 30, and Back keeps the answer given', async () => {
    open({})
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))

    expect(await screen.findByText('1 of 30')).toBeInTheDocument()
    expect(screen.getByText('Activity number 1')).toBeInTheDocument()
    expect(screen.queryByText('Activity number 2')).not.toBeInTheDocument()
    expect(screen.getAllByRole('radio').map((radio) => radio.closest('label').textContent)).toEqual([
      'Strongly dislike', 'Dislike', 'Unsure', 'Like', 'Strongly like',
    ])
    // Back is not available on the first activity, and Next waits for an answer
    expect(screen.getByRole('button', { name: 'Back' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()

    await choose('Strongly like')
    await press('Next')
    expect(await screen.findByText('2 of 30')).toBeInTheDocument()
    expect(screen.getByText('Activity number 2')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Strongly like' })).not.toBeChecked()

    await press('Back')
    expect(await screen.findByText('1 of 30')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Strongly like' })).toBeChecked()
  })

  it('sends the thirty choices in the order shown when Finish is pressed, and goes to the Recommendations', async () => {
    open({ 'PUT /api/interests': SAVED })
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))

    await answerAll({ 1: 4, 2: 0, 30: 1 })

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/recommendations'))
    const sent = api.bodyOf('PUT /api/interests')
    expect(sent.answers).toHaveLength(30)
    expect(sent.answers[0]).toBe(4)
    expect(sent.answers[1]).toBe(0)
    expect(sent.answers[2]).toBe(3)
    expect(sent.answers[29]).toBe(1)
    // the questions were skipped: no lines are sent, so any the student kept before stay, and the pilot box was never offered
    expect(sent).toEqual({ answers: sent.answers, pilot: false })
  }, 60_000)

  it('says a level profile points nowhere, saves nothing and offers to take it again', async () => {
    open({ 'PUT /api/interests': reply(200, { saved: false, result: null }) })
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))

    await answerAll()

    expect(await screen.findByText(FLAT)).toBeInTheDocument()
    expect(screen.getByTestId('where')).toHaveTextContent('/interests')
    expect(api.count('PUT /api/interests')).toBe(1)

    await press('Take it again')
    expect(await screen.findByText('1 of 30')).toBeInTheDocument()
  }, 60_000)
})

describe('part 2: the questions and the say-back (Decision 95(a), (b))', () => {
  it('opens with the lead and Back, Finish now and Continue, asks nothing before Continue, then sends the thirty answers', async () => {
    open({ 'POST /api/interests/questions': asker() })
    await toTheLead()

    expect(screen.getByText(PART2_LEAD)).toBeInTheDocument()
    for (const name of ['Back', 'Finish now', 'Continue']) {
      expect(screen.getByRole('button', { name })).toBeInTheDocument()
    }
    expect(api.count('POST /api/interests/questions')).toBe(0)

    await press('Continue')

    expect(await screen.findByText(QUESTIONS[0].text)).toBeInTheDocument()
    const sent = api.bodyOf('POST /api/interests/questions')
    expect(sent.answers).toHaveLength(30)
    expect(sent).toMatchObject({ asked: [], finish: false })
  }, 60_000)

  it('shows a question with its progress line, its choices and a box for own words, and Next waits for one of them', async () => {
    open({ 'POST /api/interests/questions': asker() })
    await toTheLead()
    await press('Continue')

    expect(await screen.findByText('Question 1 of up to 8')).toBeInTheDocument()
    expect(screen.getAllByRole('radio').map((radio) => radio.closest('label').textContent)).toEqual(QUESTIONS[0].choices)
    expect(screen.getByRole('textbox', { name: 'Or say it in your own words (optional)' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()

    await userEvent.type(screen.getByRole('textbox', { name: /own words/ }), 'Fixing things that break')
    expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled()
    await press('Next')

    expect(await screen.findByText(QUESTIONS[1].text)).toBeInTheDocument()
    // the answer goes back with its question and choices, in the student's own words with no choice
    expect(JSON.parse(api.fetchMock.mock.calls.filter(([url]) => url === '/api/interests/questions')[1][1].body).asked).toEqual([
      { question: QUESTIONS[0].text, choices: QUESTIONS[0].choices, choice: null, ownWords: 'Fixing things that break' },
    ])
  }, 60_000)

  it('clears a chosen answer on a second tap in Part 2, so the student can answer only in their own words', async () => {
    open({ 'POST /api/interests/questions': asker() })
    await toTheLead()
    await press('Continue')
    await screen.findByText(QUESTIONS[0].text)

    await choose(QUESTIONS[0].choices[1])
    expect(screen.getByRole('radio', { name: QUESTIONS[0].choices[1] })).toBeChecked()
    await choose(QUESTIONS[0].choices[1])
    expect(screen.getByRole('radio', { name: QUESTIONS[0].choices[1] })).not.toBeChecked()
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()
    expect(screen.getByRole('group', { name: QUESTIONS[0].text })).toHaveAccessibleDescription(CLEAR_HINT)

    await userEvent.type(screen.getByRole('textbox', { name: /own words/ }), 'Something with my hands')
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    expect(JSON.parse(api.fetchMock.mock.calls.filter(([url]) => url === '/api/interests/questions')[1][1].body).asked).toEqual([
      { question: QUESTIONS[0].text, choices: QUESTIONS[0].choices, choice: null, ownWords: 'Something with my hands' },
    ])
  }, 60_000)

  it('says back each line with the questions and answers it came from, and keeps nothing until the student presses Keep', async () => {
    open({ 'POST /api/interests/questions': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()

    expect(screen.getByRole('heading', { name: 'Here is what I learned' })).toBeInTheDocument()
    const items = screen.getAllByRole('listitem').filter((item) => item.querySelector('p.font-semibold'))
    expect(items.map((item) => item.querySelector('p.font-semibold').textContent)).toEqual(FACETS.map((facet) => facet.text))
    // the second line came from both questions, each shown with the answer the student gave
    expect(items[1]).toHaveTextContent(`${QUESTIONS[0].text} ${QUESTIONS[0].choices[0]}`)
    expect(items[1]).toHaveTextContent(`${QUESTIONS[1].text} ${QUESTIONS[1].choices[1]}`)

    // keep the first, drop the third, leave the second undecided
    await userEvent.click(within(items[0]).getByRole('button', { name: 'Keep' }))
    await userEvent.click(within(items[2]).getByRole('button', { name: 'Drop' }))
    await press('Continue')
    await press('Finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    // Decision 102(a): a line kept in the model's words carries the model's direction and strength
    expect(api.bodyOf('PUT /api/interests').facets).toEqual([
      { text: FACETS[0].text, edited: false, direction: 'for', strength: 'strong' },
    ])
  }, 60_000)

  it('keeps an edited line as the student wrote it, marked as edited', async () => {
    open({ 'POST /api/interests/questions': asker(), 'PUT /api/interests': SAVED })
    await toTheSayBack()
    const second = screen.getAllByRole('listitem').filter((item) => item.querySelector('p.font-semibold'))[1]

    await userEvent.click(within(second).getByRole('button', { name: 'Edit' }))
    const box = screen.getByRole('textbox', { name: 'Your version of this line' })
    await userEvent.clear(box)
    await userEvent.type(box, 'Likes quiet work with data')
    await press('Keep this version')
    await press('Continue')
    await press('Finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    // an edited line is sent without the model's label, which may no longer fit the student's words
    const sent = api.bodyOf('PUT /api/interests').facets
    expect(sent).toEqual([{ text: 'Likes quiet work with data', edited: true }])
    expect(sent[0]).not.toHaveProperty('direction')
  }, 60_000)

  it('asks for the say-back at Finish now once a question is answered, and skips the questions before any', async () => {
    open({ 'POST /api/interests/questions': asker(), 'PUT /api/interests': SAVED })
    await toTheLead()
    await press('Continue')
    await screen.findByText(QUESTIONS[0].text)
    await choose(QUESTIONS[0].choices[1])
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)

    await press('Finish now')

    expect(await screen.findByText(SAYBACK_LEAD)).toBeInTheDocument()
    expect(JSON.parse(api.fetchMock.mock.calls.filter(([url]) => url === '/api/interests/questions').at(-1)[1].body)).toMatchObject({
      finish: true,
      asked: [{ question: QUESTIONS[0].text, choice: 1, ownWords: null }],
    })
  }, 60_000)

  it('goes back from a question to the one before with its answer, and from the first to the lead', async () => {
    open({ 'POST /api/interests/questions': asker() })
    await toTheLead()
    await press('Continue')
    await screen.findByText(QUESTIONS[0].text)
    await choose(QUESTIONS[0].choices[1])
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)

    await press('Back')
    expect(await screen.findByText(QUESTIONS[0].text)).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: QUESTIONS[0].choices[1] })).toBeChecked()

    await press('Back')
    expect(await screen.findByText(PART2_LEAD)).toBeInTheDocument()
  }, 60_000)

  it('offers Try again when a question cannot be had, and still lets the student finish without the questions', async () => {
    let calls = 0
    open({
      'POST /api/interests/questions': () => {
        calls += 1
        return calls === 1 ? reply(503, { status: 503, detail: 'The assistant is unavailable.' }) : reply(200, { next: 'question', question: QUESTIONS[0] })
      },
      'PUT /api/interests': SAVED,
    })
    await toTheLead()
    await press('Continue')

    expect(await screen.findByText(QUESTIONS_UNAVAILABLE)).toBeInTheDocument()
    await press('Try again')
    expect(await screen.findByText(QUESTIONS[0].text)).toBeInTheDocument()
  }, 60_000)

  it('says when there was nothing to say back, and then saves no lines', async () => {
    open({ 'POST /api/interests/questions': asker({ facets: [] }), 'PUT /api/interests': SAVED })
    await toTheLead()
    await press('Continue')
    await screen.findByText(QUESTIONS[0].text)
    await choose(QUESTIONS[0].choices[0])
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)
    await press('Finish now')

    expect(await screen.findByText(NO_FACETS)).toBeInTheDocument()
    await press('Finish')
    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests')).not.toHaveProperty('facets')
  }, 60_000)

  it("shows the platform's fixed message when an answer suggests distress, and saves no lines", async () => {
    const MESSAGE = "I'm really sorry you're feeling this way, and I'm glad you said so."
    open({ 'POST /api/interests/questions': reply(200, { next: 'distress', message: MESSAGE }), 'PUT /api/interests': SAVED })
    await toTheLead()
    await press('Continue')

    expect(await screen.findByRole('alert')).toHaveTextContent(MESSAGE)
    await press('Continue')
    await press('Finish')
    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests')).not.toHaveProperty('facets')
  }, 60_000)

  it('saves nothing when the student leaves in the middle of the questions', async () => {
    const view = open({ 'POST /api/interests/questions': asker() })
    await toTheLead()
    await press('Continue')
    await screen.findByText(QUESTIONS[0].text)
    await choose(QUESTIONS[0].choices[0])
    await press('Next')
    await screen.findByText(QUESTIONS[1].text)

    view.unmount()

    expect(api.calls.filter((call) => call.startsWith('PUT') || call.startsWith('DELETE'))).toEqual([])
  }, 60_000)

  it('saves nothing when the student leaves before the end of the activities', async () => {
    const view = open({})
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))
    for (let position = 1; position <= 7; position++) {
      await choose('Like')
      await press('Next')
    }
    expect(await screen.findByText('8 of 30')).toBeInTheDocument()

    view.unmount()

    expect(api.calls.filter((call) => call.startsWith('PUT') || call.startsWith('POST') || call.startsWith('DELETE'))).toEqual([])
  })
})

describe('the pilot box (Decision 89(e)(5))', () => {
  const PILOT = 'Add my answers to the 30 activities, without my name or email, to the Strathmore pilot of this check. Once added they cannot be withdrawn, because they cannot be linked to me.'

  it('is not offered while the pilot setting is off', async () => {
    open({})
    await toTheLead()
    await press('Finish now')

    expect(await screen.findByRole('button', { name: 'Finish' })).toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByText(PILOT)).not.toBeInTheDocument()
  }, 60_000)

  it('is offered, unticked, above Finish while the setting is on, and sends the tick only when it is ticked', async () => {
    open({ 'PUT /api/interests': [SAVED, SAVED] }, undefined, { ...CHECK, pilotEnabled: true })
    await toTheLead()
    await press('Finish now')

    const box = await screen.findByRole('checkbox', { name: PILOT })
    expect(box).not.toBeChecked()
    expect(box.compareDocumentPosition(screen.getByRole('button', { name: 'Finish' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    await userEvent.click(box)
    expect(box).toBeChecked()
    await press('Finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').pilot).toBe(true)
  }, 60_000)

  it('sends pilot false when the box is left unticked', async () => {
    open({ 'PUT /api/interests': SAVED }, undefined, { ...CHECK, pilotEnabled: true })
    await toTheLead()
    await press('Finish now')
    await press('Finish')

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').pilot).toBe(false)
  }, 60_000)
})

describe('leaving the check from or to a conversation (Decision 83(d))', () => {
  it('goes where it was opened from after Not now, and sends nothing', async () => {
    // the Profile screen loads when the student gets there, which is not what this test is about
    open({ 'GET /api/profile': reply(200, {}) }, { back: '/profile', done: '/profile' })
    await userEvent.click(await screen.findByRole('button', { name: 'Not now' }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/profile'))
    expect(api.calls.filter((call) => call.startsWith('PUT') || call.startsWith('POST'))).toEqual([])
  })

  it('tells the conversation it was opened from, and returns to it, after a finished check', async () => {
    open(
      {
        'PUT /api/interests': SAVED,
        'POST /api/conversations/12/interest-check': reply(200, { messageId: 9, sender: 'ASSISTANT', content: 'Thank you.' }),
        'GET /api/conversations': reply(200, []),
        'GET /api/conversations/12/messages': reply(200, []),
      },
      { conversationId: 12, back: '/guidance/12', done: '/guidance/12' },
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))

    await answerAll()

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/guidance/12'))
    expect(api.bodyOf('POST /api/conversations/12/interest-check')).toEqual({ outcome: 'done' })
  }, 60_000)

  it('tells the conversation the student declined on Not now, and returns to it', async () => {
    open(
      {
        'POST /api/conversations/12/interest-check': reply(200, { messageId: 9, sender: 'ASSISTANT', content: 'No problem.' }),
        'GET /api/conversations': reply(200, []),
        'GET /api/conversations/12/messages': reply(200, []),
      },
      { conversationId: 12, back: '/guidance/12', done: '/guidance/12' },
    )

    await userEvent.click(await screen.findByRole('button', { name: 'Not now' }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/guidance/12'))
    expect(api.bodyOf('POST /api/conversations/12/interest-check')).toEqual({ outcome: 'declined' })
    expect(api.count('PUT /api/interests')).toBe(0)
  })

  it('returns to the conversation even when the conversation could not be told', async () => {
    open(
      {
        'POST /api/conversations/12/interest-check': reply(409, { status: 409, detail: 'Nothing is waiting for the interest check.' }),
        'GET /api/conversations': reply(200, []),
        'GET /api/conversations/12/messages': reply(200, []),
      },
      { conversationId: 12 },
    )

    await userEvent.click(await screen.findByRole('button', { name: 'Not now' }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/guidance/12'))
  })
})
