import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { PANEL_DELETE_WARNING, PANEL_EMPTY } from '../interestText.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

// The six scores as the server sends them (Decision 83(c)): out of 20, in O*NET's order, with the words of Decision 83(g)(3).
const RESULT = {
  takenAt: '2026-10-22T08:30:00Z',
  outOf: 20,
  scores: [
    { type: 'R', label: 'hands-on work with tools, machines, plants or animals (Realistic)', score: 4 },
    { type: 'I', label: 'investigating: studying and working out answers to problems (Investigative)', score: 19 },
    { type: 'A', label: 'creating: designing and expressing ideas (Artistic)', score: 7 },
    { type: 'S', label: 'helping: teaching, advising and caring for people (Social)', score: 9 },
    { type: 'E', label: 'leading and persuading: starting, managing and selling (Enterprising)', score: 5 },
    { type: 'C', label: 'organising information, records and procedures (Conventional)', score: 15 },
  ],
}

let api

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({ 'GET /api/profile': reply(200, {}), ...routes })
  return render(
    <MemoryRouter initialEntries={['/profile']}>
      <App />
      <Where />
    </MemoryRouter>,
  )
}

function Where() {
  const location = useLocation()
  return <span data-testid="where">{`${location.pathname} ${JSON.stringify(location.state)}`}</span>
}

afterEach(() => {
  expect(api.unexpected, 'the screen asked for nothing it should not').toEqual([])
})

const panel = () => screen.findByRole('region', { name: 'Your interest check' })

describe('the interest check on the Profile screen (Decision 83(c), (g)(2))', () => {
  it('invites a student who has not taken the check to take it', async () => {
    open({
      'GET /api/interests': reply(204),
      'GET /api/interests/check': reply(200, { instrument: 'mini-ip', attribution: 'Attribution.', licenceUrl: 'https://a.test', items: [], answers: [] }),
    })

    const section = await panel()
    expect(await within(section).findByText(PANEL_EMPTY)).toBeInTheDocument()
    await userEvent.click(within(section).getByRole('link', { name: 'Take the interest check' }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/interests'))
    // it comes back to the Profile screen, whether finished or not
    expect(screen.getByTestId('where')).toHaveTextContent('"back":"/profile","done":"/profile"')
  })

  it('shows the six scores out of 20 and the day they were taken, and a link to take the check again', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })

    const section = await panel()
    expect(await within(section).findByText('Taken on 22 October 2026')).toBeInTheDocument()
    const rows = within(section).getAllByRole('listitem').map((row) => row.textContent)
    expect(rows).toEqual([
      'hands-on work with tools, machines, plants or animals (Realistic)4 of 20',
      'investigating: studying and working out answers to problems (Investigative)19 of 20',
      'creating: designing and expressing ideas (Artistic)7 of 20',
      'helping: teaching, advising and caring for people (Social)9 of 20',
      'leading and persuading: starting, managing and selling (Enterprising)5 of 20',
      'organising information, records and procedures (Conventional)15 of 20',
    ])
    expect(within(section).getByRole('link', { name: 'Take it again' })).toHaveAttribute('href', '/interests')
  })

  it('shows the tasks answered Yes and No under the six scores, and leaves Not sure out (Decision 89(d))', async () => {
    open({
      'GET /api/interests': reply(200, {
        ...RESULT,
        tasks: {
          yes: [{ cardId: 'TC2543', text: 'Developing end-to-end lifecycle of a cloud environment' }],
          no: [
            { cardId: 'TC2611', text: 'Accepting briefs and pleading in the higher court' },
            { cardId: 'TC1330', text: 'Overseeing the security of ICT systems' },
          ],
        },
      }),
    })

    const section = await panel()
    const yes = await within(section).findByRole('list', { name: 'Tasks you said you would enjoy' })
    const no = within(section).getByRole('list', { name: 'Tasks you said you would not enjoy' })

    expect(within(yes).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Developing end-to-end lifecycle of a cloud environment',
    ])
    expect(within(no).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Accepting briefs and pleading in the higher court',
      'Overseeing the security of ICT systems',
    ])
  })

  it('shows no heading for an answer the student never gave', async () => {
    open({ 'GET /api/interests': reply(200, { ...RESULT, tasks: { yes: [], no: [] } }) })

    const section = await panel()
    await within(section).findByText('Taken on 22 October 2026')

    expect(within(section).queryByText('Tasks you said you would enjoy')).not.toBeInTheDocument()
    expect(within(section).queryByText('Tasks you said you would not enjoy')).not.toBeInTheDocument()
  })

  it('says that deleting deletes the answers to the tasks too (Decision 89(d))', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })
    const section = await panel()
    await userEvent.click(await within(section).findByRole('button', { name: 'Delete my interest check result' }))

    expect(within(section).getByText(PANEL_DELETE_WARNING)).toHaveTextContent('your answers to the tasks')
  })

  it('deletes the result only after a second press on the panel, and then shows none', async () => {
    let held = RESULT
    open({
      'GET /api/interests': () => (held === null ? reply(204) : reply(200, held)),
      'DELETE /api/interests': () => {
        held = null
        return reply(204)
      },
    })
    const section = await panel()
    await userEvent.click(await within(section).findByRole('button', { name: 'Delete my interest check result' }))

    // asked once more, and nothing is deleted yet
    expect(within(section).getByText(PANEL_DELETE_WARNING)).toBeInTheDocument()
    expect(api.count('DELETE /api/interests')).toBe(0)

    await userEvent.click(within(section).getByRole('button', { name: 'Delete the result' }))

    expect(await within(section).findByText(PANEL_EMPTY)).toBeInTheDocument()
    expect(api.count('DELETE /api/interests')).toBe(1)
  })

  it('keeps the result when the student presses Keep it', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })
    const section = await panel()
    await userEvent.click(await within(section).findByRole('button', { name: 'Delete my interest check result' }))

    await userEvent.click(within(section).getByRole('button', { name: 'Keep it' }))

    expect(within(section).queryByText(PANEL_DELETE_WARNING)).not.toBeInTheDocument()
    expect(within(section).getByText('Taken on 22 October 2026')).toBeInTheDocument()
    expect(api.count('DELETE /api/interests')).toBe(0)
  })

  it("shows the server's words when the result cannot be read, or cannot be deleted", async () => {
    open({
      'GET /api/interests': reply(200, RESULT),
      'DELETE /api/interests': reply(503, { status: 503, detail: 'The result could not be deleted. Please try again.' }),
    })
    const section = await panel()
    await userEvent.click(await within(section).findByRole('button', { name: 'Delete my interest check result' }))
    await userEvent.click(within(section).getByRole('button', { name: 'Delete the result' }))

    expect(await within(section).findByText('The result could not be deleted. Please try again.')).toBeInTheDocument()
    // and the result is still there
    expect(within(section).getByText('Taken on 22 October 2026')).toBeInTheDocument()
  })
})
