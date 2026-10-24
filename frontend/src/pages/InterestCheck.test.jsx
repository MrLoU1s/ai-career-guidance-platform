import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { FLAT, INTRO_PARAGRAPHS } from '../interestText.js'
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

// Three task cards and then a title card for the second, as the server's rule might choose them (Decision 89(b)); the server's
// choosing is tested on the backend, so this stands in for it: it answers from how many cards the client says it has had answered.
const TASKS = [
  { id: 'TC2511', text: 'Designing, developing and integrating computer code with other specialized inputs' },
  { id: 'TC2543', text: 'Developing end-to-end lifecycle of a cloud environment' },
  { id: 'TC2611', text: 'Accepting briefs and pleading in the higher court' },
]
const TITLE = {
  unitGroup: '2543',
  careers: [
    { careerId: 'C088', title: 'Cloud Architect' },
    { careerId: 'C093', title: 'Cloud Engineer' },
    { careerId: 'C089', title: 'Cloud Security Analyst' },
  ],
}
const deck = ({ title = false } = {}) => (init) => {
  const sent = JSON.parse(init.body)
  if (sent.finish) {
    return reply(200, { next: 'done' })
  }
  if (sent.cards.length < TASKS.length) {
    return reply(200, { next: 'task', card: TASKS[sent.cards.length] })
  }
  if (title && sent.titles.length === 0) {
    return reply(200, { next: 'title', title: TITLE })
  }
  return reply(200, { next: 'done' })
}

let api

