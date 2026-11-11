import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'

import { CONSENT_SECTIONS, CONSENT_SUMMARY_POINTS } from '../consent.js'
import { ConsentStatement } from './ConsentStatement.jsx'

// Sprint 8E.5 (second-redesign-plan.md): the consent statement's layout, with its sentences unchanged.

describe('the consent statement laid out (Sprint 8E.5)', () => {
  it('has four points at the top, and the long sections in parts under small labels', async () => {
    const user = userEvent.setup()
    render(<ConsentStatement />)
    // four points at the top
    expect(CONSENT_SUMMARY_POINTS).toHaveLength(4)
    const summary = screen.getByRole('heading', { level: 2, name: 'In short' }).parentElement
    expect(within(summary).getAllByRole('listitem')).toHaveLength(4)
    // the first section is open, in its parts, each under a small label
    const store = screen.getByRole('button', { name: 'What we store.' })
    const body = document.getElementById(store.getAttribute('aria-controls'))
    expect([...body.querySelectorAll('h4')].map((label) => label.textContent)).toEqual([
      'Your account',
      'Your name and photo',
      'Your password and profile',
      'Conversations',
      'What the assistant remembers',
      'The interest check',
      'Your picture of the work you want',
      'Your record and CVs',
    ])
    // and the words the parts hold, read in order, are the statement's, not one changed
    expect([...body.querySelectorAll('p')].map((part) => part.textContent).join(' ')).toBe(CONSENT_SECTIONS[0].text)
    // a section that is short stays one paragraph with no label
    await user.click(screen.getByRole('button', { name: 'Who can see it.' }))
    const short = document.getElementById(screen.getByRole('button', { name: 'Who can see it.' }).getAttribute('aria-controls'))
    expect(short.querySelectorAll('h4')).toHaveLength(0)
    expect(short.querySelectorAll('p')).toHaveLength(1)
  })

  it('sets the statement at 16 px on a line height of 1.6, in a column of about 62 characters', () => {
    render(<ConsentStatement />)
    const body = document.getElementById(screen.getByRole('button', { name: 'What we store.' }).getAttribute('aria-controls'))
    expect(body.className).toMatch(/text-statement/)
    expect(body.className).toMatch(/max-w-statement/)
  })

  it('shows one plain line under a heading for a section that has a summary, and none for one that has not (summaries ship with version 10)', () => {
    const sections = [
      { heading: 'First.', text: 'The first section says this.', summary: 'The first, in one line.' },
      { heading: 'Second.', text: 'The second says that.' },
    ]
    render(<ConsentStatement sections={sections} />)
    expect(screen.getByText('The first, in one line.')).toBeInTheDocument()
    // under its own heading, not the other's
    const first = screen.getByRole('button', { name: 'First.' }).closest('div')
    expect(first).toHaveTextContent('The first, in one line.')
    expect(screen.getByRole('button', { name: 'Second.' }).closest('div')).not.toHaveTextContent(/in one line/)
    // version 10 ships the approved line under every heading (Decision 135)
    expect(CONSENT_SECTIONS.every((section) => typeof section.summary === 'string' && section.summary.length > 0)).toBe(true)
  })
})
