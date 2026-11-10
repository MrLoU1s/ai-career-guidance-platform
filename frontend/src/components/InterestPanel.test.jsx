import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import {
  PANEL_DELETE_TITLE,
  PANEL_DELETE_WARNING,
  PANEL_EMPTY,
  PANEL_FACETS,
  PANEL_FACET_DELETED,
  PANEL_LEANED,
  PANEL_MINI_IP,
} from '../interestText.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

// The six scores as the server sends them (Decision 83(c)): out of 20, in O*NET's order, with the words of Decision 83(g)(3).
// A result saved from the Mini-IP before Sprint 6C: its six scores are still shown, with a line saying the new check replaces it.
const RESULT = {
  takenAt: '2026-10-22T08:30:00Z',
  check: 'mini-ip',
  leaning: ['investigating: studying and working out answers to problems (Investigative)'],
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
    <MemoryRouter initialEntries={['/you/interests']}>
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
    open({ 'GET /api/interests': reply(204) })

    const section = await panel()
    expect(await within(section).findByText(PANEL_EMPTY)).toBeInTheDocument()
    await userEvent.click(within(section).getByRole('link', { name: 'Take the interest check' }))

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/careers/interests'))
    // it comes back to the Profile screen, whether finished or not
    expect(screen.getByTestId('where')).toHaveTextContent('"back":"/you/interests","done":"/you/interests"')
  })

  it('shows an earlier Mini-IP result as its six scores out of 20, says the new check replaces it, and links to take the check again', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })

    const section = await panel()
    expect(await within(section).findByText('Taken on 22 October 2026')).toBeInTheDocument()
    expect(within(section).getByText(PANEL_MINI_IP)).toBeInTheDocument()
    const rows = within(section).getAllByRole('listitem').map((row) => row.textContent)
    expect(rows).toEqual([
      'hands-on work with tools, machines, plants or animals (Realistic)4 of 20',
      'investigating: studying and working out answers to problems (Investigative)19 of 20',
      'creating: designing and expressing ideas (Artistic)7 of 20',
      'helping: teaching, advising and caring for people (Social)9 of 20',
      'leading and persuading: starting, managing and selling (Enterprising)5 of 20',
      'organising information, records and procedures (Conventional)15 of 20',
    ])
    expect(within(section).getByRole('link', { name: 'Take it again' })).toHaveAttribute('href', '/careers/interests')
  })

  it('shows what the adaptive check leaned towards, with no number (Decision 102(f))', async () => {
    open({
      'GET /api/interests': reply(200, {
        takenAt: '2026-11-04T08:30:00Z',
        check: 'adaptive',
        leaning: ['hands-on work with tools, machines, plants or animals (Realistic)', 'helping: teaching, advising and caring for people (Social)'],
        outOf: 0,
        scores: [],
      }),
    })

    const section = await panel()
    expect(await within(section).findByText('Taken on 4 November 2026')).toBeInTheDocument()
    expect(within(section).getByText(PANEL_LEANED)).toBeInTheDocument()
    expect(within(section).getAllByRole('listitem').map((row) => row.textContent)).toEqual([
      'hands-on work with tools, machines, plants or animals (Realistic)',
      'helping: teaching, advising and caring for people (Social)',
    ])
    expect(section.textContent).not.toMatch(/of 20|\d+%/)
    expect(within(section).queryByText(PANEL_MINI_IP)).toBeNull()
  })

  it('lists what the student kept about the work they enjoy under the six scores, each with its own delete (Decision 95(c))', async () => {
    let held = [
      { id: 4, content: 'Prefers building new systems to keeping them running', source: 'check' },
      { id: 5, content: 'Wants outdoor, hands-on work with animals', source: 'conversation' },
    ]
    open({
      'GET /api/interests': reply(200, RESULT),
      'GET /api/interests/facets': () => reply(200, held),
      'DELETE /api/interests/facets/4': () => {
        held = held.filter((facet) => facet.id !== 4)
        return reply(204)
      },
    })

    const section = await panel()
    const kept = await within(section).findByRole('list', { name: PANEL_FACETS })
    expect(within(kept).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Prefers building new systems to keeping them running',
      'Wants outdoor, hands-on work with animals',
    ])
    // each line's delete is an icon button, named in words (Decision 131)
    expect(within(kept).getAllByRole('button', { name: 'Delete' })).toHaveLength(2)

    await userEvent.click(within(kept).getAllByRole('button', { name: 'Delete' })[0])

    // T-11: the line goes at once, with Undo, and nothing is sent while it can be brought back
    await waitFor(() => expect(within(kept).getAllByRole('listitem')).toHaveLength(1))
    expect(within(kept).getByText('Wants outdoor, hands-on work with animals')).toBeInTheDocument()
    expect(screen.getByText(PANEL_FACET_DELETED)).toBeInTheDocument()
    expect(api.count('DELETE /api/interests/facets/4')).toBe(0)
  })

  it('shows no heading when the student kept nothing', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })

    const section = await panel()
    await within(section).findByText('Taken on 22 October 2026')

    expect(within(section).queryByText(PANEL_FACETS)).not.toBeInTheDocument()
  })

  it('says that deleting deletes what the student kept too (Decision 95(c))', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })
    const section = await panel()
    await userEvent.click(await within(section).findByRole('button', { name: 'Delete my interest check result' }))

    expect(within(screen.getByRole('dialog', { name: PANEL_DELETE_TITLE })).getByText(PANEL_DELETE_WARNING)).toHaveTextContent(
      'what you kept about the work you enjoy',
    )
  })

  it('deletes the result only after it is confirmed in a sheet, and then shows none (T-11)', async () => {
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
    const sheet = screen.getByRole('dialog', { name: PANEL_DELETE_TITLE })
    expect(within(sheet).getByText(PANEL_DELETE_WARNING)).toBeInTheDocument()
    expect(api.count('DELETE /api/interests')).toBe(0)

    await userEvent.click(within(sheet).getByRole('button', { name: 'Delete the result' }))

    expect(await within(section).findByText(PANEL_EMPTY)).toBeInTheDocument()
    expect(api.count('DELETE /api/interests')).toBe(1)
  })

  it('keeps the result when the student presses Cancel', async () => {
    open({ 'GET /api/interests': reply(200, RESULT) })
    const section = await panel()
    await userEvent.click(await within(section).findByRole('button', { name: 'Delete my interest check result' }))

    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Keep it' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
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
    const sheet = screen.getByRole('dialog')
    await userEvent.click(within(sheet).getByRole('button', { name: 'Delete the result' }))

    // said inside the sheet, which stays open to try again or cancel
    expect(await within(sheet).findByText('The result could not be deleted. Please try again.')).toBeInTheDocument()
    // and the result is still there
    expect(within(section).getByText('Taken on 22 October 2026')).toBeInTheDocument()
  })
})
