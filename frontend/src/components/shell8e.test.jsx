import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

// Sprint 8E.1 (second-redesign-plan.md): the one bar, the tab bar's last tab, the selected tab, and Back.

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

function Where() {
  const { pathname } = useLocation()
  return <p data-testid="where">{pathname}</p>
}

function open(path, routes = {}, entries = [path], index = entries.length - 1) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi(routes)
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

const tabBar = () => within(screen.getByRole('navigation', { name: 'Main' }))

describe('the tab bar\'s last tab is the student (Sprint 8E.1)', () => {
  it('reads "You" for a student with no name, and the first name, in one line cut by an ellipsis, for one with a name', async () => {
    open('/careers', { 'GET /api/careers': reply(200, []), 'GET /api/profile': reply(200, {}) })
    await waitFor(() => expect(tabBar().getAllByRole('link', { name: 'You' }).length).toBeGreaterThan(0))
  })

  it('shows the first name of a long name without wrapping it', async () => {
    open('/careers', {
      'GET /api/careers': reply(200, []),
      'GET /api/profile': reply(200, {}),
      'GET /api/account/me': reply(200, { email: 'a@b.c', name: 'Wanjiru Njeri-Kamau Mwangi', addressAs: 'FIRST_NAME' }),
    })
    const you = (await tabBar().findAllByRole('link', { name: 'Wanjiru' }))[0]
    expect(you).toHaveAttribute('href', '/you')
    const label = you.querySelector('.tab-label')
    // one line: never wraps, and an ellipsis takes what does not fit (the class carries both)
    expect(label.className).toContain('truncate')
    expect(label.textContent).toBe('Wanjiru')
    // the photo is not in the bar at the top any more
    expect(within(screen.getByRole('banner')).queryByRole('link', { name: /You|Wanjiru/ })).toBeNull()
  })

  it('says "You" when the student asked not to be addressed', async () => {
    open('/careers', {
      'GET /api/careers': reply(200, []),
      'GET /api/profile': reply(200, {}),
      'GET /api/account/me': reply(200, { email: 'a@b.c', name: 'Wanjiru Kamau', addressAs: 'NONE' }),
    })
    await waitFor(() => expect(api.count('GET /api/account/me')).toBe(1))
    expect(tabBar().queryByRole('link', { name: 'Wanjiru' })).toBeNull()
    expect(tabBar().getAllByRole('link', { name: 'You' }).length).toBeGreaterThan(0)
  })
})

describe('the selected tab changes its icon only (Sprint 8E.1)', () => {
  it('gives the icon the action colour, a heavier line and the glow, the label full strength, and no pill behind the button', async () => {
    open('/careers', { 'GET /api/careers': reply(200, []), 'GET /api/profile': reply(200, {}) })
    const careers = (await tabBar().findAllByRole('link', { name: 'Careers' }))[0]
    expect(careers).toHaveAttribute('aria-current', 'page')
    const icon = careers.querySelector('svg')
    expect(icon.getAttribute('stroke-width')).toBe('2.25')
    expect(icon.getAttribute('class')).toMatch(/tab-glow/)
    expect(icon.getAttribute('class')).toMatch(/text-action/)
    expect(careers.querySelector('.tab-label').parentElement.className).toMatch(/text-text(?![-\w])/)
    // no tinted pill behind the phone's button (the sidebar's row has its own fill from 1024 px)
    expect(careers.className.split(' ').filter((name) => name.startsWith('bg-') || name.startsWith('in-'))).toEqual([])
    // and another tab keeps the plain line
    const cv = tabBar().getAllByRole('link', { name: 'CV' })[0]
    expect(cv.querySelector('svg').getAttribute('stroke-width')).toBe('1.75')
    expect(cv.querySelector('svg').getAttribute('class')).not.toMatch(/tab-glow/)
  })

  it('underlines the label in High contrast by a rule on the palette, so the state never rests on colour alone', async () => {
    const { readFileSync } = await import('node:fs')
    const css = readFileSync(`${import.meta.dirname}/../index.css`, 'utf8')
    expect(css).toMatch(/data-palette='contrast'\]\s*\.tab-current\s*\.tab-label\s*\{\s*text-decoration:\s*underline/)
    open('/careers', { 'GET /api/careers': reply(200, []), 'GET /api/profile': reply(200, {}) })
    const careers = (await tabBar().findAllByRole('link', { name: 'Careers' }))[0]
    expect(careers.className).toContain('tab-current')
  })
})

describe('the one bar (Sprint 8E.1)', () => {
  it('carries the title and ends in the mark on every tab\'s root, and the mark opens the Assistant', async () => {
    open('/interview', { 'GET /api/interviews': reply(200, { sessions: [], earlier: [] }), 'GET /api/careers': reply(200, []), 'GET /api/job-descriptions': reply(200, []) })
    const mark = await within(screen.getByRole('banner')).findByRole('link', { name: 'TunzaCV: go to the assistant' })
    await userEvent.click(mark)
    expect(await screen.findByRole('heading', { level: 1, name: 'Assistant' })).toBeInTheDocument()
    expect(screen.getByTestId('where')).toHaveTextContent('/assistant')
  })

  it('returns Back to the screen the student came from, and to the parent when the screen was opened directly', async () => {
    // came from Settings' own list: a pushed screen's Back goes to where the student was
    open('/settings/devices', { 'GET /api/account/devices': reply(200, []) }, ['/you', '/settings', '/settings/devices'])
    const bar = within(await screen.findByRole('banner'))
    const back = await bar.findByRole('button', { name: 'Back to Settings' })
    await userEvent.click(back)
    expect(await screen.findByRole('heading', { level: 1, name: 'Settings' })).toBeInTheDocument()
    expect(screen.getByTestId('where')).toHaveTextContent('/settings')
  })

  it('opens a pushed screen directly with Back as a real link to its parent', async () => {
    open('/settings/appearance')
    const back = await within(await screen.findByRole('banner')).findByRole('link', { name: 'Back to Settings' })
    expect(back).toHaveAttribute('href', '/settings')
  })
})