function open(routes, state = undefined, check = CHECK) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  // Where a finished check goes is the Recommendations screen, which asks for its lists when it opens: they are not what these tests
  // are about, so a student with no profile gets the server's own refusal.
  api = stubApi({
    'GET /api/interests/check': reply(200, check),
    'POST /api/recommendations': reply(409, { status: 409, detail: 'Recommendations need your programme and at least one skill.' }),
    // unless a test says otherwise the server has no cards to show
    'POST /api/interests/cards': reply(200, { next: 'done' }),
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

/** Answers all thirty activities, then (the server having no cards) presses Finish. */
async function answerAll(special = {}) {
  await answerActivities(special)
  await userEvent.click(await screen.findByRole('button', { name: 'Finish' }))
}

const toTheLead = async () => {
  await userEvent.click(await screen.findByRole('button', { name: 'Start' }))
  await answerActivities()
  await screen.findByText('Part 2: tasks.')
}

describe('the interest check screen: part 1 (Decision 83(d), (g)(2); Decision 89(e)(1))', () => {
  it("shows the introduction word for word with Start and Not now, and the licence's attribution at the foot", async () => {
    open({})

    expect(await screen.findByRole('heading', { level: 1, name: 'Interest check' })).toBeInTheDocument()
    for (const paragraph of INTRO_PARAGRAPHS) {
      expect(screen.getByText(paragraph)).toBeInTheDocument()
    }
    // Decision 89(e)(1): paragraphs 1 and 3 as the decision words them, paragraph 2 unchanged
    expect(INTRO_PARAGRAPHS).toEqual([
      "You'll see 30 work activities. For each, say how much you would like doing it. Then you'll see up to 8 tasks from careers your answers point to, and say whether you would enjoy each. It takes about seven minutes. There are no right or wrong answers, and you don't need training or experience: think only about whether you would enjoy it.",
      'Your answers are added up into six kinds of work interest. The result is a starting point for exploring, not a test of ability, and it decides nothing for you. It was developed in the United States and has not been tested with students in Kenya.',
      'If you finish, we keep your six scores, your answers to the tasks and the date, not your answers to each of the 30 activities, so we can list careers linked to your interests. You can see or delete them on your Profile screen, and they are erased if you delete your account.',
    ])
    expect(screen.getByRole('button', { name: 'Start' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Not now' })).toBeInTheDocument()
    // the attribution is the server's text, whole, with only the licence's name made a link to the licence the server named
    const attribution = screen.getByText(/This page includes information from the O\*NET Career Exploration Tools/)
    expect(attribution.textContent).toBe(ATTRIBUTION)
    expect(screen.getByRole('link', { name: 'CC BY-ND 4.0' })).toHaveAttribute('href', 'https://licence.example.test/by-nd')
    // nothing is asked of the student before they press Start
    expect(screen.queryByText('Activity number 1')).not.toBeInTheDocument()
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
    // no card was shown: none is sent, and the pilot box was never offered
    expect(sent).toMatchObject({ cards: [], titles: [], pilot: false })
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

describe('part 2: the task cards (Decision 89(e)(2) to (5))', () => {
  it("opens with the lead word for word and the Back, Finish now and Continue buttons, and sends the thirty answers to ask for the first card", async () => {
    open({ 'POST /api/interests/cards': deck() })

    await toTheLead()

    expect(screen.getByText('Part 2: tasks.')).toHaveTextContent(/^Part 2: tasks\.$/)
    expect(screen.getByText('Part 2: tasks.').closest('p')).toHaveTextContent(
      'Part 2: tasks. These tasks come from the Kenya Standard Classification of Occupations (KeSCO-2022), for careers your answers point to. For each, say whether you would enjoy doing it. Your answers change the order of the careers linked to your interests; they do not change your six scores.',
    )
    for (const name of ['Back', 'Finish now', 'Continue']) {
      expect(screen.getByRole('button', { name })).toBeInTheDocument()
    }
    expect(api.count('POST /api/interests/cards')).toBe(1)
    expect(api.bodyOf('POST /api/interests/cards')).toEqual({ answers: Array(30).fill(3), cards: [], titles: [], finish: false })
    // nothing is saved yet
    expect(api.count('PUT /api/interests')).toBe(0)
  }, 60_000)

  it('shows a card with its question, its words, three answers, the progress line, Back and Finish now', async () => {
    open({ 'POST /api/interests/cards': deck() })
    await toTheLead()

    await press('Continue')

    expect(await screen.findByText('Would you enjoy this?')).toBeInTheDocument()
    expect(screen.getByText(TASKS[0].text)).toBeInTheDocument()
    expect(screen.getByText('Task 1 of up to 8')).toBeInTheDocument()
    expect(['Yes', 'Not sure', 'No', 'Back', 'Finish now'].map((name) => screen.getByRole('button', { name }))).toHaveLength(5)
  }, 60_000)

  it('sends each answer with the cards answered so far and shows the card the server chooses next', async () => {
    open({ 'POST /api/interests/cards': deck() })
    await toTheLead()
    await press('Continue')

    await userEvent.click(await screen.findByRole('button', { name: 'Yes' }))
    expect(await screen.findByText(TASKS[1].text)).toBeInTheDocument()
    expect(screen.getByText('Task 2 of up to 8')).toBeInTheDocument()
    await press('Not sure')
    expect(await screen.findByText(TASKS[2].text)).toBeInTheDocument()

    expect(api.bodyOf('POST /api/interests/cards', 2)).toMatchObject({
      cards: [{ id: 'TC2511', answer: 1 }, { id: 'TC2543', answer: 0 }],
      titles: [],
      finish: false,
    })
  }, 60_000)

  it('shows the title card word for word with the careers as tick-boxes, and sends the ticks when Continue is pressed', async () => {
    open({ 'POST /api/interests/cards': deck({ title: true }) })
    await toTheLead()
    await press('Continue')
    for (const name of ['Yes', 'Yes', 'No']) {
      await userEvent.click(await screen.findByRole('button', { name }))
    }

    expect(
      await screen.findByText('You said yes to work that KeSCO-2022 lists for several careers here. Which would you like to see in your list?'),
    ).toBeInTheDocument()
    expect(screen.getAllByRole('checkbox').map((box) => box.closest('label').textContent)).toEqual([
      'Cloud Architect', 'Cloud Engineer', 'Cloud Security Analyst',
    ])
    await userEvent.click(screen.getByRole('checkbox', { name: 'Cloud Engineer' }))
    await press('Continue')

    expect(await screen.findByRole('button', { name: 'Finish' })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/interests/cards', 4).titles).toEqual([{ unitGroup: '2543', careers: ['C093'] }])
  }, 60_000)

  it('sends the answers, the cards and the ticks together when Finish is pressed, and nothing sooner', async () => {
    open({ 'POST /api/interests/cards': deck({ title: true }), 'PUT /api/interests': SAVED })
    await toTheLead()
    await press('Continue')
    for (const name of ['Yes', 'Not sure', 'No']) {
      await userEvent.click(await screen.findByRole('button', { name }))
    }
    await userEvent.click(await screen.findByRole('checkbox', { name: 'Cloud Architect' }))
    await press('Continue')
    expect(api.count('PUT /api/interests')).toBe(0)

    await userEvent.click(await screen.findByRole('button', { name: 'Finish' }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/recommendations'))
    expect(api.bodyOf('PUT /api/interests')).toEqual({
      answers: Array(30).fill(3),
      cards: [{ id: 'TC2511', answer: 1 }, { id: 'TC2543', answer: 0 }, { id: 'TC2611', answer: -1 }],
      titles: [{ unitGroup: '2543', careers: ['C088'] }],
      pilot: false,
    })
  }, 60_000)

  it('goes back across both parts: card to card, the first card to the lead, the lead to the thirtieth activity, keeping the answers', async () => {
    open({ 'POST /api/interests/cards': deck() })
    await toTheLead()
    await press('Continue')
    await userEvent.click(await screen.findByRole('button', { name: 'Yes' }))
    expect(await screen.findByText('Task 2 of up to 8')).toBeInTheDocument()

    await press('Back')
    // the first card again, with the answer given still marked
    expect(await screen.findByText('Task 1 of up to 8')).toBeInTheDocument()
    expect(screen.getByText(TASKS[0].text)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Yes' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('button', { name: 'No' })).toHaveAttribute('aria-pressed', 'false')

    await press('Back')
    expect(await screen.findByText('Part 2: tasks.')).toBeInTheDocument()

    await press('Back')
    expect(await screen.findByText('30 of 30')).toBeInTheDocument()
    expect(screen.getByText('Activity number 30')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Like' })).toBeChecked()
    // and forward again to the same card
    await press('Next')
    expect(await screen.findByText('Part 2: tasks.')).toBeInTheDocument()
    expect(api.count('PUT /api/interests')).toBe(0)
  }, 60_000)

  it('takes a card back out of what is sent when the student goes back to it', async () => {
    open({ 'POST /api/interests/cards': deck(), 'PUT /api/interests': SAVED })
    await toTheLead()
    await press('Continue')
    await userEvent.click(await screen.findByRole('button', { name: 'Yes' }))
    await screen.findByText('Task 2 of up to 8')
    await press('Back')
    await screen.findByText('Task 1 of up to 8')

    // the student changes the first answer to No
    await userEvent.click(screen.getByRole('button', { name: 'No' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Not sure' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Yes' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Finish' }))

    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').cards).toEqual([
      { id: 'TC2511', answer: -1 }, { id: 'TC2543', answer: 0 }, { id: 'TC2611', answer: 1 },
    ])
  }, 60_000)

  it('ends the cards at Finish now, also before the first, and sends only the cards answered', async () => {
    open({ 'POST /api/interests/cards': deck(), 'PUT /api/interests': SAVED })
    await toTheLead()
    await press('Continue')
    await userEvent.click(await screen.findByRole('button', { name: 'Yes' }))
    await screen.findByText('Task 2 of up to 8')

    await press('Finish now')

    expect(await screen.findByRole('button', { name: 'Finish' })).toBeInTheDocument()
    expect(screen.queryByText(TASKS[1].text)).not.toBeInTheDocument()
    expect(api.bodyOf('POST /api/interests/cards', 2)).toMatchObject({ cards: [{ id: 'TC2511', answer: 1 }], finish: true })
    await press('Finish')
    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').cards).toEqual([{ id: 'TC2511', answer: 1 }])
  }, 60_000)

  it('ends the cards at Finish now on the lead, before the first card, and Back from there brings the lead back', async () => {
    open({ 'POST /api/interests/cards': deck(), 'PUT /api/interests': SAVED })
    await toTheLead()

    await press('Finish now')

    expect(await screen.findByRole('button', { name: 'Finish' })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/interests/cards', 1)).toMatchObject({ cards: [], finish: true })
    await press('Back')
    expect(await screen.findByText('Part 2: tasks.')).toBeInTheDocument()
    await press('Finish now')
    await press('Finish')
    await waitFor(() => expect(api.count('PUT /api/interests')).toBe(1))
    expect(api.bodyOf('PUT /api/interests').cards).toEqual([])
  }, 60_000)

  it('shows the reason a card could not be chosen, and stays on the thirtieth activity', async () => {
    open({
      'POST /api/interests/cards': [
        reply(503, { status: 503, detail: 'The next task could not be chosen. Please try again.' }),
        deck()({ body: JSON.stringify({ cards: [], titles: [], finish: false }) }),
      ],
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))

    await answerActivities()

    expect(await screen.findByText('The next task could not be chosen. Please try again.')).toBeInTheDocument()
    expect(screen.getByText('30 of 30')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Like' })).toBeChecked()
    await press('Next')
    expect(await screen.findByText('Part 2: tasks.')).toBeInTheDocument()
  }, 60_000)

  it('shows the reason a save failed, keeps the answers and the cards and lets the student finish again', async () => {
    open({
      'POST /api/interests/cards': deck(),
      'PUT /api/interests': [reply(503, { status: 503, detail: 'Your result could not be saved. Please try again.' }), SAVED],
    })
    await toTheLead()
    await press('Continue')
    for (const name of ['Yes', 'No', 'Not sure']) {
      await userEvent.click(await screen.findByRole('button', { name }))
    }
    await userEvent.click(await screen.findByRole('button', { name: 'Finish' }))

    expect(await screen.findByText('Your result could not be saved. Please try again.')).toBeInTheDocument()
    await press('Finish')
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/recommendations'))
    expect(api.count('PUT /api/interests')).toBe(2)
    expect(api.bodyOf('PUT /api/interests', 1).cards).toHaveLength(3)
  }, 60_000)

  it('saves nothing when the student leaves in the middle of the cards', async () => {
    const view = open({ 'POST /api/interests/cards': deck() })
    await toTheLead()
    await press('Continue')
    await userEvent.click(await screen.findByRole('button', { name: 'Yes' }))
    expect(await screen.findByText('Task 2 of up to 8')).toBeInTheDocument()

    view.unmount()

    // choosing a card stores nothing on the server; no save or delete was made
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
  const PILOT = 'Add my answers, without my name or email, to the Strathmore pilot of this check. Once added they cannot be withdrawn, because they cannot be linked to me.'

  it('is not offered while the pilot setting is off', async () => {
    open({ 'POST /api/interests/cards': deck() })
    await toTheLead()
    await press('Finish now')

    expect(await screen.findByRole('button', { name: 'Finish' })).toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByText(PILOT)).not.toBeInTheDocument()
  }, 60_000)

  it('is offered, unticked, above Finish while the setting is on, and sends the tick only when it is ticked', async () => {
    open({ 'POST /api/interests/cards': deck(), 'PUT /api/interests': [SAVED, SAVED] }, undefined, { ...CHECK, pilotEnabled: true })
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
    open({ 'POST /api/interests/cards': deck(), 'PUT /api/interests': SAVED }, undefined, { ...CHECK, pilotEnabled: true })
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
