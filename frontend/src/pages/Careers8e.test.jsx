import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

// Sprint 8E.3 (second-redesign-plan.md), redrawn by Decision 148 (layout C): Careers as one-line rows that open a detail, the labelled link to The work I want, and Back to where the
// student came from.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

const career = (rank, title) => ({
  careerId: `C${rank}`,
  rank,
  title,
  industry: `Industry of ${title}`,
  requiredSkills: [`Skill of ${title}`],
  knowledge: [],
  activities: [],
  tools: [],
  description: `What a ${title} does.`,
  entryRoutes: `How to become a ${title}.`,
  routeNotes: [],
})

function Where() {
  const { pathname } = useLocation()
  return <p data-testid="where">{pathname}</p>
}

function open(entries, routes = {}, index = entries.length - 1) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: { programme: null, courses: [] }, personalConstraints: [] }),
    'POST /api/recommendations/aspiration': reply(409, { status: 409, detail: 'No note.' }),
    'POST /api/recommendations/directions': reply(409, { status: 409, detail: 'Nothing known yet.' }),
    'POST /api/recommendations': reply(200, { results: [career(1, 'Accountant'), career(2, 'Actuary')], marking: true, setAside: [{ careerId: 'C9', title: 'Pilot' }] }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={entries} initialIndex={index}>
      <App />
      <Where />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('Careers under its heading (Sprint 8E.3)', () => {
  it('has a labelled link to The work I want with the heart, in the page and not as an icon alone in the bar', async () => {
    open(['/careers'])
    await screen.findByRole('heading', { level: 1, name: /careers/i })
    const link = await within(screen.getByRole('main')).findByRole('link', { name: 'The work I want' })
    expect(link).toHaveAttribute('href', '/you/work')
    expect(link.querySelector('svg.lucide-heart')).not.toBeNull()
    expect(within(screen.getByRole('banner')).queryByRole('link', { name: /work I want/ })).toBeNull()
  })

  it('takes Back from The work I want to Careers, and Careers to The work I want again', async () => {
    const user = userEvent.setup()
    open(['/careers'])
    await user.click(await within(await screen.findByRole('main')).findByRole('link', { name: 'The work I want' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'The work I want' })).toBeInTheDocument()
    expect(screen.getByTestId('where')).toHaveTextContent('/you/work')

    await user.click(await within(screen.getByRole('banner')).findByRole('button', { name: 'Back to The work I want'.replace('The work I want', 'You') }))
    // the screen the student came from, not the You hub that is the screen's parent
    expect(await screen.findByRole('heading', { level: 1, name: /careers/i })).toBeInTheDocument()
    expect(screen.getByTestId('where')).toHaveTextContent('/careers')

    await user.click(await within(screen.getByRole('main')).findByRole('link', { name: 'The work I want' }))
    expect(screen.getByTestId('where')).toHaveTextContent('/you/work')
  })

  it('falls back to the parent when The work I want was opened directly', async () => {
    open(['/you/work'], { 'GET /api/profile': reply(200, {}) })
    const back = await within(await screen.findByRole('banner')).findByRole('link', { name: 'Back to You' })
    expect(back).toHaveAttribute('href', '/you')
  })

  it('opens a row into its detail with its sections in one order, the why, the actions, then Interested and Not for me last (Decision 148)', async () => {
    const user = userEvent.setup()
    open(['/careers'])
    const row = await screen.findByRole('link', { name: /^Actuary/ })
    expect(row.querySelector('.career-numeral')).toHaveTextContent('2')
    await user.click(row)
    const sheet = await screen.findByRole('dialog', { name: 'Actuary' })
    const body = sheet.querySelector('.overflow-y-auto > div')
    const order = [...body.children].map((part) => part.textContent)
    const where = (text) => order.findIndex((part) => part.includes(text))
    expect(where('What a Actuary does.')).toBeLessThan(where('Required skills'))
    expect(where('Required skills')).toBeLessThan(where('How people usually enter'))
    expect(where('How people usually enter')).toBeLessThan(where('Why this might suit you'))
    expect(where('Why this might suit you')).toBeLessThan(where('Practise an interview'))
    expect(where('Practise an interview')).toBeLessThan(where('Interested'))
    expect(where('Interested')).toBe(order.length - 1)
    expect(within(sheet).getByRole('button', { name: 'Not for me' })).toBeInTheDocument()
  })

  it('keeps the bar of Careers on a detail address: its title, and no Back, since the sheet closes itself', async () => {
    open(['/careers/C2'])
    await screen.findByRole('dialog', { name: 'Actuary' })
    const bar = document.querySelector('header.sticky')
    expect(within(bar).queryByRole('button', { name: /^Back/ })).toBeNull()
    expect(within(bar).queryByRole('link', { name: /^Back/ })).toBeNull()
    expect(document.title).toMatch(/^Careers/)
  })

  it('keeps the different direction as the last row of For you and the careers set aside behind one quiet line, with Bring back', async () => {
    const user = userEvent.setup()
    open(['/careers'], {
      'POST /api/recommendations': reply(200, {
        results: [career(1, 'Accountant')],
        different: career(3, 'Chef'),
        marking: true,
        setAside: [{ careerId: 'C9', title: 'Pilot' }],
      }),
    })
    const forYou = await screen.findByRole('list', { name: 'For you' })
    expect(within(forYou).getAllByRole('listitem').at(-1)).toHaveTextContent('A different direction')
    await user.click(screen.getByRole('button', { name: 'Show' }))
    const aside = screen.getByRole('list', { name: 'Careers you set aside' })
    const row = within(aside).getByText('Pilot').closest('li')
    expect(row).toHaveTextContent('You marked this Not for me')
    expect(within(row).getByRole('button', { name: 'Bring back: Pilot' })).toHaveTextContent('Bring back')
    await waitFor(() => expect(screen.queryByText(/score|percent|%/i)).not.toBeInTheDocument())
  })
})
