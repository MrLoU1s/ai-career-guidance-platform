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
  items: Array.from({ length: 30 }, (_, i) => ({ position: i + 1, text: `Activity number ${i + 1}` })),
  answers: [
    { score: 0, label: 'Strongly dislike' },
    { score: 1, label: 'Dislike' },
    { score: 2, label: 'Unsure' },
    { score: 3, label: 'Like' },
    { score: 4, label: 'Strongly like' },
  ],
}

let api

function open(routes, state = undefined) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  // Where a finished check goes is the Recommendations screen, which asks for its lists when it opens: they are not what these tests
  // are about, so a student with no profile gets the server's own refusal.
  api = stubApi({
    'GET /api/interests/check': reply(200, CHECK),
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

/** Answers every activity "Like" (3) except those in `special`, by position (1-based), and presses Finish. */
async function answerAll(special = {}) {
  for (let position = 1; position <= 30; position++) {
    await screen.findByText(`Activity number ${position}`)
    await choose(
      { 0: 'Strongly dislike', 1: 'Dislike', 2: 'Unsure', 3: 'Like', 4: 'Strongly like' }[special[position] ?? 3],
    )
    await press(position === 30 ? 'Finish' : 'Next')
  }
}

describe('the interest check screen (Decision 83(d), (g)(2))', () => {
  it("shows the introduction word for word with Start and Not now, and the licence's attribution at the foot", async () => {
    open({})

    expect(await screen.findByRole('heading', { level: 1, name: 'Interest check' })).toBeInTheDocument()
    for (const paragraph of INTRO_PARAGRAPHS) {
      expect(screen.getByText(paragraph)).toBeInTheDocument()
    }
    expect(screen.getByText(INTRO_PARAGRAPHS[0])).toHaveTextContent(/^You'll see 30 work activities\. For each, say how much you would like doing it\./)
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
    open({ 'PUT /api/interests': reply(200, { saved: true, result: { takenAt: '2026-10-22T08:00:00Z', outOf: 20, scores: [] } }) })
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))

    await answerAll({ 1: 4, 2: 0, 30: 1 })

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/recommendations'))
    const sent = api.bodyOf('PUT /api/interests').answers
    expect(sent).toHaveLength(30)
    expect(sent[0]).toBe(4)
    expect(sent[1]).toBe(0)
    expect(sent[2]).toBe(3)
    expect(sent[29]).toBe(1)
  }, 60_000)

  it('saves nothing when the student leaves before the end', async () => {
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

  it('shows the reason a save failed, keeps the answers and lets the student finish again', async () => {
    open({
      'PUT /api/interests': [
        reply(503, { status: 503, detail: 'Your result could not be saved. Please try again.' }),
        reply(200, { saved: true, result: { takenAt: '2026-10-22T08:00:00Z', outOf: 20, scores: [] } }),
      ],
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Start' }))
    await answerAll()

    expect(await screen.findByText('Your result could not be saved. Please try again.')).toBeInTheDocument()
    expect(screen.getByText('30 of 30')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Like' })).toBeChecked()

    await press('Finish')
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/recommendations'))
    expect(api.count('PUT /api/interests')).toBe(2)
  }, 60_000)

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
        'PUT /api/interests': reply(200, { saved: true, result: { takenAt: '2026-10-22T08:00:00Z', outOf: 20, scores: [] } }),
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
